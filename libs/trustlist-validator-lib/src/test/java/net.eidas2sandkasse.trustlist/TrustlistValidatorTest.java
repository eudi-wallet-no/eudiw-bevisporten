package net.eidas2sandkasse.trustlist;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.math.BigInteger;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Date;
import java.security.cert.X509Certificate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@DisplayName("When validating trust lists, then invalid inputs are rejected")
class TrustlistValidatorTest {

    private static final URI LIST_URI = URI.create("https://lote.junit.eidas2sandkasse.dev/pid.jws");

    @Test
    @DisplayName("When the configuration is missing, then rejection is expected")
    void rejectsMissingConfig() {
        assertThrows(NullPointerException.class, () -> new TrustlistValidator(null));
    }

    @Test
    @DisplayName("When the list type, URI or signing certificate is invalid, then rejection is expected")
    void rejectsInvalidConfig() throws Exception {
        X509Certificate certificate = selfSignedCertificate();
        assertThrows(NullPointerException.class, () -> TrustlistValidatorConfig.of(null, LIST_URI, certificate));
        assertThrows(NullPointerException.class, () -> TrustlistValidatorConfig.of(TrustlistType.PID_PROVIDERS, LIST_URI, null));
        assertThrows(TrustlistException.class, () -> TrustlistValidatorConfig.of(TrustlistType.PID_PROVIDERS, URI.create("http://lote.junit.eidas2sandkasse.dev"), certificate));
        assertThrows(TrustlistException.class, () -> TrustlistValidatorConfig.of(TrustlistType.PID_PROVIDERS, null, certificate));
    }

    @Test
    @DisplayName("When the signing certificate is given as PEM, then it is parsed")
    void acceptsPemSigningCertificate() throws Exception {
        String pem = new String(getClass().getResourceAsStream("/eidas2sandkasse-lote-signing-cert.pem").readAllBytes(), StandardCharsets.US_ASCII);
        var config = new TrustlistValidatorConfig(TrustlistType.WALLET_PROVIDERS, LIST_URI, pem, null, null, true);
        assertEquals("CN=eidas2sandkasse-trustlist-systest", config.listSigningCertificate().getSubjectX500Principal().getName().split(",")[0]);
    }

    @Test
    @DisplayName("When the signing certificate is given as X509Certificate, then the same certificate is used")
    void acceptsX509SigningCertificate() throws Exception {
        X509Certificate certificate = selfSignedCertificate();
        assertEquals(certificate, TrustlistValidatorConfig.of(TrustlistType.PID_PROVIDERS, LIST_URI, certificate).listSigningCertificate());
    }

    @Test
    @DisplayName("When the signing certificate PEM is invalid, then rejection is expected")
    void rejectsInvalidPem() {
        assertThrows(NullPointerException.class, () -> new TrustlistValidatorConfig(TrustlistType.PID_PROVIDERS, LIST_URI, null, null, null, true));
        assertThrows(TrustlistException.class, () -> new TrustlistValidatorConfig(TrustlistType.PID_PROVIDERS, LIST_URI, "", null, null, true));
        assertThrows(TrustlistException.class, () -> new TrustlistValidatorConfig(TrustlistType.PID_PROVIDERS, LIST_URI, "-----BEGIN CERTIFICATE-----\nnot a certificate\n-----END CERTIFICATE-----", null, null, true));
    }

    @Test
    @DisplayName("When the chain is empty, then rejection is expected")
    void rejectsEmptyChain() throws Exception {
        X509Certificate certificate = selfSignedCertificate();
        try (var validator = new TrustlistValidator(TrustlistValidatorConfig.of(TrustlistType.PID_PROVIDERS, LIST_URI, certificate))) {
            assertThrows(TrustlistException.class, () -> validator.validate(List.of(), TrustlistService.ISSUANCE));
        }
    }

    private static X509Certificate selfSignedCertificate() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(256);
        KeyPair keyPair = generator.generateKeyPair();
        X500Name name = new X500Name("CN=lote-signer");
        Instant now = Instant.now();
        return new JcaX509CertificateConverter().getCertificate(new JcaX509v3CertificateBuilder(name, BigInteger.ONE,
                Date.from(now.minusSeconds(60)), Date.from(now.plusSeconds(3600)), name, keyPair.getPublic())
                .build(new JcaContentSignerBuilder("SHA256withECDSA").build(keyPair.getPrivate())));
    }
}
