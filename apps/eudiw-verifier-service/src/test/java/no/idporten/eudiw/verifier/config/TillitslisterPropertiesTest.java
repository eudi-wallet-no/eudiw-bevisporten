package no.idporten.eudiw.verifier.config;


import no.idporten.eudiw.verifier.trustlist.TrustlistsProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.util.List;

@SpringBootTest
@ActiveProfiles("junit")
@DisplayName("when loading application properties for trustlist properties")
class TillitslisterPropertiesTest {
    @Autowired
    private TrustlistsProperties properties;

    @Test
    void tillitslisterEidas2SandkassePropertiesAreNotEmpty() {
        assertAll(
                () -> assertNotNull(properties),
                () -> assertNotNull(properties.attestations()),
                () -> assertFalse(properties.pidValidators().isEmpty()),
                () -> assertFalse(properties.trustlistValidators().isEmpty())
        );
    }

    @Test
    void tillitslisterEidas2SandkassePropertiesContainExpectedContent() {
        assertAll(
                () -> assertEquals(URI.create("https://tillitsliste.eidas2sandkasse.dev/no_eidas2sandkasse_dev_tsl.xtsl"),
                        properties.attestations()),
                () -> assertEquals(List.of("eidas2sandkasse-pid", "webuild-pid"), properties.pidValidators()),
                () -> assertEquals(URI.create("https://tillitsliste.eidas2sandkasse.dev/no_eidas2sandkasse_dev_pid.jws"),
                        properties.trustlistValidators().get("eidas2sandkasse-pid").uri()),
                () -> assertEquals(URI.create("https://trustlist.webuild.jwt"),
                        properties.trustlistValidators().get("webuild-pid").uri())
        );
    }
}
