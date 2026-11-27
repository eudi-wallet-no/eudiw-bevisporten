package net.eidas2sandkasse.trustlist;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;

@DisplayName("When validating trust lists, then invalid inputs are rejected")
class TrustlistValidatorTest {
    @Test
    @DisplayName("When the signing key is missing, then rejection is expected")
    void rejectsMissingSigningKey() {
        assertThrows(NullPointerException.class, () -> new TrustlistValidator(null));
    }

    @Test
    @DisplayName("When the URI or chain is invalid, then rejection is expected")
    void rejectsInvalidInputs() throws Exception {
        var key = KeyPairGenerator.getInstance("RSA").generateKeyPair().getPublic();
        try (var validator = new TrustlistValidator(key)) {
            assertThrows(IllegalArgumentException.class, () -> validator.validate(URI.create("http://example.test"), List.of()));
            assertThrows(IllegalArgumentException.class, () -> validator.validate(URI.create("https://example.test"), List.of()));
        }
    }

    @Test
    @DisplayName("When clock skew is configured, then rejection is expected")
    void rejectsUnsupportedClockSkew() {
        assertThrows(IllegalArgumentException.class, () ->
                new TrustlistValidatorConfig(Duration.ofSeconds(1), Duration.ofSeconds(1), false, Duration.ofSeconds(1)));
    }
}
