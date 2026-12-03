package no.idporten.eudiw.issuer;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.util.X509CertUtils;
import com.nimbusds.jwt.JWT;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import net.eidas2sandkasse.tsl.StatusListFormat;
import net.eidas2sandkasse.tsl.TokenStatus;
import no.idporten.eudiw.issuer.config.ClasspathCredentialConfigurationSource;
import no.idporten.eudiw.issuer.config.CredentialConfigurationSource;
import no.idporten.eudiw.issuer.config.CredentialIssuerTenant;
import no.idporten.eudiw.issuer.config.LocalResourceProperties;
import no.idporten.eudiw.issuer.credentials.configurations.CredentialIssuerContext;
import no.idporten.eudiw.issuer.credentials.configurations.ExtendedClaimsDescription;
import no.idporten.eudiw.issuer.credentials.configurations.ExtendedCredentialConfiguration;
import no.idporten.eudiw.issuer.credentials.configurations.ExtendedCredentialMetadata;
import no.idporten.eudiw.issuer.credentials.types.ClaimDataType;
import no.idporten.eudiw.issuer.issuance.preauth.IssuanceTransactionId;
import no.idporten.eudiw.issuer.openid4vci.metadata.Display;
import no.idporten.eudiw.issuer.openid4vci.proofs.AttestedKeys;
import no.idporten.eudiw.issuer.openid4vci.proofs.BindingKeys;
import no.idporten.eudiw.issuer.openid4vci.proofs.KeyAttestation;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.math.BigInteger;
import java.net.URI;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * Class helping with test data.
 */
public class TestData {

    /**
     * Creates a credential issuer tenant with the given tenant id and a credential issuer URI based on the tenant id.
     */
    public static CredentialIssuerTenant credentialIssuerTenant(String tenant) {
        return CredentialIssuerTenant.builder().id(tenant).credentialIssuer(URI.create("http://junit-issuer.eidas2sandkasse.dev/%s".formatted(tenant))).build();
    }

    /**
     * A default credential issuer for junit tests.
     */
    public static CredentialIssuerTenant junitIssuerTenant() {
        return credentialIssuerTenant("junit");
    }

    /**
     * A default and very plain credential configuration for junit tests.
     */
    public static ExtendedCredentialConfiguration junitCredentialConfiguration() {
        return ExtendedCredentialConfiguration.builder()
                .credentialConfigurationId("junit-ccid")
                .extendedCredentialMetadata(new ExtendedCredentialMetadata(
                        List.of(new Display("no", "Junit doc", "Kun for junit-tester")),
                        List.of(new ExtendedClaimsDescription(null, "c", ClaimDataType.STRING, Map.of("no", "c1"), true, ".*"))))
                .credentialIssuerContext(new CredentialIssuerContext())
                .build();
    }

    /**
     * Credential configuration for junit tests requiring key attestations with high or moderate key storage and user authentication.
     */
    public static ExtendedCredentialConfiguration junitCredentialConfigurationWithKeyAttestationRequirements() {
        ExtendedCredentialConfiguration credentialConfiguration = junitCredentialConfiguration();
        credentialConfiguration.setKeyStorage(List.of("iso_18045_high", "iso_18045_moderate"));
        credentialConfiguration.setUserAuthentication(List.of("iso_18045_high", "iso_18045_moderate"));
        return credentialConfiguration;
    }

    public static ExtendedCredentialConfiguration credentialConfigurationFromClasspath(String uri) {
        CredentialConfigurationSource credentialConfigurationSource = new ClasspathCredentialConfigurationSource(new LocalResourceProperties(List.of(URI.create(uri))));
        credentialConfigurationSource.init();
        return credentialConfigurationSource.retrieve().getFirst();
    }

    /**
     * A plain access_token with subject claim
     */
    public static JWT accessToken(String subject) {
        return new PlainJWT(new JWTClaimsSet.Builder().subject(subject).build());
    }

    /**
     * A plain access_token for pre-authorization with pid and tx_id claim
     */
    public static JWT preAuthAccessToken(String personIdentifier, IssuanceTransactionId txId) {
        return new PlainJWT(new JWTClaimsSet.Builder()
                .claim("pid", personIdentifier)
                .claim("tx_id", txId.getValue())
                .build());
    }

    public static String syntheticPersonIdentifier() {
        return "03866599717";
    }

    /**
     * Binding keys without any validated proofs
     */
    public static BindingKeys bindingKeys() {
        return new BindingKeys(List.of());
    }

    /**
     * A signed wallet instance attestation.
     */
    public static SignedJWT walletInstanceAttestationJwt() {
        return walletInstanceAttestationJwt(new JWTClaimsSet.Builder()
                .claim("wallet_name", "junit-wallet")
                .claim("client_status", Map.of(
                        "status", Map.of("status_list", Map.of(
                                "idx", 1337,
                                "uri", "https://wallet-provider.junit.eidas2sandkasse.dev/wia-statuslists/42")),
                        "exp", 4102444800L))
                .build());
    }

