package no.idporten.eudiw.oauth2.server.config;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.*;
import lombok.Builder;
import lombok.Getter;
import lombok.Singular;
import net.eidas2sandkasse.tsl.TokenStatusListValidator;
import net.eidas2sandkasse.trustlist.TrustlistValidator602;
import no.idporten.eudiw.oauth2.server.audit.NullAuditLogger;
import no.idporten.eudiw.oauth2.server.audit.OpenIDConnectAuditLogger;
import no.idporten.eudiw.oauth2.server.cache.OpenIDConnectCache;
import no.idporten.eudiw.oauth2.server.client.ClientMetadata;
import no.idporten.eudiw.oauth2.server.util.URIUtils;

import java.net.URI;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.cert.Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.util.*;

/**
 * Configuration settings for an embedded authorization server.  Some sanity is checked on server startup.  The
 * application using the embedded server must know the OAuth2/OpenID Connect endpoints it exposes and configure the server
 * with correct values.
 */
@Getter
@Builder
public final class OAuth2ServerConfiguration {

    /**
     * API key for internal APIs
     */
    private String apiKey;

    /**
     * OAuth2 issuer uri.  The base uri for this server.  The discovery endpoint must be served relative to this uri.
     */
    private URI issuer;

    /**
     * The set of response types supported by this OAuth2 server.
     * Default is "code" OAuth2.
     */
    @Builder.Default
    private List<String> grantTypesSupported = List.of("authorization_code");

    /**
     * Uri to endpoint for pushed authorization requests to this server.
     */
    private URI pushedAuthorizationRequestEndpoint;

    /**
     * Uri to endpoint for authorization requests to this server.
     */
    private URI authorizationEndpoint;

    /**
     * Uri to endpoint for token requests to this server.
     */
    private URI tokenEndpoint;

    /**
     * Client authentication methods announced in metadata and accepted by the server.
     */
    @Builder.Default
    private List<String> tokenEndpointAuthMethodsSupported = List.of("attest_jwt_client_auth");

    /**
     * List of supported algorithms clients can use for signing authenticated requests.
     */
    @Builder.Default
    private List<JWSAlgorithm> tokenEndpointAuthSigningAlgValuesSupported= List.of(JWSAlgorithm.HS256);

    /**
     * Uri to endpoint for json web keys used by this server.
     */
    private URI jwksUri;

    /**
     * Uri to endpoint for userinfo requests to this server.  It is optional to implement this endpoint.
     */
    private URI userinfoEndpoint;

    /**
     * Uri to endpoint for challenge requests to this server.
     */
    private URI challengeEndpoint;

    /**
     * Internal id used in generated keys for OAuth2 par request_uri.
     */
    @Builder.Default
    private String internalId = "idporten";

    /**
     * The set of scopes supported by this OAuth2 server.
     */
    @Singular("scopeSupported")
    private Set<String> scopesSupported;

    /**
     * The set of claims supported by this OAuth2 server.
     */
    @Singular("claimSupported")
    private Set<String> claimsSupported;

    /**
     * Advertise support for rich authorization requests in server discovery metadata.
     */
    @Singular("authorizationDetailsTypeSupported")
    private Set<String> authorizationDetailsTypesSupported;

    /**
     * The set of acr values supported by this OpenID Connect server. ACR values this server may include in id_token.
     */
    @Singular("acrValue")
    private List<String> acrValues;

    /**
     * The ui locales supported by this OpenID connect server.
     */
    @Singular("uiLocale")
    private List<String> uiLocales;

    /**
     * Response modes supported by this OAuth2 server.
     */
    @Singular("responseMode")
    private Set<String> responseModes;

    /**
     * PKCE code challenge methods supported by server
     */
    @Singular("codeChallengeMethodSupported")
    private Set<String> codeChallengeMethodsSupported;


    /**
     * Lifetime in seconds for pushed authorization requests to this server.  This is the processing time for the client
     * to redirect to the authorization endpoint.
     */
    @Builder.Default
    private int authorizationRequestLifetimeSeconds = 60;

    /**
     * Lifetime in seconds for the authorizations added to this server.  This is the lifetime of the authorization code
     * and the processing time for the client to retrieve tokens.
     */
    @Builder.Default
    private int authorizationLifetimeSeconds = 60;

    /**
     * Lifetime in seconds for id_token issued by this server.  This is the processing time for the client to check
     * the id_token's validity.
     */
    @Builder.Default
    private int idTokenLifetimeSeconds = 120;

    /**
     * Lifetime in seconds for access_token issued by this server.  This is the usage time for clients to use the
     * access_token towards the OAuth2-protected endpoints exposed by this server.
     */
    @Builder.Default
    private int accessTokenLifetimeSeconds = 120;

    /**
     * Default audience for access_token issued by this server.  Clients can override by using the resource parameter.
     */
    private URI accessTokenDefaultAudience;

    /**
     * The set of clients this OAuth2 server will accept requests from.
     */
    @Singular("client")
    private Set<ClientMetadata> clients;

