package no.idporten.eudiw.verifier.trustlist;

import com.fasterxml.jackson.dataformat.xml.XmlMapper;
import com.fasterxml.jackson.dataformat.xml.deser.FromXmlParser;
import com.nimbusds.jose.JWSObject;
import jakarta.annotation.PreDestroy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import net.eidas2sandkasse.trustlist.TrustlistException;
import net.eidas2sandkasse.trustlist.TrustlistValidator;
import no.idporten.eudiw.verifier.ErrorCode;
import no.idporten.eudiw.verifier.VerificationException;
import no.idporten.eudiw.verifier.openid4vp.validation.ValidationStatus;
import no.idporten.eudiw.verifier.trustlist.etsi602.ServiceInformation;
import no.idporten.eudiw.verifier.trustlist.etsi602.TrustedEntity;
import no.idporten.eudiw.verifier.trustlist.etsi602.TrustedEntityService;
import no.idporten.eudiw.verifier.trustlist.etsi602.LoTEJson;
import no.idporten.eudiw.verifier.trustlist.etsi602xml.DigitalId602Xml;
import no.idporten.eudiw.verifier.trustlist.etsi602xml.LoTEXml602;
import no.idporten.eudiw.verifier.trustlist.etsi602xml.TrustedEntity602Xml;
import no.idporten.eudiw.verifier.trustlist.etsi602xml.TrustedEntityService602Xml;
import no.idporten.eudiw.verifier.trustlist.etsi612.*;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.security.NoSuchProviderException;
import java.security.SignatureException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class TrustlistService {

    private static final Logger log = LoggerFactory.getLogger(TrustlistService.class);
    private final RestClient trustlistRestclient;
    private final TrustlistsProperties trustlistsProperties;
    private final Map<URI, TrustlistValidator> trustlistValidators;

    @Autowired
    public TrustlistService(@Qualifier("trustlist") RestClient trustlistRestclient,
                            TrustlistsProperties trustlistsProperties,
                            TrustlistValidatorConfiguration trustlistValidatorConfiguration) {
        this.trustlistRestclient = trustlistRestclient;
        this.trustlistsProperties = trustlistsProperties;
        this.trustlistValidators = createTrustlistValidators(trustlistValidatorConfiguration);
    }

    TrustlistService(RestClient trustlistRestclient,
                     TrustlistsProperties trustlistsProperties,
                     Map<URI, TrustlistValidator> trustlistValidators) {
        this.trustlistRestclient = trustlistRestclient;
        this.trustlistsProperties = trustlistsProperties;
        this.trustlistValidators = Map.copyOf(trustlistValidators);
    }

    private static Map<URI, TrustlistValidator> createTrustlistValidators(TrustlistValidatorConfiguration configuration) {
        Map<URI, TrustlistValidator> validators = new HashMap<>();
        configuration.lists().values().forEach(list -> {
            TrustlistValidator validator = new TrustlistValidator(list.toValidatorConfig());
            if (validators.putIfAbsent(list.uri(), validator) != null) {
                validator.close();
                validators.values().forEach(TrustlistValidator::close);
                throw new IllegalArgumentException("Duplicate trustlist validator URI: " + list.uri());
            }
        });
        return Map.copyOf(validators);
    }

    @PreDestroy
    public void closeTrustlistValidators() {
        trustlistValidators.values().forEach(TrustlistValidator::close);
    }

    private String fetchTrustlist(URI uri) {
        try {
            return trustlistRestclient.get()
                    .uri(uri.toString())
                    .retrieve()
                    .body(String.class);
        } catch (Exception e) {
            throw new VerificationException(ErrorCode.INVALID_REQUEST, "Cannot fetch trustlist %s".formatted(uri), e);
        }
    }

    /**
     * Fetches and parses the trustlist at the given reference. The reference's {@link TrustlistFormat}
     * is declared in configuration (see {@link TrustlistEntry}) and fully determines how the response
     * body is parsed; no format guessing based on the URL happens here.
     */
    public Object connectToTrustlist(TrustlistReference reference) {
        String trustlist = fetchTrustlist(reference.uri());
        return switch (reference.format()) {
            case ETSI_612_XML -> xmlListMapping(trustlist);
            case ETSI_602_XML -> xml602Mapping(trustlist);
            case ETSI_602_JSON -> jsonListMapping(trustlist);
        };
    }

    public List<TrustlistReference> listOfTrustlists() {
        List<TrustlistReference> trustlists = new ArrayList<>(trustlistsProperties.getAttestationTrustlists());
        trustlists.addAll(trustlistsProperties.getPidTrustlists());
        return trustlists;
    }

    protected boolean checkJson602(URI uri, X509Certificate cert) {
        TrustlistValidator validator = trustlistValidators.get(uri);
        if (validator == null) {
            throw new VerificationException(ErrorCode.INVALID_REQUEST,
                    "No validator is configured for ETSI TS 119 602 JSON trustlist %s".formatted(uri));
        }
        try {
            return validator.validate(cert, net.eidas2sandkasse.trustlist.TrustlistService.ISSUANCE);
        } catch (TrustlistException e) {
            throw new VerificationException(ErrorCode.INVALID_REQUEST,
                    "Cannot validate certificate against ETSI TS 119 602 JSON trustlist %s".formatted(uri), e);
        }
    }

    protected boolean checkXml612(URI uri, X509Certificate cert) {
        log.info("Checking certificate serialNumber={} against 119612 XML trustlist at {}", cert.getSerialNumber(), uri);
        LoTEXml lote = xmlListMapping(fetchTrustlist(uri));
        for (TLServiceProvider sp : lote.serviceProviderList().trustServiceProviders()) {
            for (TSPService service : sp.services().services()) {
                for (DigitalId digitalId : service.serviceInformation().serviceDigitalIdentity().getCertificateDigitalIds()) {
                    if (isCertificateTrusted(cert, digitalId.getCertificateAsX509Object()) && service.serviceInformation().serviceCurrentStatus()) {
                        log.info("Certificate found and validated OK against 119612 XML trustlist at {} for service {}", uri, getTruslistServiceName(service.serviceInformation()));
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static String getTruslistServiceName(@Valid @NotNull TLService tlService) {
        if (tlService == null || tlService.name() == null || tlService.name().names() == null || tlService.name().names().isEmpty()) {
            return "Unknown";
        }
        return tlService.name().names().getFirst().getValue();
    }

    protected boolean checkXml602(URI uri, X509Certificate cert) {
        log.info("Checking certificate against 119602 XML trustlist at {}", uri);
        LoTEXml602 lote = xml602Mapping(fetchTrustlist(uri));
        for (TrustedEntity602Xml trustedEntity : lote.trustedEntitiesList().trustedEntities()) {
            for (TrustedEntityService602Xml service : trustedEntity.trustedEntityServices().services()) {
                for (DigitalId602Xml digitalId : service.serviceInformation().serviceDigitalIdentity().getCertificateDigitalIds()) {
                    // No status concept exists in this XML format; every entry is treated as active.
                    if (isCertificateTrusted(cert, digitalId.getCertificateAsX509Object())) {
                        log.info("Certificate found and validated OK against 119602 XML trustlist at {}", uri);
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public ValidationStatus checkIfCertificateFromJwsHeaderIsOnTrustlist(X509Certificate cert) {
        return checkIfCertificateFromJwsHeaderIsOnTrustlist(cert, listOfTrustlists());
    }

    public ValidationStatus checkIfCertificateFromJwsHeaderIsOnTrustlist(X509Certificate cert, List<TrustlistReference> trustlists) {
        for (TrustlistReference trustlist : trustlists) {
            URI uri = trustlist.uri();
            boolean valid = switch (trustlist.format()) {
                case ETSI_612_XML -> checkXml612(uri, cert);
                case ETSI_602_XML -> checkXml602(uri, cert);
                case ETSI_602_JSON -> checkJson602(uri, cert);
            };
            if (valid) {
                return ValidationStatus.VALID;
            }
        }
        return ValidationStatus.INVALID;
    }

    public LoTEXml xmlListMapping(String trustlist) {
        try {
            XmlMapper xmlMapper = XmlMapper.builder()
                    .defaultUseWrapper(false)
                    .enable(FromXmlParser.Feature.EMPTY_ELEMENT_AS_NULL)
                    .build();
            return xmlMapper.readValue(trustlist, LoTEXml.class);
        } catch (Exception e) {
            throw new VerificationException(ErrorCode.INVALID_REQUEST, "Cannot parse ETSI TS 119 612 trustlist", e);
        }
    }

    public LoTEXml602 xml602Mapping(String trustlist) {
        try {
            XmlMapper xmlMapper = XmlMapper.builder()
                    .defaultUseWrapper(false)
                    .enable(FromXmlParser.Feature.EMPTY_ELEMENT_AS_NULL)
                    .build();
            return xmlMapper.readValue(trustlist, LoTEXml602.class);
        } catch (Exception e) {
            throw new VerificationException(ErrorCode.INVALID_REQUEST, "Cannot parse ETSI TS 119 602 XML trustlist", e);
        }
    }

    public LoTEJson jsonListMapping(String trustlist) {
        try {
            JWSObject jwt = JWSObject.parse(trustlist);
            ObjectMapper objectMapper = new JsonMapper();
            return objectMapper.readValue(jwt.getPayload().toString(), LoTEJson.class);
        } catch (Exception e) {
            throw new VerificationException(ErrorCode.INVALID_REQUEST, "Cannot parse ETSI TS 119 602 trustlist", e);
        }

    }

    private boolean isCertificateTrusted(X509Certificate certificate, X509Certificate trustedCertificate) {
        if (compareCertificates(certificate, trustedCertificate)) {
            return true;
        }
        if (trustedCertificate.getBasicConstraints() < 0) {
            return false;
        }
        try {
            certificate.verify(trustedCertificate.getPublicKey());
            return true;
        } catch (InvalidKeyException | SignatureException e) {
            log.warn("Certificate signature could not be verified against trustlist CA {}: {}",
                    trustedCertificate.getSubjectX500Principal(), e.getMessage());
            return false;
        } catch (CertificateException | NoSuchAlgorithmException | NoSuchProviderException e) {
            throw new VerificationException(ErrorCode.INVALID_REQUEST, "Cannot verify certificate signature against trustlist CA", e);
        }
    }

    protected boolean compareCertificates(X509Certificate certificateFromWalletResponse, X509Certificate certificatesToCompareWith) {
        try {
            return Arrays.toString(certificatesToCompareWith.getTBSCertificate()).equals(Arrays.toString(certificateFromWalletResponse.getTBSCertificate()));
        } catch (Exception e) {
            throw new VerificationException(ErrorCode.INVALID_REQUEST, "Cannot compare certificates", e);
        }
    }

    public @NonNull String getValidationDetail(ValidationStatus status) {
        return switch (status) {
            case INCONCLUSIVE -> "Tillitsliste: validering feila";
            case VALID -> "Tillitsliste: bevisets sertifikat er på tillitslista eller validert mot en CA på tillitslista";
            case INVALID ->
                    "Tillitsliste: bevisets sertifikat er verken på eller validert mot en CA på tillitslistene, eller tjenesten er inaktiv";
            default -> "Tillitsliste: ukjent status";
        };
    }
}
