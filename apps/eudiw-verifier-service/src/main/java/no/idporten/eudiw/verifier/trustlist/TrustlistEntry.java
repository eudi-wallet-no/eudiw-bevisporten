package no.idporten.eudiw.verifier.trustlist;

import net.eidas2sandkasse.trustlist.TrustlistValidatorConfig;

import java.net.URI;

public record TrustlistEntry(TrustlistFormat format, URI uri, TrustlistValidatorConfig validator) {

    public TrustlistEntry {
        if (format == null) {
            throw new IllegalArgumentException("Trustlist format is required");
        }
        if (uri == null || validator != null) {
            throw new IllegalArgumentException("XML trustlists require a URI and no validator configuration");
        }
    }

    public URI listUri() {
        return validator == null ? uri : validator.uri();
    }
}
