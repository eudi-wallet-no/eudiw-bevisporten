package no.idporten.eudiw.oauth2.server.crypto;

import net.eidas2sandkasse.trustlist.TrustlistValidatorConfig;
import org.springframework.boot.context.properties.ConfigurationPropertiesBinding;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

import java.security.cert.X509Certificate;

/**
 * Binds PEM certificates in configuration properties.
 */
@Component
@ConfigurationPropertiesBinding
public class X509CertificateConverter implements Converter<String, X509Certificate> {

    @Override
    public X509Certificate convert(String pem) {
        return TrustlistValidatorConfig.certificateFromPem(pem);
    }
}
