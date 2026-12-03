package no.idporten.eudiw.issuer.openid4vci.proofs;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.util.Base64;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import net.eidas2sandkasse.tsl.TokenStatusListValidator;
import no.idporten.eudiw.issuer.issuance.preauth.FeatureSwitches;
import no.idporten.eudiw.issuer.config.CredentialIssuerServerProperties;
import no.idporten.eudiw.issuer.config.CredentialIssuerTenant;
import no.idporten.eudiw.issuer.credentials.configurations.ExtendedCredentialConfiguration;
import no.idporten.eudiw.issuer.credentials.status.StatusList;
import no.idporten.eudiw.issuer.openid4vci.protocol.Proofs;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.net.URI;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static no.idporten.eudiw.issuer.TestData.ecKey;
import static no.idporten.eudiw.issuer.TestData.junitCredentialConfiguration;
import static no.idporten.eudiw.issuer.TestData.junitCredentialConfigurationWithKeyAttestationRequirements;
import static no.idporten.eudiw.issuer.TestData.junitIssuerTenant;
import static no.idporten.eudiw.issuer.TestData.selfSignedCertificate;
import static no.idporten.eudiw.issuer.TestData.statusListSignerCertificate;
import static no.idporten.eudiw.issuer.TestData.tokenStatus;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("When validation proofs")
@ExtendWith(MockitoExtension.class)
public class ProofServiceTest {

    @Spy
    CredentialIssuerServerProperties credentialIssuerServerProperties;

    @Mock
    TokenStatusListValidator tokenStatusListValidator;

    @Spy
    FeatureSwitches featureSwitches = new FeatureSwitches();

    @InjectMocks
    ProofService proofService;

    private static final AttestationStatus KEY_STORAGE_STATUS = new AttestationStatus(
            new StatusList(42, URI.create("https://wallet-provider.junit.eidas2sandkasse.dev/ka-statuslists/1")),
            new Date(4102444800000L));


    Proofs createJWTProofs(String... jwts) {
        Proofs proof = new Proofs();
        proof.setJwt(List.of(jwts));
        return proof;
    }

    Proofs createAttestationProofs(String... attestations) {
        Proofs proof = new Proofs();
        proof.setAttestation(List.of(attestations));
        return proof;
    }

    @BeforeEach
    void setUpProperties() {
        credentialIssuerServerProperties.setProofSigningAlgorithms(List.of(JWSAlgorithm.ES256.getName()));
        credentialIssuerServerProperties.setCredentialIssuer(URI.create("https://utsteder.test.eidas2sandkasse.net"));
    }


    @DisplayName("then a proof from android reference wallet is accepted")
    @Test
    void testValidProofFromAndroidWallet() throws Exception {
       String jwt = "eyJhbGciOiJFUzI1NiIsInR5cCI6Im9wZW5pZDR2Y2ktcHJvb2Yrand0IiwiandrIjp7Imt0eSI6IkVDIiwiY3J2IjoiUC0yNTYiLCJ4IjoiOWRvODhIMGdTQWhfd1YxQzRFbF90dHlBejBQSVlXR2dOclVjbFVSMUNuNCIsInkiOiJwRUNocDhVaWVZZm5mSXQ4cWlQUmNLbVRVRDZGdTBkaXgySFVXX2xBVXk4In19.eyJhdWQiOiJodHRwczovL3V0c3RlZGVyLnRlc3QuZWlkYXMyc2FuZGthc3NlLm5ldCIsImlhdCI6MTc2Mjk1MTI4NSwiaXNzIjoid2FsbGV0LWRldiIsIm5vbmNlIjoiZzVsSERxVVdId1hlOGNpQlF2ZU8yMjQ4YzVQS3JSZDZranRfZ3NvR1dvSSJ9.5RL_YVDljEoWCZxyxWA2y5t0yBpSyOl91Om8huBuyPEOtfrAqULD2rvy79K7XCU65ZeuB2ySLynd03u0xAJq8Q";
       Proofs proofs = createJWTProofs(jwt);
        CredentialIssuerTenant credentialIssuerTenant = CredentialIssuerTenant.builder()
                .credentialIssuer(URI.create("https://utsteder.test.eidas2sandkasse.net"))
                .build();
       BindingKeys bindingKeys = proofService.validateProofs(credentialIssuerTenant, junitCredentialConfiguration(), proofs);
       assertEquals(1, bindingKeys.keys().size());
       AttestedKeys attestedKeys = bindingKeys.keys().getFirst();
       assertEquals(1, attestedKeys.keys().size());
       assertFalse(attestedKeys.isAttested());
       assertNull(attestedKeys.keyAttestation());
       verify(tokenStatusListValidator, never()).resolve(any(), anyLong());
    }

