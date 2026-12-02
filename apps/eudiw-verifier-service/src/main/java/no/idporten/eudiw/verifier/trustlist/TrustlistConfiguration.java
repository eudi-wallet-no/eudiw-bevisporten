package no.idporten.eudiw.verifier.trustlist;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.time.Duration;

public record TrustlistConfiguration(
        @DefaultValue("3s") Duration readTimeout,
        @DefaultValue("3s") Duration connectTimeout,
        @DefaultValue("true") boolean cacheEnabled,
        @NotBlank String listSigningCertificatePem,
        @NotBlank String listType,
        URI uri

) {
}
