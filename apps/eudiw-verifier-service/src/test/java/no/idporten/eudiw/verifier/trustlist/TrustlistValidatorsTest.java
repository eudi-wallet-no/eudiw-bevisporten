package no.idporten.eudiw.verifier.trustlist;

import net.eidas2sandkasse.trustlist.TrustlistType602;
import net.eidas2sandkasse.trustlist.TrustlistException;
import net.eidas2sandkasse.trustlist.TrustlistValidator602;
import net.eidas2sandkasse.trustlist.TrustlistValidatorConfig;
import no.idporten.eudiw.verifier.testdata.Certificates;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.MockedConstruction;
import org.mockito.Mockito;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.net.URI;
import java.security.cert.X509Certificate;
import java.text.ParseException;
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
        return TrustlistValidatorConfig.of(TrustlistType602.PID_PROVIDERS,
                URI.create("https://example.test/" + name),
                TrustlistValidatorConfig.certificateFromPem(PEM));
    }

    @Test
    @DisplayName("When multiple lists are configured, then each validator is reused and closed")
    void createsAndClosesValidators() {
        try (MockedConstruction<TrustlistValidator602> mocks = Mockito.mockConstruction(TrustlistValidator602.class)) {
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
        try (MockedConstruction<TrustlistValidator602> mocks = Mockito.mockConstruction(TrustlistValidator602.class,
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

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    @DisplayName("When the first PID list cannot be parsed, then the next list and error logging are expected")
    void checksNextListAfterParsingFailure(CapturedOutput output) {
        X509Certificate certificate = Mockito.mock(X509Certificate.class);
        ParseException cause = new ParseException("Malformed trustlist", 0);
        TrustlistException failure = new TrustlistException("Could not validate certificate against trust list", cause);
        try (MockedConstruction<TrustlistValidator602> mocks = Mockito.mockConstruction(TrustlistValidator602.class)) {
            TrustlistValidators validators = new TrustlistValidators(properties());
            try {
                TrustlistValidator602 first = validators.get("first");
                TrustlistValidator602 second = validators.get("second");
                Mockito.when(first.validate(certificate, net.eidas2sandkasse.trustlist.TrustlistService.ISSUANCE))
                        .thenThrow(failure);
                Mockito.when(second.validate(certificate, net.eidas2sandkasse.trustlist.TrustlistService.ISSUANCE))
                        .thenReturn(true);

                assertTrue(validators.isTrustedPid(certificate));
                InOrder order = Mockito.inOrder(first, second);
                order.verify(first).validate(certificate, net.eidas2sandkasse.trustlist.TrustlistService.ISSUANCE);
                order.verify(second).validate(certificate, net.eidas2sandkasse.trustlist.TrustlistService.ISSUANCE);
                assertAll(
                        () -> assertTrue(output.getAll().contains("JSON PID trustlist first; checking remaining lists")),
                        () -> assertTrue(output.getAll().contains("Malformed trustlist")),
                        () -> assertTrue(output.getAll().contains("JSON PID trustlist second")));
            } finally {
                validators.close();
            }
        }
    }
}
