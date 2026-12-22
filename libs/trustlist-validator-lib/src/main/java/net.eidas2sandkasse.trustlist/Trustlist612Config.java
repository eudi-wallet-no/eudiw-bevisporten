package net.eidas2sandkasse.trustlist;

import java.net.URI;
import java.security.cert.X509Certificate;
import java.time.Duration;

/**
 * Configuration for a standalone ETSI 119 612 list.
 */
public record Trustlist612Config(URI uri, X509Certificate listSigningCertificate,
                                 Duration connectTimeout, Duration readTimeout) {
    public Trustlist612Config {
        TrustlistException.requireNonNull(listSigningCertificate, "List signing certificate is required");
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            throw new TrustlistException("Trust list URI must be an absolute HTTPS URI");
        }
        connectTimeout = connectTimeout == null ? Duration.ofSeconds(3) : connectTimeout;
        readTimeout = readTimeout == null ? Duration.ofSeconds(5) : readTimeout;
        if (connectTimeout.toMillis() < 1 || readTimeout.toMillis() < 1) {
            throw new TrustlistException("Timeouts must be at least one millisecond");
        }
    }
}