    /**
     * Cache implementation for OAuth2 objects that need to be stored between client requests.
     */
    private OpenIDConnectCache cache;

    /**
     * Audit implementation for this server.  See interface definition for hooks.
     */
    @Builder.Default
    private OpenIDConnectAuditLogger auditLogger = new NullAuditLogger();

    /**
     * Validator for token status lists, used to check client_status in wallet instance attestations.
     */
    private TokenStatusListValidator tokenStatusListValidator;

    /**
     * Wallet providers list for the wallet instance attestation signer and the client_status list signer.
     * Trust list checks are skipped when not set.
     */
    private TrustlistValidator602 walletProviderLoteValidator;

    /**
     * Private key used to sign tokens.
     */
    private JWK jwk;

    /**
     * Algorithm for jws signing (tokens, responses).
     */
    @Builder.Default
    private JWSAlgorithm defaultSigningAlgorithm = JWSAlgorithm.RS256;

    /**
     * Require pushed authorization requests from clients.
     */
    @Builder.Default
    private boolean requirePushedAuthorizationRequests = true;

    /**
     * Require PKCE.
     */
    @Builder.Default
    private boolean requirePkce = true;

    /**
     * Require challenge claim in client attestation PoP JWTs.
     */
    @Builder.Default
    private boolean requireChallenge = true;

    /**
     * Require client_status claim in wallet instance attestations.  If not required, client_status is still validated when present.
     */
    @Builder.Default
    private boolean requireWalletInstanceAttestation = true;

    /**
     * Support iss parameter on authorization responses.  Default is on.
     */
    @Builder.Default
    private boolean authorizationResponseIssParameterSupported = true;

    @Builder.Default
    private boolean preAuthorizedGrantAnonymousAccessSupported = false;

    /**
     * List of supported algorithms for DPoP signing.
     */
    @Builder.Default
    private Set<JWSAlgorithm> dPopSigningAlgValuesSupported = Set.of(JWSAlgorithm.ES256);

    /**
     * Requires DPoP-bound access tokens.  Default false accepts both with and without DPoP.
     */
    @Builder.Default
    private boolean dPopBoundAccessTokens = false;

    /**
     * Lifetime in seconds for dPop proofs accepted by this server.
     */
    @Builder.Default
    private int dPopLifetimeSeconds = 120;

    /**
     * Time skew in seconds for dPop proofs accepted by this server.
     */
    @Builder.Default
    private int dPopTimeSkewSeconds = 60;

    /**
     * List of supported algorithms for client attestations.
     */
    @Builder.Default
    private List<JWSAlgorithm> clientAttestationSigningAlgValuesSupported = List.of(JWSAlgorithm.ES256, JWSAlgorithm.ES384, JWSAlgorithm.ES512);

    /**
     * List of supported algorithms for client attestation proof-of-posession.
     */
    @Builder.Default
    private List<JWSAlgorithm> clientAttestationPoPSigningAlgValuesSupported = List.of(JWSAlgorithm.ES256, JWSAlgorithm.ES384, JWSAlgorithm.ES512);

    /**
     * Lifetime in seconds for challenges accepted by this server.
     */
    @Builder.Default
    private int challengeLifetimeSeconds = 120;

    /**
     * Backward compatibility - avoid in new applications - ignore client_id parameter missing on pushed authorization requests
     * TODO: remove in future versions
     */
    private boolean disableClientIdCheckOnPARAuthorizationRequests;

    public static OAuth2ServerConfigurationBuilder builder() {
        return new OAuth2ServerConfigurationBuilder()
                .responseMode("query")
                .scopeSupported("openid")
                .codeChallengeMethodSupported("S256");
    }

    public static class OAuth2ServerConfigurationBuilder {

        private JWK jwk;

        public OAuth2ServerConfigurationBuilder keystore(KeyStore keyStore, String keyAlias, String keyPassword) {
            try {
                PrivateKey privateKey = (PrivateKey) keyStore.getKey(keyAlias, keyPassword.toCharArray());
                Certificate certificate = keyStore.getCertificate(keyAlias);
                PublicKey publicKey = certificate.getPublicKey();
                if (publicKey instanceof ECPublicKey) {
                    this.jwk = new ECKey.Builder(Curve.forECParameterSpec(((ECPublicKey) publicKey).getParams()), (ECPublicKey) publicKey)
                            .privateKey(privateKey)
                            .keyUse(KeyUse.SIGNATURE)
                            .keyIDFromThumbprint()
                            .build();

                } else {
                    this.jwk = new RSAKey.Builder((RSAPublicKey) publicKey)
                            .privateKey(privateKey)
                            .keyUse(KeyUse.SIGNATURE)
                            .keyIDFromThumbprint()
                            .build();
                }
                return this;
            } catch (Exception e) {
                throw new IllegalArgumentException("The server configuration failed to convert keystore into JWK", e);
            }
        }

        public OAuth2ServerConfigurationBuilder jwk(JWK jwk) {
            this.jwk = jwk;
            return this;
        }

    }