    @DisplayName("then all binding keys from valid key attestation is returned")
    @Test
    void shouldReturnAllKeysFromValidKeyAttestation() throws Exception {
        givenKeyStorageStatusIsValid();
        ECKey attestationSigningKey = ecKey();
        ECKey firstAttestedKey = ecKey();
        ECKey secondAttestedKey = ecKey();
        String keyAttestation = createKeyAttestation(
                attestationSigningKey,
                selfSignedCertificate(attestationSigningKey),
                List.of(firstAttestedKey, secondAttestedKey),
                "nnn",
                true);
        String jwtProof = createJwtProof(firstAttestedKey, keyAttestation);

        BindingKeys bindingKeys = proofService.validateProofs(junitIssuerTenant(), junitCredentialConfiguration(), createJWTProofs(jwtProof));

        assertEquals(1, bindingKeys.keys().size());
        AttestedKeys attestedKeys = bindingKeys.keys().getFirst();
        assertEquals(
                List.of(firstAttestedKey.toPublicJWK(), secondAttestedKey.toPublicJWK()),
                attestedKeys.keys());
        assertTrue(attestedKeys.isAttested());
        assertEquals(keyAttestation, attestedKeys.keyAttestation().jwt().serialize());
        assertEquals(KEY_STORAGE_STATUS, attestedKeys.keyAttestation().keyStorageStatus());
    }

    @DisplayName("then all binding keys from valid attestation proof is returned")
    @Test
    void shouldReturnAllKeysFromAttestationProof() throws Exception {
        givenKeyStorageStatusIsValid();
        ECKey attestationSigningKey = ecKey();
        ECKey firstAttestedKey = ecKey();
        ECKey secondAttestedKey = ecKey();
        String keyAttestation = createKeyAttestation(
                attestationSigningKey,
                selfSignedCertificate(attestationSigningKey),
                List.of(firstAttestedKey, secondAttestedKey),
                "nnn",
                true);

        BindingKeys bindingKeys = proofService.validateProofs(
                junitIssuerTenant(),
                junitCredentialConfiguration(),
                createAttestationProofs(keyAttestation));

        assertEquals(1, bindingKeys.keys().size());
        AttestedKeys attestedKeys = bindingKeys.keys().getFirst();
        assertEquals(
                List.of(firstAttestedKey.toPublicJWK(), secondAttestedKey.toPublicJWK()),
                attestedKeys.keys());
        assertTrue(attestedKeys.isAttested());
        assertEquals(keyAttestation, attestedKeys.keyAttestation().jwt().serialize());
        assertEquals(KEY_STORAGE_STATUS, attestedKeys.keyAttestation().keyStorageStatus());
    }

    @DisplayName("then a key attestation with invalid signature is rejected")
    @Test
    void shouldRejectKeyAttestationWithInvalidSignature() throws Exception {
        ECKey certificateKey = ecKey();
        ECKey signingKey = ecKey();
        ECKey attestedKey = ecKey();
        String keyAttestation = createKeyAttestation(
                signingKey,
                selfSignedCertificate(certificateKey),
                List.of(attestedKey),
                "nnn",
                true);
        String jwtProof = createJwtProof(attestedKey, keyAttestation);

        assertThrows(
                InvalidProof.class,
                () -> proofService.validateProofs(junitIssuerTenant(), junitCredentialConfiguration(), createJWTProofs(jwtProof)));
    }

