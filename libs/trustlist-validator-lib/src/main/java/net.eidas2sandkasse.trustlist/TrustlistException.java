package net.eidas2sandkasse.trustlist;

/**
 * Invalid configuration, or the trust status could not be determined: the list could not be fetched, invalid signature etc.
 */
public class TrustlistException extends RuntimeException {

    public TrustlistException(String message, Throwable cause) {
        super(message, cause);
    }

    public TrustlistException(String message) {
        super(message);
    }

    static <T> T requireNonNull(T value, String message) {
        if (value == null) {
            throw new TrustlistException(message);
        }
        return value;
    }
}
