package no.idporten.eudiw.verifier.trustlist;

import com.fasterxml.jackson.dataformat.xml.XmlMapper;
import com.fasterxml.jackson.dataformat.xml.deser.FromXmlParser;
import com.nimbusds.jose.JWSObject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import net.eidas2sandkasse.trustlist.TrustlistValidator;
import net.eidas2sandkasse.trustlist.TrustlistValidatorConfig;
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
import java.util.List;

@Service
public class TrustlistService {

    private static final Logger log = LoggerFactory.getLogger(TrustlistService.class);
    private final RestClient trustlistRestclient;

    private final TrustlistsProperties trustlistsProperties;

    private final TrustlistValidator trustlistValidator;

    private final TrustlistValidatorConfig trustlistValidatorConfig = TrustlistValidatorConfig.defaults();

    public TrustlistService(@Qualifier("trustlist") RestClient trustlistRestclient, TrustlistsProperties trustlistsProperties, TrustlistValidator trustlistValidator) {
        this.trustlistRestclient = trustlistRestclient;
        this.trustlistsProperties = trustlistsProperties;
        this.trustlistValidator = new TrustlistValidator(trustlistValidatorConfig);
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
        log.info("Checking certificate against 119602 JSON trustlist at {}", uri);
        LoTEJson lote = jsonListMapping(fetchTrustlist(uri));
        List<TrustedEntity> trustedEntities = lote.lote().trustedEntitiesList();
        if (trustedEntities == null || trustedEntities.isEmpty()) {
            log.warn("No trusted entities on 119602 JSON trustlist at {}; continuing without a certificate match", uri);
            return false;
        }
        boolean allActive = trustedEntities.stream().allMatch(TrustedEntity::noneContainServiceStatus);
        for (TrustedEntity trustedEntity : trustedEntities) {
            for (TrustedEntityService service : trustedEntity.trustedEntityServices()) {
                for (X509Certificate individual : service.serviceInformation().serviceDigitalIdentity().certListFromStringsToCerts()) {
                    if (isCertificateTrusted(cert, individual)) {
                        if (allActive || service.serviceInformation().serviceStatus() != null) {
                            log.info("Certificate found and validated OK against 119602 JSON trustlist at {} for service {}", uri, find602ServiceName(service.serviceInformation()));
                            return true;
                        } else {
                            throw new VerificationException(ErrorCode.INVALID_REQUEST, "Service " +
                                    find602ServiceName(service.serviceInformation()) +
                                    "  is set to inactive on trustlist," +
                                    "or is missing status field ");
                        }
                    }
                }
            }
        }
        return false;
    }

    private static String find602ServiceName(ServiceInformation serviceInformation) {
        if(serviceInformation == null || serviceInformation.serviceName() == null || serviceInformation.serviceName().isEmpty()) {
            return "Unknown";
        }
        return serviceInformation.serviceName().getFirst().getLocalisedValue();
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
            trustlistValidator.(listOfTrustlists().stream().map(TrustlistReference::uri).toList(), trustlistValidatorConfig);
            // TODO: Legg inn tillitsliste greie her!!
//            JWSObject jwt = JWSObject.parse(trustlist);
//            ObjectMapper objectMapper = new JsonMapper();
//            return objectMapper.readValue(jwt.getPayload().toString(), LoTEJson.class);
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
