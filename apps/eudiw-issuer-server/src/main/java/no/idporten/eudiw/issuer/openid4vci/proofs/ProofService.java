package no.idporten.eudiw.issuer.openid4vci.proofs;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.factories.DefaultJWSVerifierFactory;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.KeyType;
import com.nimbusds.jose.proc.BadJOSEException;
import com.nimbusds.jose.proc.DefaultJOSEObjectTypeVerifier;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.Base64;
import com.nimbusds.jose.util.X509CertUtils;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.jwt.proc.ConfigurableJWTProcessor;
import com.nimbusds.jwt.proc.DefaultJWTClaimsVerifier;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import lombok.RequiredArgsConstructor;
import net.eidas2sandkasse.tsl.TokenStatusListValidator;
import no.idporten.eudiw.issuer.config.CredentialIssuerServerProperties;
import no.idporten.eudiw.issuer.config.CredentialIssuerTenant;
import no.idporten.eudiw.issuer.credentials.configurations.ExtendedCredentialConfiguration;
import no.idporten.eudiw.issuer.credentials.status.StatusList;
import no.idporten.eudiw.issuer.issuance.preauth.FeatureSwitches;
import no.idporten.eudiw.issuer.jwt.InvalidClaimException;
import no.idporten.eudiw.issuer.openid4vci.protocol.Proofs;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.security.PublicKey;
import java.security.cert.X509Certificate;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RequiredArgsConstructor
@Service
public class ProofService {

    private static final String JWT_PROOF_TYPE = "openid4vci-proof+jwt";
    private static final String KEY_ATTESTATION_TYPE = "key-attestation+jwt";
    private static final String KEY_ATTESTATION_HEADER = "key_attestation";
    private static final String ATTESTED_KEYS_CLAIM = "attested_keys";

    private final CredentialIssuerServerProperties credentialIssuerServerProperties;
    private final TokenStatusListValidator tokenStatusListValidator;
    private final FeatureSwitches featureSwitches;

    /**
     * Validates proofs and returns binding keys
     * @param credentialIssuerTenant tenant
     * @param credentialConfiguration credential configuration
     * @param proofs proofs
     * @return binding keys from the validated proofs
     */
    public BindingKeys validateProofs(CredentialIssuerTenant credentialIssuerTenant,
                                      ExtendedCredentialConfiguration credentialConfiguration,
                                      Proofs proofs) {
        List<AttestedKeys> attestedKeys = new ArrayList<>();
        if (!CollectionUtils.isEmpty(proofs.getJwt())) {
            for (String jwtProof : proofs.getJwt()) {
                attestedKeys.add(validateJwtProof(credentialIssuerTenant, jwtProof));
            }
        }
        if (!CollectionUtils.isEmpty(proofs.getAttestation())) {
            for (String attestationProof : proofs.getAttestation()) {
                attestedKeys.add(validateAttestationProof(attestationProof));
            }
        }
        validateKeyAttestationRequirements(credentialConfiguration, attestedKeys);
        validateKeyAttestationStatus(attestedKeys);
        return new BindingKeys(attestedKeys);
    }

    private void validateKeyAttestationRequirements(ExtendedCredentialConfiguration credentialConfiguration,
                                                    List<AttestedKeys> attestedKeys) {
        if (!featureSwitches.isKeyAttestationRequirementsEnabled()) {
            return;
        }
        attestedKeys.stream()
                .filter(AttestedKeys::isAttested)
                .map(AttestedKeys::keyAttestation)
                .forEach(keyAttestation -> {
                    if (!accepts(credentialConfiguration.getKeyStorage(), keyAttestation.keyStorage())) {
                        throw new InvalidProof("Invalid key attestation.  Unsupported key storage.");
                    }
                    if (!accepts(credentialConfiguration.getUserAuthentication(), keyAttestation.userAuthentication())) {
                        throw new InvalidProof("Invalid key attestation.  Unsupported user authentication.");
                    }
                });
    }

    /**
     * No configured values means no requirement, otherwise at least one attested value must be accepted.
     */
    private boolean accepts(List<String> accepted, List<String> attested) {
        return CollectionUtils.isEmpty(accepted) || attested.stream().anyMatch(accepted::contains);
    }

