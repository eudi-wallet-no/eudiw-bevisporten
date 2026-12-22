package net.eidas2sandkasse.trustlist;

import io.ktor.client.engine.HttpClientEngine;
import net.eidas2sandkasse.trustlist.etsi.Etsi602Client;
import net.eidas2sandkasse.trustlist.etsi.Etsi602XmlClient;
import net.eidas2sandkasse.trustlist.etsi.TrustlistClient;

import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Objects;

/**
 * Validates certificates against the signed ETSI 119 602 list given by the {@link TrustlistValidatorConfig}.
 */
public class TrustlistValidator implements AutoCloseable {

    private final TrustlistClient client;

    public TrustlistValidator(TrustlistValidatorConfig config) {
        this(config, null);
    }

    TrustlistValidator(TrustlistValidatorConfig config, HttpClientEngine engine) {
        TrustlistException.requireNonNull(config, "Configuration is required");
        this.client = switch (config.format()) {
            case JSON -> engine == null ? new Etsi602Client(config) : new Etsi602Client(config, engine);
            case XML -> engine == null ? new Etsi602XmlClient(config) : new Etsi602XmlClient(config, engine);
        };
    }

    /**
     * @throws TrustlistException when the list cannot be loaded or verified
     */
    public boolean validate(X509Certificate certificate, TrustlistService service) {
        return validate(List.of(TrustlistException.requireNonNull(certificate, "Certificate is required")), service);
    }

    /**
     * The chain must start with the leaf certificate and contain any intermediate certificates.
     * @throws TrustlistException when the list cannot be loaded or verified
     */
    protected boolean validate(List<X509Certificate> chain, TrustlistService service) {
        TrustlistException.requireNonNull(service, "Service is required");
        if (chain == null || chain.isEmpty() || chain.stream().anyMatch(Objects::isNull)) {
            throw new TrustlistException("A non-empty certificate chain is required");
        }
        try {
            return client.validate(List.copyOf(chain), service);
        } catch (Exception e) {
            throw new TrustlistException("Could not validate certificate against trust list", e);
        }
    }

    @Override
    public void close() {
        client.close();
    }
}
