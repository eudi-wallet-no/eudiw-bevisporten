package no.idporten.eudiw.oauth2.server;

import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import net.eidas2sandkasse.tsl.TokenStatus;
import net.eidas2sandkasse.tsl.TokenStatusListException;
import net.eidas2sandkasse.trustlist.TrustlistException;
import net.eidas2sandkasse.trustlist.TrustlistService;
import net.eidas2sandkasse.trustlist.TrustlistValidator602;
import no.idporten.eudiw.oauth2.server.protocol.*;
import no.idporten.eudiw.oauth2.server.client.ClientMetadata;
import no.idporten.eudiw.oauth2.server.config.OAuth2ServerConfiguration;
import no.idporten.eudiw.oauth2.server.util.JwtClaimsUtils;
import no.idporten.eudiw.oauth2.server.util.MultiValuedMapUtils;
import no.idporten.eudiw.oauth2.server.util.StringUtils;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.CollectionUtils;

import java.net.URI;
import java.security.cert.X509Certificate;
import java.text.ParseException;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static no.idporten.eudiw.oauth2.server.util.StringUtils.hasText;

public class OpenID4VCIAuthorizationServer extends OAuth2AuthorizationServerBase {

    private static final Logger log = LoggerFactory.getLogger(OpenID4VCIAuthorizationServer.class);

    public final static String X_API_KEY_HEADER = "X-API-KEY";

    public OpenID4VCIAuthorizationServer(OAuth2ServerConfiguration serverConfiguration) {
        super(serverConfiguration);
    }