    /**
     * Find a client by client_id.
     *
     * @param clientId
     * @return client or null if not found
     */
    public ClientMetadata findClient(String clientId) {
        return clients.stream()
                .filter(clientMetadata -> Objects.equals(clientId, clientMetadata.getClientId()))
                .findFirst()
                .orElse(null);
    }

    public void validate() {
        validateUri("issuer", true, issuer);
        validateUri("pushedAuthorizationRequestEndpoint", false, pushedAuthorizationRequestEndpoint);
        validateUri("authorizationEndpoint", false, authorizationEndpoint);
        validateUri("tokenEndpoint", false, tokenEndpoint);
        validateUri("userinfoEndpoint", false, userinfoEndpoint);
        validateUri("jwksUri", false, jwksUri);
        validateLifetime("authorizationRequestLifetimeSeconds", authorizationRequestLifetimeSeconds);
        validateLifetime("authorizationLifetimeSeconds", authorizationLifetimeSeconds);
        validateLifetime("idTokenLifetimeSeconds", idTokenLifetimeSeconds);
        validateLifetime("dPopLifetimeSeconds", dPopLifetimeSeconds);
        validateLifetime("dPopTimeSkewSeconds", dPopTimeSkewSeconds);
        validateLifetime("challengeLifetimeSeconds", challengeLifetimeSeconds);
        validateClients();
        validateList("responseModes", true, responseModes, "query", "form_post", "query.jwt");
        validateScopes();
        validateCodeChallengeMethods();
        Objects.requireNonNull(jwk);
        Objects.requireNonNull(defaultSigningAlgorithm);
        Objects.requireNonNull(tokenEndpointAuthSigningAlgValuesSupported);
    }

    protected void validateRequiredProperty(String property, Object value) {
        if (value == null) {
            throw new IllegalArgumentException("The server requires a value for %s.".formatted(property));
        }
        if (value instanceof String && ((String) value).isEmpty()) {
            throw new IllegalArgumentException("The server requires a value for %s.".formatted(property));
        }
    }

    protected void validateUri(String property, boolean required, URI uri)  {
        if (required) {
            validateRequiredProperty(property, uri);
        }
        if (uri == null) {
            return;
        }
        if (! ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))) {
            throw new IllegalArgumentException("The server requires a http(s) uri for %s.".formatted(property));
        }
        if (uri.getFragment() != null) {
            throw new IllegalArgumentException("The server requires an uri without fragment for %s.".formatted(property));
        }
    }

    protected void validateLifetime(String property, int lifetime) {
        if (lifetime <= 0) {
            throw new IllegalArgumentException("The server requires a positive lifetime for %s.".formatted(property));
        }
    }

    protected void validateClients() {
        if (clients == null || clients.isEmpty()) {
// TODO            throw new IllegalArgumentException("The server requires a list of client metadata");
        }
        Set<String> clientIds = new HashSet<>();
        for (ClientMetadata clientMetadata : clients) {
            clientMetadata.validate();
            if (clientIds.contains(clientMetadata.getClientId())) {
                throw new IllegalArgumentException("Client %s has already been registered with the server.".formatted(clientMetadata.getClientId()));
            }
            clientIds.add(clientMetadata.getClientId());
        }
    }

    protected void validateScopes() {
        if (scopesSupported == null || scopesSupported.isEmpty()) {
            throw new IllegalArgumentException("The server requires a list of supported scopes");
        }

    }

    protected void validateCodeChallengeMethods()  {
        if (requirePkce && codeChallengeMethodsSupported.isEmpty()) {
            throw new IllegalArgumentException("The server requires a list of supported code challenge methods when PKCE is required");
        }
        if (!codeChallengeMethodsSupported.isEmpty() && codeChallengeMethodsSupported.retainAll(Collections.singleton("S256"))) {
            throw new IllegalArgumentException("The server only supported code challenge method S256");
        }
    }

    protected void validateList(String property, boolean required, Collection<String> list, String... acceptedValues) {
        if (required && (list == null || list.isEmpty())) {
            throw new IllegalArgumentException("The server requires a list of values for %s.".formatted(property));
        }
        if (list == null) {
            return;
        }
        if (! list.stream().allMatch(s -> s != null && ! s.isEmpty())) {
            throw new IllegalArgumentException("The server requires a list of non-empty values for %s.".formatted(property));
        }
        if (acceptedValues.length > 0) {
            Set<String> accepted = Set.of(acceptedValues);
            if (!accepted.containsAll(list)) {
                throw new IllegalArgumentException("The server detected illegal values in list of values for %s.".formatted(property));
            }
        }
    }

    public boolean supportsAuthorizationDetailsType(String type) {
        return getAuthorizationDetailsTypesSupported().contains(type);
    }

    /**
     * Gets calculated endpoint uri for OpenID Connect discovery endpoint.
     */
    public URI getOidcDiscoveryEndpoint() {
        return URIUtils.appendPath(getIssuer(), "/.well-known/openid-configuration");
    }

}
