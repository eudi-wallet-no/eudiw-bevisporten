package no.idporten.eudiw.verifier.trustlist;

import net.eidas2sandkasse.trustlist.TrustlistType602;
import net.eidas2sandkasse.trustlist.TrustlistValidator602;
import no.idporten.eudiw.verifier.testdata.Certificates;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.Mockito;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("When configuring trustlists, then certificates and validators are bound per list")
class TrustlistConfigurationTest {

    private static final String PEM = "-----BEGIN CERTIFICATE-----\n"
            + new Certificates().getBevisportenCertificate()
            + "\n-----END CERTIFICATE-----";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfiguration.class)
            .withPropertyValues(
                    "trustlists.trustlist-validators.first.list-type=PID_PROVIDERS",
                    "trustlists.trustlist-validators.first.uri=https://example.test/first.jws",
                    "trustlists.trustlist-validators.first.cache-enabled=true",
                    "trustlists.trustlist-validators.second.list-type=PID_PROVIDERS",
                    "trustlists.trustlist-validators.second.uri=https://example.test/second.jws",
                    "trustlists.trustlist-validators.second.cache-enabled=true",
                    "trustlists.attestations=https://example.test/attestations.xml",
                    "trustlists.pid-validators[0]=first",
                    "trustlists.pid-validators[1]=second");

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(TrustlistsProperties.class)
    @Import({X509CertificateConverter.class, TrustlistValidators.class})
    static class TestConfiguration {
    }

    @Test
    @DisplayName("When PEM certificates are configured, then each list has a bound certificate and distinct validator")
    void bindsPemAndCreatesDistinctValidators() {
        contextRunner.withPropertyValues(
                "trustlists.trustlist-validators.first.list-signing-certificate=" + PEM,
                "trustlists.trustlist-validators.second.list-signing-certificate=" + PEM)
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    TrustlistsProperties properties = context.getBean(TrustlistsProperties.class);
                    TrustlistValidators validators = context.getBean(TrustlistValidators.class);
                    assertAll(
                            () -> assertEquals(TrustlistType602.PID_PROVIDERS, properties.trustlistValidators().get("first").listType()),
                            () -> assertEquals(new X509CertificateConverter().convert(PEM),
                                    properties.trustlistValidators().get("first").listSigningCertificate()),
                            () -> assertNotSame(validators.get("first"), validators.get("second")),
                            () -> assertSame(validators.get("first"), validators.get("first")),
                            () -> assertThrows(IllegalArgumentException.class, () -> validators.get("missing")));
                });
    }

    @Test
    @DisplayName("When a PEM signing certificate is invalid, then startup fails")
    void rejectsInvalidCertificate() {
        contextRunner.withPropertyValues(
                "trustlists.trustlist-validators.first.list-signing-certificate=not-a-certificate",
                "trustlists.trustlist-validators.second.list-signing-certificate=" + PEM)
                .run(context -> assertFailureContains(context.getStartupFailure(), "certificate"));
    }

    @Test
    @DisplayName("When a signing certificate is missing, then startup fails")
    void rejectsMissingCertificate() {
        contextRunner.withPropertyValues(
                "trustlists.trustlist-validators.first.list-signing-certificate=" + PEM)
                .run(context -> assertFailureContains(context.getStartupFailure(), "certificate"));
    }

    @Test
    @DisplayName("When a selected trustlist is unknown, then startup fails")
    void rejectsUnknownList() {
        contextRunner.withPropertyValues(
                "trustlists.trustlist-validators.first.list-signing-certificate=" + PEM,
                "trustlists.trustlist-validators.second.list-signing-certificate=" + PEM,
                "trustlists.pid-validators[1]=missing")
                .run(context -> assertFailureContains(context.getStartupFailure(), "Unknown trustlist"));
    }

    @Test
    @DisplayName("When a PID list has a wallet provider profile, then startup fails")
    void rejectsWrongListType() {
        contextRunner.withPropertyValues(
                "trustlists.trustlist-validators.first.list-signing-certificate=" + PEM,
                "trustlists.trustlist-validators.second.list-signing-certificate=" + PEM,
                "trustlists.trustlist-validators.first.list-type=WALLET_PROVIDERS")
                .run(context -> assertFailureContains(context.getStartupFailure(), "Invalid PID trustlist"));
    }

    @Test
    @DisplayName("When the registry closes, then every validator is closed")
    void closesValidators() {
        contextRunner.withPropertyValues(
                "trustlists.trustlist-validators.first.list-signing-certificate=" + PEM,
                "trustlists.trustlist-validators.second.list-signing-certificate=" + PEM)
                .run(context -> {
                    TrustlistsProperties properties = context.getBean(TrustlistsProperties.class);
                    try (MockedConstruction<TrustlistValidator602> mocks = Mockito.mockConstruction(TrustlistValidator602.class)) {
                        TrustlistValidators validators = new TrustlistValidators(properties);
                        validators.close();
                        assertEquals(2, mocks.constructed().size());
                        mocks.constructed().forEach(validator -> Mockito.verify(validator).close());
                    }
                });
    }

    @Test
    @DisplayName("When creating a later validator fails, then previously created validators are closed")
    void closesValidatorsWhenConstructionFails() {
        contextRunner.withPropertyValues(
                "trustlists.trustlist-validators.first.list-signing-certificate=" + PEM,
                "trustlists.trustlist-validators.second.list-signing-certificate=" + PEM)
                .run(context -> {
                    TrustlistsProperties properties = context.getBean(TrustlistsProperties.class);
                    try (MockedConstruction<TrustlistValidator602> mocks = Mockito.mockConstruction(TrustlistValidator602.class,
                            (mock, construction) -> {
                                if (construction.getCount() == 2) {
                                    throw new IllegalStateException("Cannot create validator");
                                }
                            })) {
                        assertThrows(RuntimeException.class, () -> new TrustlistValidators(properties));
                        assertEquals(1, mocks.constructed().size());
                        Mockito.verify(mocks.constructed().getFirst()).close();
                    }
                });
    }

    private static void assertFailureContains(Throwable failure, String expected) {
        assertNotNull(failure, "Expected configuration binding to fail");
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause.getMessage() != null && cause.getMessage().contains(expected)) {
                return;
            }
        }
        fail("Expected failure mentioning " + expected, failure);
    }
}
