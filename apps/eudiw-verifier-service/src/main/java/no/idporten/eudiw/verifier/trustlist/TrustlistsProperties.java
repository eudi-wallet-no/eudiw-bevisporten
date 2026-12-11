package no.idporten.eudiw.verifier.trustlist;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import net.eidas2sandkasse.trustlist.TrustlistValidatorConfig;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Validated
@ConfigurationProperties("trustlists")
public record TrustlistsProperties(
        @DefaultValue("3s") Duration readTimeout,
        @DefaultValue("3s") Duration connectTimeout,
        Map<String, TrustlistValidatorConfig> trustlistValidators,
        List<@NotBlank String> pidValidators,
        URI pid,
        @NotNull URI attestations
)
{}
