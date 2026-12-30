package net.eidas2sandkasse.trustlist;

import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Objects;

import net.eidas2sandkasse.trustlist.etsi.Etsi612Client;

public class TrustlistValidator612 implements AutoCloseable{

    private final Etsi612Client client;

    public TrustlistValidator612(Trustlist612Config config) {
        this.client = new Etsi612Client(TrustlistException.requireNonNull(config, "Configuration is required"));
    }

    /**
     * @throws TrustlistException when the list cannot be loaded or verified
     */
    public boolean validate(X509Certificate certificate) {
        return validate(List.of(TrustlistException.requireNonNull(certificate, "Certificate is required")));
    }

    /**
     * The chain must start with the leaf certificate and contain any intermediate certificates.
     * @throws TrustlistException when the list cannot be loaded or verified
     */
    protected boolean validate(List<X509Certificate> chain) {
        if (chain == null || chain.isEmpty() || chain.stream().anyMatch(Objects::isNull)) {
            throw new TrustlistException("A non-empty certificate chain is required");
        }
        try {
            return client.validate(List.copyOf(chain));
        } catch (Exception e) {
            throw new TrustlistException("Could not validate certificate against trust list", e);
        }
    }

    @Override
    public void close() {
        client.close();
    }
}
