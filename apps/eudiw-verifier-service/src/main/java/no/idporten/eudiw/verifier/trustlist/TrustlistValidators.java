package no.idporten.eudiw.verifier.trustlist;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import net.eidas2sandkasse.trustlist.TrustlistException;
import net.eidas2sandkasse.trustlist.TrustlistValidator;
import net.eidas2sandkasse.trustlist.TrustlistType;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.security.cert.X509Certificate;

@Slf4j
@Component
public class TrustlistValidators {

    private final Map<String, TrustlistValidator> validators;
    private final List<String> pidValidators;

    public TrustlistValidators(TrustlistsProperties properties) {
        if (properties.trustlistValidators() == null) {
            throw new IllegalStateException("Missing trustlists.trustlist-validators configuration");
        }
        if (properties.pidValidators() == null || properties.pidValidators().isEmpty()) {
            throw new IllegalStateException("Missing trustlists.pid-validators configuration");
        }
        for (String name : properties.pidValidators()) {
            var config = properties.trustlistValidators().get(name);
            if (config == null) {
                throw new IllegalStateException("Unknown trustlist: " + name);
            }
            if (config.listType() != TrustlistType.PID_PROVIDERS) {
                throw new IllegalStateException("Invalid PID trustlist: " + name);
            }
        }
        pidValidators = List.copyOf(properties.pidValidators());

        Map<String, TrustlistValidator> created = new LinkedHashMap<>();
        try {
            properties.trustlistValidators().forEach((name, config) ->
                    created.put(name, new TrustlistValidator(config)));
        } catch (RuntimeException e) {
            try {
                closeValidators(created);
            } catch (RuntimeException closeException) {
                e.addSuppressed(closeException);
            }
            throw e;
        }
        validators = Map.copyOf(created);
    }

    public TrustlistValidator get(String name) {
        TrustlistValidator validator = validators.get(name);
        if (validator == null) {
            throw new IllegalArgumentException("No validator configured for trustlist: " + name);
        }
        return validator;
    }

        public boolean isTrustedPid(X509Certificate certificate) {
            for (String name : pidValidators) {
                try {
                    if (get(name).validate(certificate, net.eidas2sandkasse.trustlist.TrustlistService.ISSUANCE)) {
                        log.info("Certificate found and validated OK against 119602 json pid trustlist for {}", name);
                        return true;
                    }
                } catch(TrustlistException e) {
                    log.error("Cannot parse ETSI TS 119 602 json pid trustlist" + " for {}: {}", name, e.getMessage(), e);
                }
            }
            return false;
    }

    @PreDestroy
    public void close() {
        closeValidators(validators);
    }

    private static void closeValidators(Map<String, TrustlistValidator> validators) {
        RuntimeException failure = null;
        for (TrustlistValidator validator : validators.values()) {
            try {
                validator.close();
            } catch (RuntimeException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }
}
