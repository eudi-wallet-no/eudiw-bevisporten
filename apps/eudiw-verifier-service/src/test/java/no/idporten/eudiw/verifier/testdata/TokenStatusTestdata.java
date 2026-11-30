package no.idporten.eudiw.verifier.testdata;

import com.nimbusds.jose.util.X509CertUtils;
import net.eidas2sandkasse.tsl.StatusListFormat;
import net.eidas2sandkasse.tsl.TokenStatus;

import java.security.cert.X509Certificate;
import java.util.Base64;

public class TokenStatusTestdata {

    private TokenStatusTestdata() {
    }

    /**
     * Certificate for status lists signed by Bevisporten.
     */
    public static X509Certificate statusListSignerCertificate() {
        return X509CertUtils.parse(Base64.getDecoder().decode(new Certificates().getSecondBevisporten()));
    }

    public static TokenStatus tokenStatus(int status, X509Certificate signerCertificate) {
        return new TokenStatus(status, StatusListFormat.JWT, signerCertificate);
    }

}
