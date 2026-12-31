package no.idporten.eudiw.oauth2.server;

import com.nimbusds.jwt.SignedJWT;
import net.eidas2sandkasse.trustlist.TrustlistException;
import net.eidas2sandkasse.trustlist.TrustlistService;
import net.eidas2sandkasse.trustlist.TrustlistValidator;
import net.eidas2sandkasse.tsl.TokenStatusListValidator;
import no.idporten.eudiw.oauth2.server.config.OAuth2ServerConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.security.cert.X509Certificate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("When validating a wallet instance attestation against the wallet trust list")
class WalletTrustlistValidationTest {

    @Mock
    private TrustlistValidator602 walletProviderLoteValidator;

    @Mock
    private TokenStatusListValidator tokenStatusListValidator;

    private OpenID4VCIAuthorizationServer authorizationServer;

    @BeforeEach
    void setUp() throws Exception {
        OAuth2ServerConfiguration serverConfiguration = TestUtils.defaultOAuth2ServerTestConfigurationBuilder()
                .tokenStatusListValidator(tokenStatusListValidator)
                .walletProviderLoteValidator(walletProviderLoteValidator)
                .build();
        authorizationServer = new OpenID4VCIAuthorizationServer(serverConfiguration);
    }

    private SignedJWT wia() throws Exception {
        return TestUtils.createClientAttestation("wallet", "jw", "https://jw.junit.eidas2sandkasse.dev", TestUtils.createECPrivateKey(), TestUtils.defaultClientStatus());
    }

    private X509Certificate wiaSigner(SignedJWT wia) {
        return authorizationServer.extractX509CertificateFromJWTHeader(wia);
    }

    @Test
    @DisplayName("then the attestation signer is checked against issuance and the status list signer against revocation")
    void testTrustedAttestationAndStatusListSigner() throws Exception {
        SignedJWT wia = wia();
        X509Certificate statusListSigner = TestUtils.selfSignedCertificate("status-list-signer");
        when(tokenStatusListValidator.resolve(any(), anyLong())).thenReturn(TestUtils.tokenStatus(0, statusListSigner));
        when(walletProviderLoteValidator.validate(any(), eq(TrustlistService.ISSUANCE))).thenReturn(true);
        when(walletProviderLoteValidator.validate(any(), eq(TrustlistService.REVOCATION))).thenReturn(true);
        authorizationServer.validateClientAttestation(wia);
        verify(walletProviderLoteValidator).validate(wiaSigner(wia), TrustlistService.ISSUANCE);
        verify(walletProviderLoteValidator).validate(statusListSigner, TrustlistService.REVOCATION);
    }

    @Test
    @DisplayName("then an untrusted attestation signer raises an OAuth2 error with code invalid_client_attestation")
    void testUntrustedAttestationSigner() throws Exception {
        SignedJWT wia = wia();
        when(walletProviderLoteValidator.validate(any(), eq(TrustlistService.ISSUANCE))).thenReturn(false);
        OAuth2Exception e = assertThrows(OAuth2Exception.class, () -> authorizationServer.validateClientAttestation(wia));
        assertAll(
                () -> assertEquals(OAuth2Exception.INVALID_CLIENT_ATTESTATION, e.error()),
                () -> assertEquals(401, e.getHttpStatusCode()),
                () -> assertTrue(e.errorDescription().contains("Wallet instance attestation signer is not trusted"))
        );
        verifyNoInteractions(tokenStatusListValidator);
    }

    @Test
    @DisplayName("then an untrusted status list signer raises an OAuth2 error with code invalid_client_attestation")
    void testUntrustedStatusListSigner() throws Exception {
        SignedJWT wia = wia();
        X509Certificate statusListSigner = TestUtils.selfSignedCertificate("status-list-signer");
        when(tokenStatusListValidator.resolve(any(), anyLong())).thenReturn(TestUtils.tokenStatus(0, statusListSigner));
        when(walletProviderLoteValidator.validate(wiaSigner(wia), TrustlistService.ISSUANCE)).thenReturn(true);
        when(walletProviderLoteValidator.validate(statusListSigner, TrustlistService.REVOCATION)).thenReturn(false);
        OAuth2Exception e = assertThrows(OAuth2Exception.class, () -> authorizationServer.validateClientAttestation(wia));
        assertAll(
                () -> assertEquals(OAuth2Exception.INVALID_CLIENT_ATTESTATION, e.error()),
                () -> assertTrue(e.errorDescription().contains("token status list signer is not trusted"))
        );
    }

    @Test
    @DisplayName("then an unavailable trust list raises an OAuth2 error with code temporarily_unavailable")
    void testTrustlistUnavailable() throws Exception {
        SignedJWT wia = wia();
        when(walletProviderLoteValidator.validate(any(), eq(TrustlistService.ISSUANCE))).thenThrow(new TrustlistException("Could not validate certificate against trust list"));
        OAuth2Exception e = assertThrows(OAuth2Exception.class, () -> authorizationServer.validateClientAttestation(wia));
        assertAll(
                () -> assertEquals(OAuth2Exception.TEMPORARILY_UNAVAILABLE, e.error()),
                () -> assertEquals(503, e.getHttpStatusCode())
        );
    }

    @Test
    @DisplayName("then the trust list check is skipped when no trust list is configured")
    void testNoTrustlistConfigured() throws Exception {
        OAuth2ServerConfiguration serverConfiguration = TestUtils.defaultOAuth2ServerTestConfigurationBuilder()
                .tokenStatusListValidator(tokenStatusListValidator)
                .build();
        when(tokenStatusListValidator.resolve(any(), anyLong())).thenReturn(TestUtils.tokenStatus(0, TestUtils.statusListSignerCertificate()));
        new OpenID4VCIAuthorizationServer(serverConfiguration).validateClientAttestation(wia());
        verifyNoInteractions(walletProviderLoteValidator);
    }

}
