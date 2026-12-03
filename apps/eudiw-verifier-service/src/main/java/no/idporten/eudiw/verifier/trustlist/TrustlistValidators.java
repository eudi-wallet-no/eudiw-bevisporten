package no.idporten.eudiw.verifier.trustlist;

import jakarta.annotation.PreDestroy;
import net.eidas2sandkasse.trustlist.TrustlistValidator;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

@Component
public class TrustlistValidators {

    private final Map<String, TrustlistValidator> validators;

    public TrustlistValidators(TrustlistsProperties properties) {
        Map<String, TrustlistValidator> created = new HashMap<>();
        try {
            properties.namedTrustlists().forEach((name, entry) -> {
                if (entry.validator() != null) {
                    created.put(name, new TrustlistValidator(entry.validator()));
                }
            });
        } catch (RuntimeException e) {
            created.values().forEach(TrustlistValidator::close);
            throw e;
        }
        validators = Map.copyOf(created);
    }

    TrustlistValidator get(String name) {
        TrustlistValidator validator = validators.get(name);
        if (validator == null) {
            throw new IllegalStateException("No validator configured for trustlist: " + name);
        }
        return validator;
    }

    @PreDestroy
    public void close() {
        validators.values().forEach(TrustlistValidator::close);
    }
}
