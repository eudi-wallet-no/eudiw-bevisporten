package net.eidas2sandkasse.trustlist;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateEncodingException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.Base64;
import java.util.Objects;

/**
 * Has a single constructor so that frameworks such as Spring can bind it directly from configuration.
 *
 * @param listType the list profile the list must match
 * @param uri HTTPS location of the signed list
 * @param listSigningCertificatePem PEM certificate of the list signer, configured independently of the list itself
 * @param connectTimeout TCP connect timeout against trustlist endpoints, default 3 seconds
 * @param readTimeout total request timeout for trustlist endpoints, default 5 seconds
 * @param cacheEnabled cache HTTP responses according to their cache headers
 */
public record TrustlistValidatorConfig(TrustlistType listType,
                                       URI uri,
                                       String listSigningCertificatePem,
                                       Duration connectTimeout,
                                       Duration readTimeout,
                                       boolean cacheEnabled) {

    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(5);

    public TrustlistValidatorConfig {
        Objects.requireNonNull(listType, "List type is required");
        Objects.requireNonNull(listSigningCertificatePem, "List signing certificate is required");
        parsePem(listSigningCertificatePem);
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            throw new TrustlistException("Trust list URI must be an absolute HTTPS URI");
        }
        connectTimeout = connectTimeout == null ? DEFAULT_CONNECT_TIMEOUT : connectTimeout;
        readTimeout = readTimeout == null ? DEFAULT_READ_TIMEOUT : readTimeout;
        if (connectTimeout.toMillis() < 1 || readTimeout.toMillis() < 1) {
            throw new TrustlistException("Timeouts must be at least one millisecond");
        }
    }

    /**
     * Default timeouts and caching enabled.
     */
    public static TrustlistValidatorConfig of(TrustlistType listType, URI uri, X509Certificate listSigningCertificate) {
        return new TrustlistValidatorConfig(listType, uri, toPem(listSigningCertificate), null, null, true);
    }

    public X509Certificate listSigningCertificate() {
        return parsePem(listSigningCertificatePem);
    }

    private static X509Certificate parsePem(String pem) {
        try {
            return (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(pem.strip().getBytes(StandardCharsets.US_ASCII)));
        } catch (CertificateException | ClassCastException e) {
            throw new TrustlistException("List signing certificate must be a PEM encoded X.509 certificate", e);
        }
    }

    private static String toPem(X509Certificate certificate) {
        Objects.requireNonNull(certificate, "List signing certificate is required");
        try {
            return "-----BEGIN CERTIFICATE-----\n"
                    + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(certificate.getEncoded())
                    + "\n-----END CERTIFICATE-----\n";
        } catch (CertificateEncodingException e) {
            throw new TrustlistException("List signing certificate could not be encoded", e);
        }
    }

}