    /**
     * A signed wallet instance attestation with the given claims.
     */
    public static SignedJWT walletInstanceAttestationJwt(JWTClaimsSet claims) {
        return signedJwt(claims);
    }

    /**
     * A signed key attestation with key storage status.
     */
    public static SignedJWT keyAttestationJwt() {
        return keyAttestationJwt(new JWTClaimsSet.Builder()
                .claim("key_storage_status", Map.of(
                        "status", Map.of("status_list", Map.of(
                                "idx", 4711,
                                "uri", "https://wallet-provider.junit.eidas2sandkasse.dev/ka-statuslists/7")),
                        "exp", 4102444800L))
                .build());
    }

    /**
     * Binding keys from two proofs attested by the same key attestation.
     */
    public static BindingKeys attestedBindingKeys() {
        KeyAttestation keyAttestation = new KeyAttestation(keyAttestationJwt(new JWTClaimsSet.Builder()
                .claim("key_storage", List.of("iso_18045_high"))
                .claim("user_authentication", List.of("iso_18045_moderate"))
                .claim("certification", "https://certification.junit.eidas2sandkasse.dev/wscd/1337")
                .claim("attested_keys", List.of(ecKey().toPublicJWK().toJSONObject()))
                .claim("key_storage_status", Map.of(
                        "status", Map.of("status_list", Map.of(
                                "idx", 4711,
                                "uri", "https://wallet-provider.junit.eidas2sandkasse.dev/ka-statuslists/7")),
                        "exp", 4102444800L))
                .build()));
        return new BindingKeys(List.of(
                new AttestedKeys(List.of(), keyAttestation),
                new AttestedKeys(List.of(), keyAttestation)));
    }

    /**
     * A signed key attestation with the given claims.
     */
    public static SignedJWT keyAttestationJwt(JWTClaimsSet claims) {
        return signedJwt(claims);
    }

    private static SignedJWT signedJwt(JWTClaimsSet claims) {
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.ES256), claims);
            jwt.sign(new ECDSASigner(ecKey()));
            return jwt;
        } catch (JOSEException e) {
            throw new IllegalStateException("Failed to create signed JWT", e);
        }
    }

    /**
     * A new P-256 EC key pair.
     */
    public static ECKey ecKey() {
        try {
            return new ECKeyGenerator(Curve.P_256).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException("Failed to generate EC key", e);
        }
    }

    /**
     * A self-signed certificate for the key, valid for a few minutes.
     */
    public static X509Certificate selfSignedCertificate(ECKey key) {
        try {
            Instant now = Instant.now();
            X500Name subject = new X500Name("CN=Junit Test");
            var certificateBuilder = new JcaX509v3CertificateBuilder(
                    subject,
                    BigInteger.ONE,
                    Date.from(now.minusSeconds(60)),
                    Date.from(now.plusSeconds(300)),
                    subject,
                    key.toECPublicKey());
            var contentSigner = new JcaContentSignerBuilder("SHA256withECDSA").build(key.toECPrivateKey());
            return new JcaX509CertificateConverter().getCertificate(certificateBuilder.build(contentSigner));
        } catch (JOSEException | OperatorCreationException | CertificateException e) {
            throw new IllegalStateException("Failed to create self-signed certificate", e);
        }
    }

    /**
     * Certificate for status lists signed by the wallet provider.
     */
    public static X509Certificate statusListSignerCertificate() {
        return X509CertUtils.parse(Base64.getDecoder().decode("MIIBJjCBzKADAgECAgYBnhtoXDQwCgYIKoZIzj0EAwIwGjEYMBYGA1UEAwwPY2xpZW50LWF0dGVzdGVyMB4XDTI2MDUxMjA4NTgwNFoXDTI3MDMwODA4NTgwNFowGjEYMBYGA1UEAwwPY2xpZW50LWF0dGVzdGVyMFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEHYcDXOZC5/+HkTQbLNchOVzURImyNIjBCxPxJ/bDq1dMtej4zvyx9DWRrfFDSJ+hLUWUlsLcy8cHgCa3eCOhlTAKBggqhkjOPQQDAgNJADBGAiEAgGImI4eYd52Qqq6Q4aa/H3sk3Jqj7hRKocmYLJ1IEUsCIQDL4qJBw6JHFnBX1vEDbxmWuR4inapgOcsv4WtP+YKpJA=="));
    }

    public static TokenStatus tokenStatus(int status, X509Certificate signerCertificate) {
        return new TokenStatus(status, StatusListFormat.JWT, signerCertificate);
    }

}