    @DisplayName("then a key attestation without a signing certificate is rejected")
    @Test
    void shouldRejectKeyAttestationWithoutCertificate() throws Exception {
        ECKey attestationSigningKey = ecKey();
        ECKey attestedKey = ecKey();
        String keyAttestation = createKeyAttestation(
                attestationSigningKey,
                null,
                List.of(attestedKey),
                "nnn",
                false);
        String jwtProof = createJwtProof(attestedKey, keyAttestation);

        assertThrows(
                InvalidProof.class,
                () -> proofService.validateProofs(junitIssuerTenant(), junitCredentialConfiguration(), createJWTProofs(jwtProof)));
    }

    @DisplayName("then a key attestation without attested keys is rejected")
    @Test
    void shouldRejectKeyAttestationWithoutAttestedKeys() throws Exception {
        ECKey attestationSigningKey = ecKey();
        ECKey proofSigningKey = ecKey();
        String keyAttestation = createKeyAttestation(
                attestationSigningKey,
                selfSignedCertificate(attestationSigningKey),
                null,
                "nnn",
                true);
        String jwtProof = createJwtProof(proofSigningKey, keyAttestation);

        assertThrows(
                InvalidProof.class,
                () -> proofService.validateProofs(junitIssuerTenant(), junitCredentialConfiguration(), createJWTProofs(jwtProof)));
    }

    @DisplayName("then a proof not signed by an attested key is rejected")
    @Test
    void shouldRejectProofNotSignedByAnAttestedKey() throws Exception {
        ECKey attestationSigningKey = ecKey();
        ECKey attestedKey = ecKey();
        ECKey proofSigningKey = ecKey();
        String keyAttestation = createKeyAttestation(
                attestationSigningKey,
                selfSignedCertificate(attestationSigningKey),
                List.of(attestedKey),
                "nnn",
                true);
        String jwtProof = createJwtProof(proofSigningKey, keyAttestation);

        assertThrows(
                InvalidProof.class,
                () -> proofService.validateProofs(junitIssuerTenant(), junitCredentialConfiguration(), createJWTProofs(jwtProof)));
    }

    @DisplayName("then a key attestation with invalid token status list status is rejected")
    @Test
    void shouldRejectKeyAttestationWithInvalidKeyStorageStatus() throws Exception {
        ECKey attestationSigningKey = ecKey();
        ECKey attestedKey = ecKey();
        String keyAttestation = createKeyAttestation(
                attestationSigningKey,
                selfSignedCertificate(attestationSigningKey),
                List.of(attestedKey),
                "nnn",
                true,
                Map.of("status", Map.of("status_list", Map.of("idx", 42))));
        String jwtProof = createJwtProof(attestedKey, keyAttestation);

        InvalidProof e = assertThrows(
                InvalidProof.class,
                () -> proofService.validateProofs(junitIssuerTenant(), junitCredentialConfiguration(), createJWTProofs(jwtProof)));
        assertEquals("Invalid key attestation.  Invalid claims.", e.getErrorDescription());
    }

    @DisplayName("then a key attestation without token status list reference is rejected")
    @Test
    void shouldRejectKeyAttestationWithoutKeyStorageStatus() throws Exception {
        assertRejected(createKeyAttestationProof(null), "Invalid key attestation.  Missing status list reference.");
        verify(tokenStatusListValidator, never()).resolve(any(), anyLong());
    }

    @DisplayName("then a key attestation without token status list reference is rejected")
    @Test
    void shouldRejectKeyAttestationWithoutTokenStatusListReferenceReference() throws Exception {
        String jwtProof = createKeyAttestationProof(Map.of("exp", KEY_STORAGE_STATUS.exp().getTime() / 1000));
        assertRejected(jwtProof, "Invalid key attestation.  Missing status list reference.");
        verify(tokenStatusListValidator, never()).resolve(any(), anyLong());
    }

