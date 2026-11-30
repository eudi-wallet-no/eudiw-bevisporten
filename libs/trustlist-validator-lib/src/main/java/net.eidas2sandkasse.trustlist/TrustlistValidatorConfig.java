package net.eidas2sandkasse.trustlist;

import java.time.Duration;

/**
 * @param connectTimeout TCP connect timeout against trustlist endpoints
 * @param readTimeout total request timeout for trustlist endpoints
 * @param cacheEnabled cache HTTP responses according to their cache headers
 */
public record TrustlistValidatorConfig(Duration connectTimeout,
                                             Duration readTimeout,
                                             boolean cacheEnabled) {

    public TrustlistValidatorConfig {
        if (connectTimeout == null || connectTimeout.isNegative() || connectTimeout.isZero()
                || connectTimeout.toMillis() == 0
                || readTimeout == null || readTimeout.isNegative() || readTimeout.isZero()
                || readTimeout.toMillis() == 0) {
            throw new IllegalArgumentException("Timeouts must be at least one millisecond");
        }
    }

    public static TrustlistValidatorConfig defaults() {
        return new TrustlistValidatorConfig(
                Duration.ofSeconds(3),
                Duration.ofSeconds(5),
                true);
    }

}
