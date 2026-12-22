package net.eidas2sandkasse.trustlist;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@DisplayName("When validating trust lists, then invalid inputs are rejected")
class TrustlistValidatorTest {

    private static final URI LIST_URI = URI.create("https://lote.junit.eidas2sandkasse.dev/pid.jws");

    @Test
    @DisplayName("When the configuration is missing, then rejection is expected")
    void rejectsMissingConfig() {
        assertThrows(TrustlistException.class, () -> new TrustlistValidator(null));
    }

    @Test
    @DisplayName("When the list type, URI or signing certificate is invalid, then rejection is expected")
    void rejectsInvalidConfig() throws Exception {
        X509Certificate certificate = selfSignedCertificate();
        assertThrows(TrustlistException.class, () -> TrustlistValidatorConfig.of(null, LIST_URI, certificate));
        assertThrows(TrustlistException.class, () -> TrustlistValidatorConfig.of(TrustlistType.PID_PROVIDERS, LIST_URI, null));
        assertThrows(TrustlistException.class, () -> TrustlistValidatorConfig.of(TrustlistType.PID_PROVIDERS, URI.create("http://lote.junit.eidas2sandkasse.dev"), certificate));
        assertThrows(TrustlistException.class, () -> TrustlistValidatorConfig.of(TrustlistType.PID_PROVIDERS, null, certificate));
    }

    @Test
    @DisplayName("When a PEM certificate is converted, then the certificate is parsed")
    void convertsPemCertificate() throws Exception {
        String pem = new String(getClass().getResourceAsStream("/eidas2sandkasse-lote-signing-cert.pem").readAllBytes(), StandardCharsets.US_ASCII);
        X509Certificate certificate = TrustlistValidatorConfig.certificateFromPem(pem);
        assertEquals("CN=eidas2sandkasse-trustlist-systest", certificate.getSubjectX500Principal().getName().split(",")[0]);
    }

    @Test
    @DisplayName("When the PEM certificate is missing or invalid, then rejection is expected")
    void rejectsInvalidPem() {
        assertThrows(TrustlistException.class, () -> TrustlistValidatorConfig.certificateFromPem(null));
        assertThrows(TrustlistException.class, () -> TrustlistValidatorConfig.certificateFromPem(""));
        assertThrows(TrustlistException.class, () -> TrustlistValidatorConfig.certificateFromPem("-----BEGIN CERTIFICATE-----\nnot a certificate\n-----END CERTIFICATE-----"));
    }

    @Test
    @DisplayName("When the chain is empty, then rejection is expected")
    void rejectsEmptyChain() throws Exception {
        X509Certificate certificate = selfSignedCertificate();
        try (var validator = new TrustlistValidator(TrustlistValidatorConfig.of(TrustlistType.PID_PROVIDERS, LIST_URI, certificate))) {
            assertThrows(TrustlistException.class, () -> validator.validate(List.of(), TrustlistService.ISSUANCE));
            assertThrows(TrustlistException.class, () -> validator.validate((X509Certificate) null, TrustlistService.ISSUANCE));
            assertThrows(TrustlistException.class, () -> validator.validate(certificate, null));
        }
    }

    @Test
    @DisplayName("When configuration is bound with or without a format, then XML or the JSON default is selected")
    void bindsFormatAndPreservesLegacyConstructor() throws Exception {
        X509Certificate certificate = selfSignedCertificate();
        var oldConfig = new TrustlistValidatorConfig(TrustlistType.PID_PROVIDERS, LIST_URI, certificate, null, null, true);
        assertEquals(TrustlistFormat.JSON, oldConfig.format());
        var properties = new java.util.HashMap<String, Object>(Map.of(
                "list-type", "PID_PROVIDERS",
                "uri", LIST_URI.toString(),
                "list-signing-certificate", certificate));
        assertEquals(TrustlistFormat.JSON, bind(properties).format());
        properties.put("format", "XML");
        assertEquals(TrustlistFormat.XML, bind(properties).format());
        properties.put("format", "unsupported");
        assertThrows(BindException.class, () -> bind(properties));
    }

    private static TrustlistValidatorConfig bind(Map<String, Object> properties) {
        Binder binder = new Binder(new MapConfigurationPropertySource(properties));
        return binder.bind("", Bindable.of(TrustlistValidatorConfig.class)).get();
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