    @DisplayName("then a key attestation with revoked status is rejected")
    @Test
    void shouldRejectRevokedKeyAttestation() throws Exception {
        when(tokenStatusListValidator.resolve(KEY_STORAGE_STATUS.statusList().uri(), KEY_STORAGE_STATUS.statusList().index()))
                .thenReturn(tokenStatus(1, statusListSignerCertificate()));
        assertRejected(createKeyAttestationProof(), "Invalid key attestation.  Key attestation is revoked.");
    }

    @DisplayName("then a key attestation with unchecked status (temporary error situation) is rejected")
    @Test
    void shouldRejectKeyAttestationWhenTokenStatusListReferenceCannotBeChecked() throws Exception {
        when(tokenStatusListValidator.resolve(KEY_STORAGE_STATUS.statusList().uri(), KEY_STORAGE_STATUS.statusList().index()))
                .thenThrow(new IllegalStateException("status list unavailable"));
        assertRejected(createKeyAttestationProof(), "Invalid key attestation.  Unable to check status list.");
    }

    @DisplayName("then a token status list reference is checked only once for a set of key attestations")
    @Test
    void shouldCheckSameTokenStatusListReferenceReferenceOnlyOnce() throws Exception {
        givenKeyStorageStatusIsValid();
        ECKey attestationSigningKey = ecKey();
        ECKey attestedKey = ecKey();
        String keyAttestation = createKeyAttestation(
                attestationSigningKey,
                selfSignedCertificate(attestationSigningKey),
                List.of(attestedKey),
                "nnn",
                true);
        Proofs proofs = createJWTProofs(createJwtProof(attestedKey, keyAttestation), createJwtProof(attestedKey, keyAttestation));

        BindingKeys bindingKeys = proofService.validateProofs(junitIssuerTenant(), junitCredentialConfiguration(), proofs);

        assertEquals(2, bindingKeys.keys().size());
        verify(tokenStatusListValidator).resolve(KEY_STORAGE_STATUS.statusList().uri(), KEY_STORAGE_STATUS.statusList().index());
    }

    @DisplayName("then a key attestation with supported key storage and user authentication is accepted")
    @Test
    void shouldAcceptKeyAttestationWithSupportedKeyStorageAndUserAuthentication() throws Exception {
        givenKeyStorageStatusIsValid();
        String jwtProof = createKeyAttestationProof(List.of("iso_18045_moderate"), List.of("iso_18045_basic", "iso_18045_high"));

        BindingKeys bindingKeys = proofService.validateProofs(
                junitIssuerTenant(), junitCredentialConfigurationWithKeyAttestationRequirements(), createJWTProofs(jwtProof));

        assertTrue(bindingKeys.keys().getFirst().isAttested());
    }

    @DisplayName("then a key attestation with unsupported key storage is rejected")
    @Test
    void shouldRejectKeyAttestationWithUnsupportedKeyStorage() throws Exception {
        String jwtProof = createKeyAttestationProof(List.of("iso_18045_basic"), List.of("iso_18045_high"));
        assertRejected(junitCredentialConfigurationWithKeyAttestationRequirements(), jwtProof,
                "Invalid key attestation.  Unsupported key storage.");
        verify(tokenStatusListValidator, never()).resolve(any(), anyLong());
    }

    @DisplayName("then a key attestation with unsupported user authentication is rejected")
    @Test
    void shouldRejectKeyAttestationWithUnsupportedUserAuthentication() throws Exception {
        String jwtProof = createKeyAttestationProof(List.of("iso_18045_high"), List.of("iso_18045_basic"));
        assertRejected(junitCredentialConfigurationWithKeyAttestationRequirements(), jwtProof,
                "Invalid key attestation.  Unsupported user authentication.");
    }

    @DisplayName("then a key attestation missing required key storage and/or user authentication is rejected")
    @Test
    void shouldRejectKeyAttestationWithoutKeyStorageAndUserAuthenticationWhenRequired() throws Exception {
        assertRejected(junitCredentialConfigurationWithKeyAttestationRequirements(), createKeyAttestationProof(),
                "Invalid key attestation.  Unsupported key storage.");
    }

