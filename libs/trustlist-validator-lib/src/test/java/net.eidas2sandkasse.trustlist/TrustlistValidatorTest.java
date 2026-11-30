package net.eidas2sandkasse.trustlist;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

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
            assertThrows(TrustlistException.class, () -> validator.validate(URI.create("http://example.test"), List.of()));
            assertThrows(TrustlistException.class, () -> validator.validate(URI.create("https://example.test"), List.of()));
        }
    }

    @Test
    @DisplayName("When a later trust list matches, then validation stops at the match")
    void validatesSeveralTrustlists() throws Exception {
        var first = URI.create("https://first.example.test");
        var second = URI.create("https://second.example.test");
        var third = URI.create("https://third.example.test");

        try (var validator = new StubValidator(uri -> uri.equals(second))) {
            assertTrue(validator.validateSeveralTrustlists(
                    List.of(first, second, third), testCertificate()));
            assertEquals(List.of(first, second), validator.checkedUris);
        }
    }

    @Test
    @DisplayName("When no trust list matches, then false is expected")
    void rejectsWhenNoTrustlistMatches() throws Exception {
        var first = URI.create("https://first.example.test");
        var second = URI.create("https://second.example.test");

        try (var validator = new StubValidator(uri -> false)) {
            assertFalse(validator.validateSeveralTrustlists(
                    List.of(first, second), testCertificate()));
            assertEquals(List.of(first, second), validator.checkedUris);
        }
    }

    @Test
    @DisplayName("When a trust list fails, then the exception is propagated")
    void propagatesTrustlistFailure() throws Exception {
        var first = URI.create("https://first.example.test");
        var second = URI.create("https://second.example.test");
        var third = URI.create("https://third.example.test");
        var failure = new TrustlistException("Could not load list");

        try (var validator = new StubValidator(uri -> {
            if (uri.equals(second)) {
                throw failure;
            }
            return false;
        })) {
            var certificate = testCertificate();
            var thrown = assertThrows(TrustlistException.class, () ->
                    validator.validateSeveralTrustlists(List.of(first, second, third), certificate));

            assertSame(failure, thrown);
            assertEquals(List.of(first, second), validator.checkedUris);
        }
    }

    private static X509Certificate testCertificate() throws Exception {
        try (var input = Objects.requireNonNull(
                TrustlistValidatorTest.class.getResourceAsStream("/eidas2sandkasse-pid-cert.pem"))) {
            return (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(input);
        }
    }

    private static class StubValidator extends TrustlistValidator {
        private final List<URI> checkedUris = new ArrayList<>();
        private final Function<URI, Boolean> result;

        StubValidator(Function<URI, Boolean> result) throws Exception {
            super(KeyPairGenerator.getInstance("RSA").generateKeyPair().getPublic());
            this.result = result;
        }

        @Override
        protected boolean validate(URI uri, List<X509Certificate> chain) {
            checkedUris.add(uri);
            return result.apply(uri);
        }
    }


}
