package no.idporten.eudiw.verifier.trustlist;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@Validated
@ConfigurationProperties(
        prefix = "verifier-service.trustlist-validator-config")
public record TrustlistValidatorConfiguration(
        List<TrustlistConfiguration> trustlistConfiguration
) {
}
