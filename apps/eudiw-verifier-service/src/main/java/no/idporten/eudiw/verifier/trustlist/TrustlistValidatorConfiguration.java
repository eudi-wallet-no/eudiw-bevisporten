package no.idporten.eudiw.verifier.trustlist;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties(prefix = "trustlist-validator-config")
public record TrustlistValidatorConfiguration (
            @DefaultValue("3s") Duration readTimeout,
            @DefaultValue("3s") Duration connectTimeout,
             boolean cacheEnabled)
{ }
