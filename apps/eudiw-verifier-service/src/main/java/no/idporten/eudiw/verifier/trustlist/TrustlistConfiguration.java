package no.idporten.eudiw.verifier.trustlist;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import net.eidas2sandkasse.trustlist.TrustlistType;
import net.eidas2sandkasse.trustlist.TrustlistValidatorConfig;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.time.Duration;

public record TrustlistConfiguration(
        @DefaultValue("3s") Duration readTimeout,
        @DefaultValue("3s") Duration connectTimeout,
        @DefaultValue("true") boolean cacheEnabled,
        @NotBlank String listSigningCertificatePem,
        @NotNull TrustlistType listType,
        @NotNull URI uri

) {
    public TrustlistValidatorConfig toValidatorConfig() {
        return new TrustlistValidatorConfig(
                listType,
                uri,
                TrustlistValidatorConfig.certificateFromPem(asPem(listSigningCertificatePem)),
                connectTimeout,
                readTimeout,
                cacheEnabled);
    }

    private static String asPem(String certificate) {
        if (certificate.contains("-----BEGIN CERTIFICATE-----")) {
            return certificate;
        }
        return """
                -----BEGIN CERTIFICATE-----
                %s
                -----END CERTIFICATE-----
                """.formatted(certificate);
    }
}
