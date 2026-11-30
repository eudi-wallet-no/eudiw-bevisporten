package net.eidas2sandkasse.trustlist;

import net.eidas2sandkasse.trustlist.etsi.Etsi602Client;

import java.net.URI;
import java.security.PublicKey;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Objects;

/**
 * Validates certificates against a signed ETSI 119 602 PID providers list.
 */
public class TrustlistValidator implements AutoCloseable {

    private final Etsi602Client client;

    public TrustlistValidator(PublicKey trustedListSigningKey) {
        this(trustedListSigningKey, TrustlistValidatorConfig.defaults());
    }

    public TrustlistValidator(PublicKey trustedListSigningKey, TrustlistValidatorConfig config) {
        Objects.requireNonNull(trustedListSigningKey, "Trusted list signing key is required");
        Objects.requireNonNull(config, "Configuration is required");
        this.client = new Etsi602Client(trustedListSigningKey, config);
    }

    public boolean validate(URI uri, X509Certificate certificate) {
        return validate(uri, List.of(Objects.requireNonNull(certificate, "Certificate is required")));
    }

    /**
     * The chain must start with the leaf certificate and contain any intermediate certificates.
     * @throws TrustlistException when the list cannot be loaded or verified
     */
    protected boolean validate(URI uri, List<X509Certificate> chain) {
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            throw new TrustlistException("Trust list URI must be an absolute HTTPS URI");
        }
        if (chain == null || chain.isEmpty() || chain.stream().anyMatch(Objects::isNull)) {
            throw new TrustlistException("A non-empty certificate chain is required");
        }
        try {
            return client.validate(uri.toString(), List.copyOf(chain));
        } catch (Exception e) {
            throw new TrustlistException("Could not validate certificate against trust list", e);
        }
    }

    public boolean validateSeveralTrustlists(List<URI> uris, X509Certificate certificate) {
        for (URI uri : uris) {
            if (validate(uri, certificate)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void close() {
        client.close();
    }
}