    /**
     * Checks each distinct status list reference once, after all proofs are validated, since it requires a network call.
     */
    private void validateKeyAttestationStatus(List<AttestedKeys> attestedKeys) {
        attestedKeys.stream()
                .filter(AttestedKeys::isAttested)
                .map(keys -> tokenStatusListReference(keys.keyAttestation()))
                .distinct()
                .forEach(this::validateStatus);
    }

    private StatusList tokenStatusListReference(KeyAttestation keyAttestation) {
        AttestationStatus status = keyAttestation.keyStorageStatus();
        if (status == null || status.statusList() == null) {
            throw new InvalidProof("Invalid key attestation.  Missing status list reference.");
        }
        return status.statusList();
    }

    private void validateStatus(StatusList statusList) {
        boolean valid;
        try {
            valid = tokenStatusListValidator.resolve(statusList.uri(), statusList.index()).isValid();
        } catch (Exception e) {
            throw new InvalidProof("Invalid key attestation.  Unable to check status list.", e);
        }
        if (!valid) {
            throw new InvalidProof("Invalid key attestation.  Key attestation is revoked.");
        }
    }

    /**
     * Validates jwt proofs, with or without key attestation.
     */
    private AttestedKeys validateJwtProof(CredentialIssuerTenant credentialIssuerTenant, String jwtProof) {
        try {
            SignedJWT jwt = SignedJWT.parse(jwtProof);
            if (jwt.getHeader().getCustomParam(KEY_ATTESTATION_HEADER) != null) {
                return validateJwtProofWithKeyAttestation(credentialIssuerTenant, jwt);
            }
            return new AttestedKeys(List.of(validateJwtProof(credentialIssuerTenant, jwt)), null);
        } catch (ParseException e) {
            throw new InvalidProof("Invalid jwt proof.  Invalid JWT format.");
        } catch (JOSEException e) {
            throw new InvalidProof("Invalid jwt proof.  Invalid JWT signature.");
        } catch (BadJOSEException e) {
            throw new InvalidProof("Invalid jwt proof.  Invalid JWT claims.", e);
        }
    }

    /**
     * Validates key attestation proofs.
     */
    private AttestedKeys validateAttestationProof(String attestationProof) {
        try {
            return validateKeyAttestation(attestationProof);
        } catch (ParseException e) {
            throw new InvalidProof("Invalid key attestation.  Invalid JWT format.");
        } catch (JOSEException e) {
            throw new InvalidProof("Invalid key attestation.  Invalid JWT signature.");
        }
    }

    private JWK validateJwtProof(CredentialIssuerTenant credentialIssuerTenant, SignedJWT jwt) throws BadJOSEException, JOSEException {
        JWK jwk = jwt.getHeader().getJWK();
        if (jwk == null) {
            throw new InvalidProof("Invalid jwt proof.  Missing JWK header.");
        }
        validateBindingKey(jwk);
        JWK bindingKey = jwk.toPublicJWK();
        validateJwtSignatureAndClaims(credentialIssuerTenant, jwt, List.of(bindingKey));
        return bindingKey;
    }

    private AttestedKeys validateJwtProofWithKeyAttestation(
            CredentialIssuerTenant credentialIssuerTenant,
            SignedJWT jwt) throws ParseException, BadJOSEException, JOSEException {
        Object keyAttestation = jwt.getHeader().getCustomParam(KEY_ATTESTATION_HEADER);
        if (!(keyAttestation instanceof String keyAttestationJwt)) {
            throw new InvalidProof("Invalid jwt proof.  Invalid key attestation header.");
        }
        AttestedKeys attestedKeys = validateKeyAttestation(keyAttestationJwt);
        validateJwtSignatureAndClaims(credentialIssuerTenant, jwt, attestedKeys.keys());
        return attestedKeys;
    }

    private void validateJwtSignatureAndClaims(
            CredentialIssuerTenant credentialIssuerTenant,
            SignedJWT jwt,
            List<JWK> bindingKeys) throws BadJOSEException, JOSEException {
        validateSigningAlgorithm(jwt.getHeader());
        List<PublicKey> publicKeys = extractPublicKeys(bindingKeys);

        ConfigurableJWTProcessor<SecurityContext> jwtProcessor = new DefaultJWTProcessor<>();
        jwtProcessor.setJWSKeySelector((_, _) -> publicKeys);
        jwtProcessor.setJWTClaimsSetVerifier(new DefaultJWTClaimsVerifier<>(
                Collections.singleton(credentialIssuerTenant.getCredentialIssuer().toString()),
                null,
                Set.of("nonce", "iat"),
                null
        ));
        jwtProcessor.setJWSTypeVerifier(new DefaultJOSEObjectTypeVerifier<>(new JOSEObjectType(JWT_PROOF_TYPE)));
        jwtProcessor.process(jwt, (SecurityContext) null);
    }

