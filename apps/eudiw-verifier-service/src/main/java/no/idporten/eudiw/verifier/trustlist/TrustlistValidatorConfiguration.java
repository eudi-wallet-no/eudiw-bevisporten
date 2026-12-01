package no.idporten.eudiw.verifier.trustlist;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.Map;

@Validated
@ConfigurationProperties(
        prefix = "verifier-service.trustlist-validator-config")
public record TrustlistValidatorConfiguration(
        @DefaultValue("3s") Duration readTimeout,
        @DefaultValue("3s") Duration connectTimeout,
        @DefaultValue("true") boolean cacheEnabled,
        @NotEmpty Map<Enum602, @Valid Config602> certificates
) {
}