    @Override
    protected void validateScope(PushedAuthorizationRequest authorizationRequest, ClientMetadata clientMetadata) {
        super.validateScope(authorizationRequest, clientMetadata);
        if (!getConfiguration().getScopesSupported().containsAll(authorizationRequest.getScope())) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_REQUEST, "Client requested scopes not supported by authorization server.", 400);
        }
    }

    @Override
    public TokenResponse process(TokenRequest tokenRequest) {
        if ("authorization_code".equals(tokenRequest.getGrantType())) {
            return super.process(tokenRequest);
        }
        return processPreAuthorizedTokenRequest(tokenRequest);
    }

    @Override
    public ClientMetadata authenticateClient(AuthenticatedRequest authenticatedRequest) {
        if (authenticatedRequest.isNone() && authenticatedRequest instanceof PushedAuthorizationRequest) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_CLIENT, "Client authentication method none is not supported for authorization code flow.", 401);
        }
        return super.authenticateClient(authenticatedRequest);
    }

    /**
     * Override and perform additional validation for Wallet Instance Attestations.
     */
    @Override
    protected void validateClientAttestation(SignedJWT clientAttestation) {
        super.validateClientAttestation(clientAttestation);
        validateWalletInstanceAttestation(clientAttestation);
        validateWalletInstanceAttestationStatus(clientAttestation);
    }

    /**
     * Checks the Wallet Instance Attestation signer against the issuance services in the wallet provider list.
     */
    void validateWalletInstanceAttestation(SignedJWT clientAttestation) {
        X509Certificate attestationSigner = extractX509CertificateFromJWTHeader(clientAttestation);
        validateCertificate(attestationSigner, TrustlistService.ISSUANCE, "Wallet instance attestation signer is not trusted.");
    }

    /**
     * Skipped when no wallet trust list is configured.
     */
    void validateCertificate(X509Certificate certificate, TrustlistService service, String errorDescription) {
        TrustlistValidator602 walletProviderLoteValidator = getConfiguration().getWalletProviderLoteValidator();
        if (walletProviderLoteValidator == null) {
            return;
        }
        boolean trusted;
        try {
            trusted = walletProviderLoteValidator.validate(certificate, service);
        } catch (TrustlistException e) {
            throw new OAuth2Exception(OAuth2Exception.TEMPORARILY_UNAVAILABLE, "Failed to check wallet trust list.", 503, e);
        }
        log.info("Checked certificate against wallet provider list service {}: trusted={}, subject={}, issuer={}, serial={}",
                service, trusted, certificate.getSubjectX500Principal().getName(), certificate.getIssuerX500Principal().getName(), certificate.getSerialNumber().toString(16));
        if (!trusted) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_CLIENT_ATTESTATION, "Invalid client authentication. " + errorDescription, 401);
        }
    }

    /**
     * Checks the Wallet Instance revocation status in client_status.status.status_list (TS3).
     */
    void validateWalletInstanceAttestationStatus(SignedJWT clientAttestation) {
        try {
            JWTClaimsSet claims = clientAttestation.getJWTClaimsSet();
            if (!getConfiguration().isRequireWalletInstanceAttestation() && claims.getClaim("client_status") == null) {
                return;
            }
            URI uri = JwtClaimsUtils.getURIClaim(claims, "client_status", "status", "status_list", "uri")
                    .orElseThrow(() -> new OAuth2Exception(OAuth2Exception.INVALID_CLIENT_ATTESTATION, "Invalid client authentication. JWT missing client_status.status.status_list.uri claim.", 401));
            long idx = JwtClaimsUtils.getLongClaim(claims, "client_status", "status", "status_list", "idx")
                    .orElseThrow(() -> new OAuth2Exception(OAuth2Exception.INVALID_CLIENT_ATTESTATION, "Invalid client authentication. JWT missing client_status.status.status_list.idx claim.", 401));
            TokenStatus tokenStatus = getConfiguration().getTokenStatusListValidator().resolve(uri, idx);
            validateCertificate(tokenStatus.signerCertificate(), TrustlistService.REVOCATION, "Wallet Instance Attestation token status list signer is not trusted.");
            if (! tokenStatus.isValid()) {
                throw new OAuth2Exception(OAuth2Exception.INVALID_CLIENT_ATTESTATION, "Invalid client authentication. Wallet instance is revoked.", 401);
            }
        } catch (ParseException e) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_CLIENT_ATTESTATION, "Invalid client authentication. JWT invalid client_status claim.", 401, e);
        } catch (IllegalArgumentException e) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_CLIENT_ATTESTATION, "Invalid client authentication. Invalid client_status claim.", 401, e);
        } catch (TokenStatusListException e) {
            throw new OAuth2Exception(OAuth2Exception.TEMPORARILY_UNAVAILABLE, "Failed to check status of wallet instance.", 503, e);
        }
    }

    /**
     * Process Pre-authorized token request.  Validate request, lookup authorization, check tx_code and create token response.
     */
    protected TokenResponse processPreAuthorizedTokenRequest(TokenRequest tokenRequest) {
        final ClientMetadata clientMetadata;
        if (tokenRequest.isAuthenticatedRequest()) {
            clientMetadata = authenticateClient(tokenRequest);
        } else {
            if (getConfiguration().isPreAuthorizedGrantAnonymousAccessSupported()) {
                clientMetadata = handleUnauthenticatedClient(tokenRequest);
            } else {
                throw new OAuth2Exception(OAuth2Exception.INVALID_CLIENT, "Pre-authorized anonymous access not supported", 401);
            }
       }
        validate(tokenRequest, clientMetadata);
        getConfiguration().getAuditLogger().auditTokenRequest(tokenRequest);
        Authorization preAuthorization = getConfiguration().getCache().getAuthorization(tokenRequest.getPreAuthorizedCode());
        if (preAuthorization == null) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_GRANT, "Invalid grant. The grant does not exist.", 400);
        }
        if (!preAuthorization.isValidNow()) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_GRANT, "Invalid grant. The grant has expired.", 400);
        }
        getConfiguration().getCache().removeAuthorization(tokenRequest.getPreAuthorizedCode());
        if (hasText(preAuthorization.getCodeChallenge()) && !validateCodeVerifier(tokenRequest.getTxCode(), preAuthorization.getCodeChallenge())) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_GRANT, "Invalid grant. Invalid transaction code.", 400);
        }
        if (tokenRequest.getDPoPHeader() != null) {
            String dpopJtk = validateDPoPProofAndGetDPoPJtk(tokenRequest.getDPoPHeader(), clientMetadata.getClientId(), getConfiguration().getTokenEndpoint());
            if (!hasText(dpopJtk)) { // dummy greia, ta vekk
                throw new OAuth2Exception(OAuth2Exception.INVALID_DPOP_PROOF, "Invalid DPop. The DPop header is invalid.", 400);
            }
            // TODO valider vidare
            preAuthorization.setDpopJkt(dpopJtk);
        }
        if (tokenRequest.hasResourceIndicator()) {
            preAuthorization.setAud(tokenRequest.getResource());
        }
        preAuthorization.setWia(wia(tokenRequest));
        try {
            TokenResponse tokenResponse = createTokenResponse(preAuthorization);
            getConfiguration().getAuditLogger().auditTokenResponse(tokenResponse);
            return tokenResponse;
        } catch (Exception e) {
            throw new OAuth2Exception("internal_error", "The server failed to process the request", 500, e);
        }
    }

    /**
     * Handles OpenID4VCI unauthenticated token requests by creating a dummy client.
     *
     * @param tokenRequest pre-authorized token request
     * @return client metadata for unauthenticated client
     */
    private ClientMetadata handleUnauthenticatedClient(TokenRequest tokenRequest) {
        tokenRequest.clearAuthentication();
        ClientMetadata clientMetadata = ClientMetadata.builder().clientId("unauthenticated-pre-authorized").build();
        ClientAuthentication clientAuthentication = ClientAuthentication.builder().clientId(clientMetadata.getClientId()).tokenEndpointAuthMethod("none").build();
        tokenRequest.setClientAuthentication(clientAuthentication);
        getConfiguration().getAuditLogger().auditClientAuthentication(clientAuthentication);
        return clientMetadata;
    }

    private void validateApiKey(Map<String, List<String>> headers) {
        if (!headers.containsKey(X_API_KEY_HEADER)) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_REQUEST, "Missing API key header.", 401);
        }
        if (CollectionUtils.isEmpty(headers.get(X_API_KEY_HEADER))) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_REQUEST, "Empty API key header.", 401);
        }
        if (!Objects.equals(getConfiguration().getApiKey(), headers.get(X_API_KEY_HEADER).getFirst())) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_REQUEST, "Invalid API key.", 401);
        }
    }

    /**
     * Process pre-authorization request.  Create an authorization, store in cache and generate a response
     * with pre.authorization_code.
     */
    public PreAuthorizationResponse process(PreAuthorizationRequest preAuthorizationRequest, Map<String, List<String>> headers) {
        Map<String, List<String>> headersMap = MultiValuedMapUtils.caseInsensitiveMap(headers);
        validateApiKey(headersMap);
        validate(preAuthorizationRequest);
        Authorization preAuthorization = Authorization.builder()
                .sub(preAuthorizationRequest.getSub())
                .aud(preAuthorizationRequest.getAud())
                .scope(String.join(" ", preAuthorizationRequest.getScope()))
                .codeChallenge(preAuthorizationRequest.getTxCodeChallenge())
                .attribute("tx_id", preAuthorizationRequest.getTxId())
                .build();
        preAuthorization.setLifetimeSeconds(preAuthorizationRequest.getAuthorizationLifetimeSeconds() > 0 ? preAuthorizationRequest.getAuthorizationLifetimeSeconds() : getConfiguration().getAuthorizationLifetimeSeconds());
        String preAuthorizationCode = generateId();
        getConfiguration().getCache().putAuthorization(preAuthorizationCode, preAuthorization);
        getConfiguration().getAuditLogger().auditAuthorization(preAuthorization);
        PreAuthorizationResponse preAuthorizationResponse = PreAuthorizationResponse.builder()
                .preAuthorizedCode(preAuthorizationCode)
                .expiresInSeconds(preAuthorization.expiresInSeconds())
                .build();
        return preAuthorizationResponse;
    }

    public void validate(PreAuthorizationRequest preAuthorizationRequest) {
        if (!StringUtils.hasText(preAuthorizationRequest.getSub())) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_REQUEST, "Invalid pre-authorization. Invalid subject.", 400);
        }
        if (!StringUtils.hasText(preAuthorizationRequest.getAud())) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_REQUEST, "Invalid pre-authorization. Invalid audience.", 400);
        }
        if (preAuthorizationRequest.getScope().isEmpty()) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_REQUEST, "Invalid pre-authorization. Invalid scope.", 400);
        }
        if (!StringUtils.hasText(preAuthorizationRequest.getTxId())) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_REQUEST, "Invalid pre-authorization. Invalid tx_id.", 400);
        }
        if (preAuthorizationRequest.getAuthorizationLifetimeSeconds() < 1) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_REQUEST, "Invalid pre-authorization. Invalid authorization token lifetime.", 400);
        }
    }

    @Override
    protected void validateAuthorizationDetails(PushedAuthorizationRequest authorizationRequest,  ClientMetadata clientMetadata) {
        super.validateAuthorizationDetails(authorizationRequest, clientMetadata);

        long openidCredentialCount = authorizationRequest.getAuthorizationDetails().stream()
                .filter(d -> AuthorizationDetail.TYPE_OPENID_CREDENTIAL.equals(d.getType()))
                .count();

        if (openidCredentialCount > 1) {
            throw new OAuth2Exception(OAuth2Exception.INVALID_AUTHORIZATION_DETAILS, "Invalid parameter authorization_details. At most one entry of type openid_credential is supported.", 400);
        }
    }

    @Override
    protected String calcAudience(PushedAuthorizationRequest request) {
        if (request.hasResourceIndicator()) {
            return request.getResource();
        }

        if (request.getAuthorizationDetails() != null) {
            List<String> locations = getLocationsFromAuthDetails(request);

            if (locations.size() == 1) {
                return locations.getFirst();
            }
        }

        return super.calcAudience(request);
    }

    private static @NonNull List<String> getLocationsFromAuthDetails(PushedAuthorizationRequest request) {
        return request.getAuthorizationDetails().stream()
                .filter(d -> AuthorizationDetail.TYPE_OPENID_CREDENTIAL.equals(d.getType()))
                .map(AuthorizationDetail::getLocations)
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .filter(StringUtils::hasText)
                .distinct()
                .toList();
    }

}