    private AttestedKeys validateKeyAttestation(String keyAttestationJwt) throws ParseException, JOSEException {
        SignedJWT keyAttestation = SignedJWT.parse(keyAttestationJwt);
        JWSHeader attestationHeader = keyAttestation.getHeader();
        validateSigningAlgorithm(attestationHeader);
        if (attestationHeader.getType() == null || !KEY_ATTESTATION_TYPE.equals(attestationHeader.getType().getType())) {
            throw new InvalidProof("Invalid key attestation.  Invalid JWT type.");
        }

        X509Certificate certificate = parseLeafCertificate(attestationHeader.getX509CertChain());
        JWSVerifier verifier = new DefaultJWSVerifierFactory().createJWSVerifier(attestationHeader, certificate.getPublicKey());
        if (!keyAttestation.verify(verifier)) {
            throw new InvalidProof("Invalid key attestation.  Invalid JWT signature.");
        }
        List<?> attestedKeysClaim = keyAttestation.getJWTClaimsSet().getListClaim(ATTESTED_KEYS_CLAIM);
        if (attestedKeysClaim == null || attestedKeysClaim.isEmpty()) {
            throw new InvalidProof("Invalid key attestation.  Missing attested keys.");
        }
        String nonce = keyAttestation.getJWTClaimsSet().getStringClaim("nonce");
        if (StringUtils.isEmpty(nonce)) {
            throw new InvalidProof("Invalid key attestation.  Missing nonce.");
        }
        List<JWK> attestedKeys = new ArrayList<>();
        for (Object attestedKey : attestedKeysClaim) {
            if (!(attestedKey instanceof Map<?, ?> attestedKeyMap)) {
                throw new InvalidProof("Invalid key attestation.  Invalid attested key.");
            }
            JWK jwk = JWK.parse(toStringKeyedMap(attestedKeyMap));
            validateBindingKey(jwk);
            attestedKeys.add(jwk.toPublicJWK());
        }
        try {
            return new AttestedKeys(attestedKeys, new KeyAttestation(keyAttestation));
        } catch (InvalidClaimException e) {
            throw new InvalidProof("Invalid key attestation.  Invalid claims.", e);
        }
    }

    private Map<String, Object> toStringKeyedMap(Map<?, ?> map) {
        Map<String, Object> stringKeyedMap = new HashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new InvalidProof("Invalid key attestation.  Invalid attested key.");
            }
            stringKeyedMap.put(key, entry.getValue());
        }
        return stringKeyedMap;
    }

    private X509Certificate parseLeafCertificate(List<Base64> certificateChain) {
        if (CollectionUtils.isEmpty(certificateChain)) {
            throw new InvalidProof("Invalid key attestation.  Missing or empty x5c header.");
        }

        X509Certificate certificate = X509CertUtils.parse(certificateChain.getFirst().decode());
        if (certificate == null) {
            throw new InvalidProof("Invalid key attestation.  Invalid x5c certificate.");
        }
        return certificate;
    }

    private void validateSigningAlgorithm(JWSHeader jwsHeader) {
        if (!credentialIssuerServerProperties.getProofSigningAlgorithms().contains(jwsHeader.getAlgorithm().getName())) {
            throw new InvalidProof("Invalid jwt proof.  Unsupported signing algorithm.");
        }
    }

    private void validateBindingKey(JWK jwk) {
        if (!KeyType.EC.equals(jwk.getKeyType())) {
            throw new InvalidProof("Invalid jwt proof.  Unsupported key type.");
        }
    }

    private List<PublicKey> extractPublicKeys(List<JWK> bindingKeys) throws JOSEException {
        List<PublicKey> publicKeys = new ArrayList<>();
        for (JWK bindingKey : bindingKeys) {
            publicKeys.add(((ECKey) bindingKey).toPublicKey());
        }
        return publicKeys;
    }

}
