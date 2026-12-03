package no.idporten.eudiw.verifier.trustlist;

import net.eidas2sandkasse.trustlist.TrustlistType;
import net.eidas2sandkasse.trustlist.TrustlistValidator;
import net.eidas2sandkasse.trustlist.TrustlistValidatorConfig;
import no.idporten.eudiw.verifier.testdata.Certificates;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.Mockito;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("When configuring trustlist validators, then each list has its own managed validator")
class TrustlistValidatorsTest {

    private static final String PEM = "-----BEGIN CERTIFICATE-----\n"
            + new Certificates().getBevisportenCertificate()
            + "\n-----END CERTIFICATE-----";

    private TrustlistsProperties properties() {
        Map<String, TrustlistValidatorConfig> configs = new LinkedHashMap<>();
        configs.put("first", config("first"));
        configs.put("second", config("second"));
        return new TrustlistsProperties(null, null, configs, List.of("first", "second"),
                null,
                URI.create("https://example.test/attestations.xml"));
    }

    private TrustlistValidatorConfig config(String name) {
        return TrustlistValidatorConfig.of(TrustlistType.PID_PROVIDERS,
                URI.create("https://example.test/" + name),
                TrustlistValidatorConfig.certificateFromPem(PEM));
    }

    @Test
    @DisplayName("When multiple lists are configured, then each validator is reused and closed")
    void createsAndClosesValidators() {
        try (MockedConstruction<TrustlistValidator> mocks = Mockito.mockConstruction(TrustlistValidator.class)) {
            TrustlistValidators validators = new TrustlistValidators(properties());
            assertNotSame(validators.get("first"), validators.get("second"));
            assertSame(validators.get("first"), validators.get("first"));
            assertThrows(IllegalArgumentException.class, () -> validators.get("missing"));
            validators.close();
            assertEquals(2, mocks.constructed().size());
            mocks.constructed().forEach(validator -> Mockito.verify(validator).close());
        }
    }

    @Test
    @DisplayName("When creating a validator fails, then previously created validators are closed")
    void closesValidatorsAfterConstructionFailure() {
        try (MockedConstruction<TrustlistValidator> mocks = Mockito.mockConstruction(TrustlistValidator.class,
                (mock, construction) -> {
                    if (construction.getCount() == 2) {
                        throw new IllegalStateException("Cannot create validator");
                    }
                })) {
            assertThrows(RuntimeException.class, () -> new TrustlistValidators(properties()));
            assertEquals(1, mocks.constructed().size());
            Mockito.verify(mocks.constructed().getFirst()).close();
        }
    }

    @Test
    @DisplayName("When validator configuration is missing, then startup fails")
    void rejectsMissingConfiguration() {
        TrustlistsProperties properties = new TrustlistsProperties(null, null, null, List.of(), null,
                URI.create("https://example.test/attestations.xml"));
        assertThrows(IllegalStateException.class, () -> new TrustlistValidators(properties));
    }
}
