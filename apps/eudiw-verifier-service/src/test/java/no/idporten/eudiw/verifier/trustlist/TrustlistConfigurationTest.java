package no.idporten.eudiw.verifier.trustlist;

import net.eidas2sandkasse.trustlist.TrustlistType;
import net.eidas2sandkasse.trustlist.TrustlistValidator;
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
                    "trustlists.named-trustlists.first.format=ETSI_602_JSON",
                    "trustlists.named-trustlists.first.validator.list-type=PID_PROVIDERS",
                    "trustlists.named-trustlists.first.validator.uri=https://example.test/first.jws",
                    "trustlists.named-trustlists.first.validator.cache-enabled=true",
                    "trustlists.named-trustlists.second.format=ETSI_602_JSON",
                    "trustlists.named-trustlists.second.validator.list-type=PID_PROVIDERS",
                    "trustlists.named-trustlists.second.validator.uri=https://example.test/second.jws",
                    "trustlists.named-trustlists.second.validator.cache-enabled=true",
                    "trustlists.pid[0]=first",
                    "trustlists.pid[1]=second");

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(TrustlistsProperties.class)
    @Import({X509CertificateConverter.class, TrustlistValidators.class})
    static class TestConfiguration {
    }

    @Test
    @DisplayName("When PEM certificates are configured, then each list has a bound certificate and distinct validator")
    void bindsPemAndCreatesDistinctValidators() {
        contextRunner.withPropertyValues(
                "trustlists.named-trustlists.first.validator.list-signing-certificate=" + PEM,
                "trustlists.named-trustlists.second.validator.list-signing-certificate=" + PEM)
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    TrustlistsProperties properties = context.getBean(TrustlistsProperties.class);
                    TrustlistValidators validators = context.getBean(TrustlistValidators.class);
                    assertAll(
                            () -> assertEquals(TrustlistType.PID_PROVIDERS, properties.namedTrustlists().get("first").validator().listType()),
                            () -> assertEquals(new X509CertificateConverter().convert(PEM),
                                    properties.namedTrustlists().get("first").validator().listSigningCertificate()),
                            () -> assertNotSame(validators.get("first"), validators.get("second")),
                            () -> assertSame(validators.get("first"), validators.get("first")),
                            () -> assertThrows(IllegalStateException.class, () -> validators.get("missing")));
                });
    }

    @Test
    @DisplayName("When a PEM signing certificate is invalid, then startup fails")
    void rejectsInvalidCertificate() {
        contextRunner.withPropertyValues(
                "trustlists.named-trustlists.first.validator.list-signing-certificate=not-a-certificate",
                "trustlists.named-trustlists.second.validator.list-signing-certificate=" + PEM)
                .run(context -> assertNotNull(context.getStartupFailure()));
    }

    @Test
    @DisplayName("When a signing certificate is missing, then startup fails")
    void rejectsMissingCertificate() {
        contextRunner.withPropertyValues(
                "trustlists.named-trustlists.first.validator.list-signing-certificate=" + PEM)
                .run(context -> assertNotNull(context.getStartupFailure()));
    }

    @Test
    @DisplayName("When a selected trustlist is unknown, then startup fails")
    void rejectsUnknownList() {
        contextRunner.withPropertyValues(
                "trustlists.named-trustlists.first.validator.list-signing-certificate=" + PEM,
                "trustlists.named-trustlists.second.validator.list-signing-certificate=" + PEM,
                "trustlists.pid[1]=missing")
                .run(context -> assertNotNull(context.getStartupFailure()));
    }

    @Test
    @DisplayName("When a PID list has a wallet provider profile, then startup fails")
    void rejectsWrongListType() {
        contextRunner.withPropertyValues(
                "trustlists.named-trustlists.first.validator.list-signing-certificate=" + PEM,
                "trustlists.named-trustlists.second.validator.list-signing-certificate=" + PEM,
                "trustlists.named-trustlists.first.validator.list-type=WALLET_PROVIDERS")
                .run(context -> assertNotNull(context.getStartupFailure()));
    }

    @Test
    @DisplayName("When the registry closes, then every validator is closed")
    void closesValidators() {
        contextRunner.withPropertyValues(
                "trustlists.named-trustlists.first.validator.list-signing-certificate=" + PEM,
                "trustlists.named-trustlists.second.validator.list-signing-certificate=" + PEM)
                .run(context -> {
                    TrustlistsProperties properties = context.getBean(TrustlistsProperties.class);
                    try (MockedConstruction<TrustlistValidator> mocks = Mockito.mockConstruction(TrustlistValidator.class)) {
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
                "trustlists.named-trustlists.first.validator.list-signing-certificate=" + PEM,
                "trustlists.named-trustlists.second.validator.list-signing-certificate=" + PEM)
                .run(context -> {
                    TrustlistsProperties properties = context.getBean(TrustlistsProperties.class);
                    try (MockedConstruction<TrustlistValidator> mocks = Mockito.mockConstruction(TrustlistValidator.class,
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
}