    @DisplayName("then a key attestation with unsupported key storage and/or user authentication is rejected")
    @Test
    void shouldRejectUnsupportedAttestationProof() throws Exception {
        ECKey attestationSigningKey = ecKey();
        String keyAttestation = createKeyAttestation(
                attestationSigningKey,
                selfSignedCertificate(attestationSigningKey),
                List.of(ecKey()),
                "nnn",
                true,
                defaultKeyStorageStatus(),
                Map.of("key_storage", List.of("iso_18045_basic"), "user_authentication", List.of("iso_18045_high")));

        InvalidProof e = assertThrows(
                InvalidProof.class,
                () -> proofService.validateProofs(
                        junitIssuerTenant(),
                        junitCredentialConfigurationWithKeyAttestationRequirements(),
                        createAttestationProofs(keyAttestation)));
        assertEquals("Invalid key attestation.  Unsupported key storage.", e.getErrorDescription());
    }

    @DisplayName("then unsupported key storage and user authentication are accepted when the feature is disabled")
    @Test
    void shouldAcceptUnsupportedKeyStorageAndUserAuthenticationWhenFeatureDisabled() throws Exception {
        featureSwitches.setKeyAttestationRequirementsEnabled(false);
        givenKeyStorageStatusIsValid();
        String jwtProof = createKeyAttestationProof(List.of("iso_18045_basic"), List.of("iso_18045_basic"));

        BindingKeys bindingKeys = proofService.validateProofs(
                junitIssuerTenant(), junitCredentialConfigurationWithKeyAttestationRequirements(), createJWTProofs(jwtProof));

        assertTrue(bindingKeys.keys().getFirst().isAttested());
    }

    @DisplayName("then an key attestation with any key storage or user authentication is accepted if none is required")
    @Test
    void shouldAcceptAnyKeyStorageAndUserAuthenticationWhenNotRequired() throws Exception {
        givenKeyStorageStatusIsValid();
        String jwtProof = createKeyAttestationProof(List.of("iso_18045_basic"), List.of("iso_18045_basic"));

        BindingKeys bindingKeys = proofService.validateProofs(junitIssuerTenant(), junitCredentialConfiguration(), createJWTProofs(jwtProof));

        assertTrue(bindingKeys.keys().getFirst().isAttested());
    }

    @DisplayName("then configured key storage is required on key attestation")
    @Test
    void shouldOnlyRequireConfiguredProperty() throws Exception {
        givenKeyStorageStatusIsValid();
        ExtendedCredentialConfiguration credentialConfiguration = junitCredentialConfigurationWithKeyAttestationRequirements();
        credentialConfiguration.setUserAuthentication(List.of());
        String jwtProof = createKeyAttestationProof(List.of("iso_18045_high"), List.of());

        BindingKeys bindingKeys = proofService.validateProofs(junitIssuerTenant(), credentialConfiguration, createJWTProofs(jwtProof));

        assertTrue(bindingKeys.keys().getFirst().isAttested());
    }

    private void givenKeyStorageStatusIsValid() {
        when(tokenStatusListValidator.resolve(KEY_STORAGE_STATUS.statusList().uri(), KEY_STORAGE_STATUS.statusList().index()))
                .thenReturn(tokenStatus(0, statusListSignerCertificate()));
    }

    private void assertRejected(String jwtProof, String expectedErrorDescription) {
        assertRejected(junitCredentialConfiguration(), jwtProof, expectedErrorDescription);
    }

    private void assertRejected(ExtendedCredentialConfiguration credentialConfiguration, String jwtProof, String expectedErrorDescription) {
        InvalidProof e = assertThrows(
                InvalidProof.class,
                () -> proofService.validateProofs(junitIssuerTenant(), credentialConfiguration, createJWTProofs(jwtProof)));
        assertEquals(expectedErrorDescription, e.getErrorDescription());
    }

    private String createKeyAttestationProof(List<String> keyStorage, List<String> userAuthentication) throws Exception {
        ECKey attestationSigningKey = ecKey();
        ECKey attestedKey = ecKey();
        String keyAttestation = createKeyAttestation(
                attestationSigningKey,
                selfSignedCertificate(attestationSigningKey),
                List.of(attestedKey),
                "nnn",
                true,
                defaultKeyStorageStatus(),
                Map.of("key_storage", keyStorage, "user_authentication", userAuthentication));
        return createJwtProof(attestedKey, keyAttestation);
    }

