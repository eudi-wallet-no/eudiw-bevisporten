package net.eidas2sandkasse.trustlist;

import org.springframework.boot.context.properties.bind.ConstructorBinding;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;

/**
 * Can be bound directly from application configuration.
 *
 * @param listType the list profile the list must match
 * @param uri HTTPS location of the signed list
 * @param listSigningCertificate certificate of the list signer, configured independently of the list itself
 * @param connectTimeout TCP connect timeout against trustlist endpoints, default 3 seconds
 * @param readTimeout total request timeout for trustlist endpoints, default 5 seconds
 * @param cacheEnabled cache HTTP responses according to their cache headers
 * @param format signed list format, defaults to JSON
 */
public record TrustlistValidatorConfig(TrustlistType listType,
                                       URI uri,
                                       X509Certificate listSigningCertificate,
                                       Duration connectTimeout,
                                       Duration readTimeout,
                                       boolean cacheEnabled,
                                       TrustlistFormat format) {

    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(5);

    @ConstructorBinding
    public TrustlistValidatorConfig {
        TrustlistException.requireNonNull(listType, "List type is required");
        TrustlistException.requireNonNull(listSigningCertificate, "List signing certificate is required");
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            throw new TrustlistException("Trust list URI must be an absolute HTTPS URI");
        }
        connectTimeout = connectTimeout == null ? DEFAULT_CONNECT_TIMEOUT : connectTimeout;
        readTimeout = readTimeout == null ? DEFAULT_READ_TIMEOUT : readTimeout;
        format = format == null ? TrustlistFormat.JSON : format;
        if (connectTimeout.toMillis() < 1 || readTimeout.toMillis() < 1) {
            throw new TrustlistException("Timeouts must be at least one millisecond");
        }
    }

    public TrustlistValidatorConfig(TrustlistType listType, URI uri, X509Certificate listSigningCertificate,
                                    Duration connectTimeout, Duration readTimeout, boolean cacheEnabled) {
        this(listType, uri, listSigningCertificate, connectTimeout, readTimeout, cacheEnabled, TrustlistFormat.JSON);
    }

    /**
     * Default timeouts and caching enabled.
     */
    public static TrustlistValidatorConfig of(TrustlistType listType, URI uri, X509Certificate listSigningCertificate) {
        return new TrustlistValidatorConfig(listType, uri, listSigningCertificate, null, null, true);
    }

    /**
     * For applications that configure the list signing certificate as PEM text.
     */
    public static X509Certificate certificateFromPem(String pem) {
        TrustlistException.requireNonNull(pem, "PEM certificate is required");
        try {
            return (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(pem.strip().getBytes(StandardCharsets.US_ASCII)));
        } catch (CertificateException | ClassCastException e) {
            throw new TrustlistException("Certificate must be a PEM encoded X.509 certificate", e);
        }
    }

}
