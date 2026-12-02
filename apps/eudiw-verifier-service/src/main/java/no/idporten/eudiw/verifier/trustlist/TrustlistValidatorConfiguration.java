package no.idporten.eudiw.verifier.trustlist;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.Map;

@Validated
@ConfigurationProperties(
        prefix = "verifier-service.trustlist-validator-config")
public record TrustlistValidatorConfiguration(
        Map<@NotBlank String, @Valid @NotNull TrustlistConfiguration> lists
) {
    public TrustlistValidatorConfiguration {
        lists = lists == null ? Map.of() : Map.copyOf(lists);
    }
}