    private String createKeyAttestationProof() throws Exception {
        ECKey attestationSigningKey = ecKey();
        ECKey attestedKey = ecKey();
        String keyAttestation = createKeyAttestation(
                attestationSigningKey,
                selfSignedCertificate(attestationSigningKey),
                List.of(attestedKey),
                "nnn",
                true);
        return createJwtProof(attestedKey, keyAttestation);
    }

    private String createKeyAttestationProof(Object keyStorageStatus) throws Exception {
        ECKey attestationSigningKey = ecKey();
        ECKey attestedKey = ecKey();
        String keyAttestation = createKeyAttestation(
                attestationSigningKey,
                selfSignedCertificate(attestationSigningKey),
                List.of(attestedKey),
                "nnn",
                true,
                keyStorageStatus);
        return createJwtProof(attestedKey, keyAttestation);
    }

    private String createKeyAttestation(
            ECKey signingKey,
            X509Certificate certificate,
            List<ECKey> attestedKeys,
            String nonce,
            boolean includeCertificate) throws Exception {
        return createKeyAttestation(signingKey, certificate, attestedKeys, nonce, includeCertificate, defaultKeyStorageStatus());
    }

    private Map<String, Object> defaultKeyStorageStatus() {
        return Map.of(
                "status", Map.of("status_list", Map.of(
                        "idx", KEY_STORAGE_STATUS.statusList().index(),
                        "uri", KEY_STORAGE_STATUS.statusList().uri().toString())),
                "exp", KEY_STORAGE_STATUS.exp().getTime() / 1000);
    }

    private String createKeyAttestation(
            ECKey signingKey,
            X509Certificate certificate,
            List<ECKey> attestedKeys,
            String nonce,
            boolean includeCertificate,
            Object keyStorageStatus) throws Exception {
        return createKeyAttestation(signingKey, certificate, attestedKeys, nonce, includeCertificate, keyStorageStatus, Map.of());
    }

    private String createKeyAttestation(
            ECKey signingKey,
            X509Certificate certificate,
            List<ECKey> attestedKeys,
            String nonce,
            boolean includeCertificate,
            Object keyStorageStatus,
            Map<String, Object> additionalClaims) throws Exception {
        JWSHeader.Builder header = new JWSHeader.Builder(JWSAlgorithm.ES256)
                .type(new JOSEObjectType("key-attestation+jwt"));
        if (includeCertificate) {
            header.x509CertChain(List.of(Base64.encode(certificate.getEncoded())));
        }
        JWTClaimsSet.Builder claimsBuilder = new JWTClaimsSet.Builder();
        additionalClaims.forEach(claimsBuilder::claim);
        JWTClaimsSet claims = claimsBuilder
                .issueTime(new Date())
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .claim(
                        "attested_keys",
                        attestedKeys == null
                                ? null
                                : attestedKeys.stream().map(JWK::toPublicJWK).map(JWK::toJSONObject).toList())
                .claim("nonce", nonce)
                .claim("key_storage_status", keyStorageStatus)
                .build();
        SignedJWT keyAttestation = new SignedJWT(header.build(), claims);
        keyAttestation.sign(new ECDSASigner(signingKey));
        return keyAttestation.serialize();
    }

    private String createJwtProof(ECKey signingKey, String keyAttestation) throws Exception {
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.ES256)
                .type(new JOSEObjectType("openid4vci-proof+jwt"))
                .keyID("0")
                .customParam("key_attestation", keyAttestation)
                .build();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .audience(junitIssuerTenant().getCredentialIssuer().toString())
                .issueTime(new Date())
                .claim("nonce", "nonce")
                .build();
        SignedJWT jwtProof = new SignedJWT(header, claims);
        jwtProof.sign(new ECDSASigner(signingKey));
        return jwtProof.serialize();
    }

}
