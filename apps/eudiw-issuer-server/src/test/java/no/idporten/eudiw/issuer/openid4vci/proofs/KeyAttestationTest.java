package no.idporten.eudiw.issuer.openid4vci.proofs;

import com.nimbusds.jwt.JWTClaimsSet;
import no.idporten.eudiw.issuer.jwt.InvalidClaimException;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;

import static no.idporten.eudiw.issuer.TestData.keyAttestationJwt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class KeyAttestationTest {

    @Test
    void shouldReadCertification() {
        KeyAttestation keyAttestation = new KeyAttestation(keyAttestationJwt(new JWTClaimsSet.Builder()
                .claim("certification", "https://certification.junit.eidas2sandkasse.dev/wscd/1337")
                .build()));

        assertEquals(URI.create("https://certification.junit.eidas2sandkasse.dev/wscd/1337"), keyAttestation.certification());
    }

    @Test
    void shouldReturnNullCertificationWhenMissing() {
        KeyAttestation keyAttestation = new KeyAttestation(keyAttestationJwt(new JWTClaimsSet.Builder().build()));

        assertNull(keyAttestation.certification());
    }

    @Test
    void shouldReadKeyStorageAndUserAuthentication() {
        KeyAttestation keyAttestation = new KeyAttestation(keyAttestationJwt(new JWTClaimsSet.Builder()
                .claim("key_storage", List.of("iso_18045_high"))
                .claim("user_authentication", List.of("iso_18045_moderate", "iso_18045_basic"))
                .build()));

        assertEquals(List.of("iso_18045_high"), keyAttestation.keyStorage());
        assertEquals(List.of("iso_18045_moderate", "iso_18045_basic"), keyAttestation.userAuthentication());
    }

    @Test
    void shouldReturnEmptyKeyStorageAndUserAuthenticationWhenMissing() {
        KeyAttestation keyAttestation = new KeyAttestation(keyAttestationJwt(new JWTClaimsSet.Builder().build()));

        assertEquals(List.of(), keyAttestation.keyStorage());
        assertEquals(List.of(), keyAttestation.userAuthentication());
    }

    @Test
    void shouldRejectInvalidKeyStorageClaimFormat() {
        var jwt = keyAttestationJwt(new JWTClaimsSet.Builder().claim("key_storage", "iso_18045_high").build());

        assertThrows(InvalidClaimException.class, () -> new KeyAttestation(jwt));
    }

    @Test
    void shouldRejectInvalidCertification() {
        var jwt = keyAttestationJwt(new JWTClaimsSet.Builder().claim("certification", 42).build());

        assertThrows(InvalidClaimException.class, () -> new KeyAttestation(jwt));
    }

}
