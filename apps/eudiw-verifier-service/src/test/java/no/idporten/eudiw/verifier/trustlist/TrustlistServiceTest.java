package no.idporten.eudiw.verifier.trustlist;

import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jose.util.X509CertUtils;
import net.eidas2sandkasse.trustlist.TrustlistValidator;
import net.eidas2sandkasse.trustlist.TrustlistException;
import no.idporten.eudiw.verifier.VerificationException;
import no.idporten.eudiw.verifier.openid4vp.validation.ValidationStatus;
import no.idporten.eudiw.verifier.trustlist.etsi602.LoTEJson;
import no.idporten.eudiw.verifier.trustlist.etsi602.ValueCertificate;
import no.idporten.eudiw.verifier.trustlist.etsi602xml.LoTEXml602;
import no.idporten.eudiw.verifier.trustlist.etsi612.LoTEXml;
import no.idporten.eudiw.verifier.testdata.Certificates;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;


import static no.idporten.eudiw.verifier.testdata.TrustlistTestdata.getJsonTrustlist;
import static no.idporten.eudiw.verifier.testdata.TrustlistTestdata.getXmlTrustlist;
import static no.idporten.eudiw.verifier.testdata.TrustlistTestdata.getJsonInvalidCertList;
import static no.idporten.eudiw.verifier.testdata.TrustlistTestdata.getXmlWebuildPidTrustlist;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.URI;
import java.security.cert.X509Certificate;
import java.text.ParseException;
import java.util.List;

@SpringBootTest
@ActiveProfiles("junit")
@DisplayName("When checking trustlists, then certificate trust is expected to be verified")
class TrustlistServiceTest {

    private static final Logger log = LoggerFactory.getLogger(TrustlistServiceTest.class);
    public static final URI XMLTRUSTLISTURL = URI.create("https://tillitsliste.eidas2sandkasse.dev/no_eidas2sandkasse_dev_tsl.xtsl");
    public static final URI JSONTRUSTLISTURL = URI.create("https://tillitsliste.eidas2sandkasse.dev/no_eidas2sandkasse_dev_pid.jws");
    public static final URI JWTTRUSTLISTURL = URI.create("https://trustlist.webuild.jwt");
    public static final URI XMLWEBUILDPIDTRUSTLISTURL = URI.create("https://tl-api.dev.idunion.info/api/v1/xPnOSuTc/etsi/tl.xml");
    public static final TrustlistReference XMLTRUSTLIST = new TrustlistReference("eidas2sandkasse.xtsl", XMLTRUSTLISTURL, TrustlistFormat.ETSI_612_XML);
    public static final TrustlistReference JSONTRUSTLIST = new TrustlistReference("eidas2sandkasse-pid", JSONTRUSTLISTURL, TrustlistFormat.ETSI_602_JSON);
    public static final TrustlistReference JWTTRUSTLIST = new TrustlistReference("webuild-pid", JWTTRUSTLISTURL, TrustlistFormat.ETSI_602_JSON);
    public static final TrustlistReference XMLWEBUILDPIDTRUSTLIST = new TrustlistReference("webuild-xml", XMLWEBUILDPIDTRUSTLISTURL, TrustlistFormat.ETSI_602_XML);
    public static final String APPLICATION_JOSE_JSON = "application/jose+json";
    public static final String APPLICATION_ETSI_TSL_XML = "application/vnd.etsi.tsl+xml";
    public static final String BEGIN_CERTIFICATE = "-----BEGIN CERTIFICATE-----";
    public static final String END_CERTIFICATE = "-----END CERTIFICATE-----";

    private static final String ROMANIAN_PID_DOCUMENT_SIGNER = """
            -----BEGIN CERTIFICATE-----
            MIIECzCCA7KgAwIBAgIQTr4+ckmEkQn5H/yqoq9nwTAKBggqhkjOPQQDAjBkMQsw
            CQYDVQQGEwJSTzE2MDQGA1UECgwtRGlyZWN0aWEgR2VuZXJhbGEgcGVudHJ1IEV2
            aWRlbnRhIFBlcnNvYW5lbG9yMR0wGwYDVQQDDBRSTyBQSUQgREVWIElBQ0EgUm9v
            dDAeFw0yNjEwMjUwODM3NThaFw0yNzEwMjUwODM3NThaMIGGMQswCQYDVQQGEwJS
            TzE5MDcGA1UECgwwRElSRUPFoklBIEdFTkVSQUzEgiBQRU5UUlUgRVZJREVOxaJB
            IFBFUlNPQU5FTE9SMRcwFQYDVQRhDA5OVFJSTy0yNjM2Mjg3MDEjMCEGA1UEAwwa
            Uk8gUElEIERFViBEb2N1bWVudCBTaWduZXIwWTATBgcqhkjOPQIBBggqhkjOPQMB
            BwNCAASLqOyRasBVBrXkXggd8hk8MX3Y0Sp/+eLnKdN6WaDZrJJvCH+hD06U5vK8
            3FqdlnT+hD7bwek4jiQBAzmqTO/0o4ICITCCAh0wDAYDVR0TAQH/BAIwADAOBgNV
            HQ8BAf8EBAMCB4AwEgYDVR0lBAswCQYHKIGMXQUBAjAdBgNVHQ4EFgQUYvbBYmfD
            IeTpo7Hz0oRp0AKyXlkwHwYDVR0jBBgwFoAUmAL5Ih5MWEMp6W8VJ2/M9+9Bmy8w
            IQYDVR0gBBowGDAWBhRpg9CVqpDtrsqK75D3nobGvvCPHDCBpQYIKwYBBQUHAQEE
            gZgwgZUwSQYIKwYBBQUHMAKGPWh0dHBzOi8vd2FsbGV0LXNhbmRib3gubWFpLmdv
            di5yby9waWQtYmFja2VuZC92MS9waWQvaWFjYS5jZXIwSAYIKwYBBQUHMAKGPGh0
            dHA6Ly93YWxsZXQtc2FuZGJveC5tYWkuZ292LnJvL3BpZC1iYWNrZW5kL3YxL3Bp
            ZC9pYWNhLmNlcjCBlAYDVR0fBIGMMIGJMEOgQaA/hj1odHRwczovL3dhbGxldC1z
            YW5kYm94Lm1haS5nb3Yucm8vcGlkLWJhY2tlbmQvdjEvcGlkL2lhY2EuY3JsMEKg
            QKA+hjxodHRwOi8vd2FsbGV0LXNhbmRib3gubWFpLmdvdi5yby9waWQtYmFja2Vu
            ZC92MS9waWQvaWFjYS5jcmwwIgYDVR0SBBswGYYXaHR0cHM6Ly9kZ2VwLm1haS5n
            b3Yucm8wIwYIKwYBBQUHAQMEFzAVMBMGBgQAjkYBBjAJBgcEAIvsTgEBMAoGCCqG
            SM49BAMCA0cAMEQCIFMTh0eIvdIOFUoKExHTqQkTFBNgt2kpWgYxX/kXNlwPAiBJ
            6iHyz/13FxdrGawLP9opSkk0jY6bI/TVlsPRTq9DLQ==
            -----END CERTIFICATE-----
            """;
    private static final String ROMANIAN_PID_IACA_ROOT = """
            -----BEGIN CERTIFICATE-----
            MIICMDCCAdagAwIBAgIUKqKrVJnBDPQVp5ADKEEDfcwNAc0wCgYIKoZIzj0EAwIw
            ZDELMAkGA1UEBhMCUk8xNjA0BgNVBAoMLURpcmVjdGlhIEdlbmVyYWxhIHBlbnRy
            dSBFdmlkZW50YSBQZXJzb2FuZWxvcjEdMBsGA1UEAwwUUk8gUElEIERFViBJQUNB
            IFJvb3QwHhcNMjYxMDEyMTM1MzUyWhcNNDYxMDEyMTM1MzUyWjBkMQswCQYDVQQG
            EwJSTzE2MDQGA1UECgwtRGlyZWN0aWEgR2VuZXJhbGEgcGVudHJ1IEV2aWRlbnRh
            IFBlcnNvYW5lbG9yMR0wGwYDVQQDDBRSTyBQSUQgREVWIElBQ0EgUm9vdDBZMBMG
            ByqGSM49AgEGCCqGSM49AwEHA0IABASg0N2UU/bhK/WKv6XGwA7TGj9ZwakaRty6
            RnsiY2phXStpuIC7IbqtwfvuRNXpmyrR1Yr0HMw4d2QsQi7R0C2jZjBkMBIGA1Ud
            EwEB/wQIMAYBAf8CAQAwDgYDVR0PAQH/BAQDAgEGMB0GA1UdDgQWBBSYAvkiHkxY
            QynpbxUnb8z370GbLzAfBgNVHSMEGDAWgBSYAvkiHkxYQynpbxUnb8z370GbLzAK
            BggqhkjOPQQDAgNIADBFAiAdIoc6WhtgVJlLjp06urHkbTFYDbLS8mMhJ1uT2SCY
            5gIhAOFPY0ESJCM+0ChaoIPR+wO0kNNzkOIcxUXQ+rA7V1m/
            -----END CERTIFICATE-----
            """;

    private TrustlistService trustlistService;

    private MockRestServiceServer mockServer;

    @Autowired
    private TrustlistsProperties trustlistProperties;

    private final Certificates certificates = new Certificates();

    private TrustlistValidator trustlistValidator;

    private TrustlistValidators validators;

    @BeforeEach
    void setup() {
        RestClient.Builder builder = RestClient.builder();
        mockServer = MockRestServiceServer.bindTo(builder).build();
        RestClient restclient = builder.build();
        trustlistValidator = Mockito.mock(TrustlistValidator.class);
        validators = Mockito.mock(TrustlistValidators.class);
        Mockito.lenient().when(validators.get("eidas2sandkasse-pid")).thenReturn(trustlistValidator);
        Mockito.lenient().when(validators.get("webuild-pid")).thenReturn(trustlistValidator);
        trustlistService = new TrustlistService(restclient, trustlistProperties, validators);
    }


    @Test
    @DisplayName("that method of conecting to trustlist takes the uri and returns LoTE from ETSI TS 119 612")
    void connectToTrustlistReturnsLoteWhenUriIsCorrect612() {

        mockServer.expect(requestTo(XMLTRUSTLISTURL))
                .andRespond(withSuccess(getXmlTrustlist(), MediaType.parseMediaType(APPLICATION_ETSI_TSL_XML)));

        LoTEXml lote = (LoTEXml) trustlistService.connectToTrustlist(XMLTRUSTLIST);
        assertNotNull(lote);
        assertEquals("DIGITALISERINGSDIREKTORATET", lote.schemeInformation().schemeName().names().getFirst().getValue());
    }

    @Test
    @DisplayName("that method of connecting to trustlist takes the uri and returns LoTE from ETSI TS 119 602")
    void connectToTrustlistReturnsLotResponseeWhenUriIsCorrect602() {

        mockServer.expect(requestTo(JSONTRUSTLISTURL))
                .andRespond(withSuccess(getJsonTrustlist(), MediaType.parseMediaType(APPLICATION_JOSE_JSON)));

        LoTEJson lote = (LoTEJson) trustlistService.connectToTrustlist(JSONTRUSTLIST);
        assertNotNull(lote);
        assertEquals("Tillitsliste for Personal Identification Data tilbydere i eidas2sandkasse i test", lote.lote().schemeInformation().schemeName().getFirst().getLocalisedValue());
    }

    @Test
    @DisplayName("that a jwt trustlist URL is parsed as an ETSI TS 119 602 trustlist")
    void connectToTrustlistReturnsLoteWhenJwtUriIsCorrect602() {
        mockServer.expect(requestTo(JWTTRUSTLISTURL))
                .andRespond(withSuccess(getJsonTrustlist(), MediaType.parseMediaType(APPLICATION_JOSE_JSON)));

        LoTEJson lote = (LoTEJson) trustlistService.connectToTrustlist(JWTTRUSTLIST);

        assertEquals("Tillitsliste for Personal Identification Data tilbydere i eidas2sandkasse i test",
                lote.lote().schemeInformation().schemeName().getFirst().getLocalisedValue());
    }

    @Test
    @DisplayName("that 612 trustlist has expected content")
    void trustlistHasExpectedContent() {
        mockServer.expect(requestTo(XMLTRUSTLISTURL))
                .andRespond(withSuccess(getXmlTrustlist(), MediaType.parseMediaType(APPLICATION_ETSI_TSL_XML)));

        LoTEXml lote = (LoTEXml) trustlistService.connectToTrustlist(XMLTRUSTLIST);
        assertAll(
                () -> assertNotNull(lote),
                () -> assertEquals("DIGITALISERINGSDIREKTORATET", lote.schemeInformation().schemeName().names().getFirst().getValue()),
                () -> assertEquals("https://docs.digdir.no/docs/lommebok/lommebok_om.html", lote.schemeInformation().informationUris().uris().getFirst().getValue()),
                () -> assertEquals(certificates.getBevisportenCertificate(), lote.serviceProviderList().trustServiceProviders().getFirst().services().services().getFirst().serviceInformation().serviceDigitalIdentity().digitalIds().get(1).getCert()),
                () -> assertEquals(certificates.trustlistCertificateInsideSignatureField(), lote.signature().keyInfo().x509Data().x509Certificate()),
                () -> assertEquals("AQYIX13utrL7PoajrKm53SN7x0VTb49kaHCt3CzYNAY=", lote.signature().signedInfo().reference().digestValue())
        );

    }

    @Test
    @DisplayName("that 612 trustlists from config properties are read in, and that the list of trustlists are used " +
            "when checking for matching entry in trustlist")
    void checkIfUrlsFromTrustlistPropertiesAreIteratedOverAndUsedWhenSerarhingForMatchingEntry() {
        mockServer.expect(requestTo(XMLTRUSTLISTURL))
                .andRespond(withSuccess(getXmlTrustlist(), MediaType.parseMediaType(APPLICATION_ETSI_TSL_XML)));
        X509Certificate cert = X509CertUtils.parse(BEGIN_CERTIFICATE + certificates.getBevisportenCertificate() + END_CERTIFICATE);
        ValidationStatus result = trustlistService.checkIfCertificateFromJwsHeaderIsOnTrustlist(cert);
        assertEquals(ValidationStatus.VALID, result);
    }

    @Test
    @DisplayName("that certificate down the list on 612 is checked when first entry is not matching")
    void checkIfCertificateDownTheListIsCheckedAgainst612() {
        mockServer.expect(requestTo(XMLTRUSTLISTURL))
                .andRespond(withSuccess(getXmlTrustlist(), MediaType.parseMediaType(APPLICATION_ETSI_TSL_XML)));
        X509Certificate cert = X509CertUtils.parse(BEGIN_CERTIFICATE + certificates.getSecondBevisporten() + END_CERTIFICATE);
        ValidationStatus result = trustlistService.checkIfCertificateFromJwsHeaderIsOnTrustlist(cert);
        assertEquals(ValidationStatus.VALID, result);
    }

    @Test
    @DisplayName("that if certificate from vp token response from wallet is not on trustlist, result is false")
    void resultIsFalseWhenCertIsNotOnTrustlist() {
        mockServer.expect(requestTo(XMLTRUSTLISTURL))
                .andRespond(withSuccess(getXmlTrustlist(), MediaType.parseMediaType(APPLICATION_ETSI_TSL_XML)));
        X509Certificate cert = X509CertUtils.parse(BEGIN_CERTIFICATE + certificates.certificateThatIsNotOnTrustlist() + END_CERTIFICATE);
        ValidationStatus result = trustlistService.checkIfCertificateFromJwsHeaderIsOnTrustlist(cert);
        assertEquals(ValidationStatus.INVALID, result);
    }

    @Test
    @DisplayName("that comparing certificates fails when the certificates are different")
    void testCompareCertificatesFailsWhenCertificatesAreDifferent() {
        X509Certificate cert1 = X509CertUtils.parse(BEGIN_CERTIFICATE + certificates.trustlistCertificatePIDFirstOnList() + END_CERTIFICATE);
        X509Certificate cert2 = X509CertUtils.parse(BEGIN_CERTIFICATE + certificates.trustlistCertificatePIDSecondOnList() + END_CERTIFICATE);
        assertFalse(trustlistService.compareCertificates(cert1, cert2));
    }

    @Test
    @DisplayName("that comparing certificates succeeds when the certificates are the same when one is parsed through " +
            "ValueCertificate while other is parsed in test")
    void testCompareCertificatesSucceedsWhenCertificatesAreTheSame() {
        ValueCertificate certificate = new ValueCertificate(certificates.trustlistCertificatePIDFirstOnList());
        X509Certificate cert2 = X509CertUtils.parse(BEGIN_CERTIFICATE + certificates.trustlistCertificatePIDFirstOnList() + END_CERTIFICATE);
        assertTrue(trustlistService.compareCertificates(certificate.getCertificateAsX509Object(), cert2));
    }

    @Test
    @DisplayName("that xml is parsed correctly into xml lote object")
    void testXmlListMapping() {
        LoTEXml lote = trustlistService.xmlListMapping(getXmlTrustlist());
        assertNotNull(lote);
        assertEquals("DIGITALISERINGSDIREKTORATET", lote.schemeInformation().schemeName().names().getFirst().getValue());
        assertEquals("https://docs.digdir.no/docs/lommebok/lommebok_om.html", lote.schemeInformation().informationUris().uris().getFirst().getValue());
    }

    @Test
    @DisplayName("that json is parsed correctly into json lote object")
    void testJsonListMapping() {
        LoTEJson lote = trustlistService.jsonListMapping(getJsonTrustlist());
        assertNotNull(lote);
        assertEquals("Tillitsliste for Personal Identification Data tilbydere i eidas2sandkasse i test", lote.lote().schemeInformation().schemeName().getFirst().getLocalisedValue());
    }

    private static String jsonTrustlistWithPayload(String payload) throws ParseException {
        JWSObject trustlist = JWSObject.parse(getJsonTrustlist());
        return "%s.%s.%s".formatted(trustlist.getHeader().toBase64URL(), Base64URL.encode(payload), trustlist.getSignature());
    }

    @Test
    @DisplayName("When checking a JSON trustlist, then the validator configured for that list is used")
    void checksJsonTrustlistWithItsConfiguredValidator() {
        X509Certificate signer = X509CertUtils.parse(ROMANIAN_PID_DOCUMENT_SIGNER);
        Mockito.when(trustlistValidator.validate(signer, net.eidas2sandkasse.trustlist.TrustlistService.ISSUANCE)).thenReturn(true);

        assertTrue(trustlistService.checkJson602(JSONTRUSTLIST, signer));
        Mockito.verify(trustlistValidator).validate(signer, net.eidas2sandkasse.trustlist.TrustlistService.ISSUANCE);
    }

    @Test
    @DisplayName("When the first JSON list does not match, then the second list is checked")
    void checksNextConfiguredValidator() {
        X509Certificate signer = X509CertUtils.parse(ROMANIAN_PID_DOCUMENT_SIGNER);
        TrustlistValidator second = Mockito.mock(TrustlistValidator.class);
        Mockito.when(validators.get("webuild-pid")).thenReturn(second);
        Mockito.when(second.validate(signer, net.eidas2sandkasse.trustlist.TrustlistService.ISSUANCE)).thenReturn(true);

        assertEquals(ValidationStatus.VALID,
                trustlistService.checkIfCertificateFromJwsHeaderIsOnTrustlist(signer, List.of(JSONTRUSTLIST, JWTTRUSTLIST)));
        Mockito.verify(trustlistValidator).validate(signer, net.eidas2sandkasse.trustlist.TrustlistService.ISSUANCE);
        Mockito.verify(second).validate(signer, net.eidas2sandkasse.trustlist.TrustlistService.ISSUANCE);
    }

    @Test
    @DisplayName("When the first JSON list matches, then later lists are not checked")
    void stopsAfterFirstMatch() {
        X509Certificate signer = X509CertUtils.parse(ROMANIAN_PID_DOCUMENT_SIGNER);
        Mockito.when(trustlistValidator.validate(signer, net.eidas2sandkasse.trustlist.TrustlistService.ISSUANCE)).thenReturn(true);

        assertEquals(ValidationStatus.VALID,
                trustlistService.checkIfCertificateFromJwsHeaderIsOnTrustlist(signer, List.of(JSONTRUSTLIST, JWTTRUSTLIST)));
        Mockito.verify(validators, Mockito.never()).get("webuild-pid");
    }

    @Test
    @DisplayName("When the first list cannot be validated, then validation fails without checking later lists")
    void propagatesListValidationFailure() {
        X509Certificate signer = X509CertUtils.parse(ROMANIAN_PID_DOCUMENT_SIGNER);
        Mockito.when(trustlistValidator.validate(signer, net.eidas2sandkasse.trustlist.TrustlistService.ISSUANCE))
                .thenThrow(new TrustlistException("Invalid signature"));

        assertThrows(VerificationException.class,
                () -> trustlistService.checkIfCertificateFromJwsHeaderIsOnTrustlist(signer, List.of(JSONTRUSTLIST, JWTTRUSTLIST)));
        Mockito.verify(validators, Mockito.never()).get("webuild-pid");
    }

    @Test
    @DisplayName("testCheckXML612")
    void testCheckXML612() {
        mockServer.expect(requestTo(XMLTRUSTLISTURL))
                .andRespond(withSuccess(getXmlTrustlist(), MediaType.parseMediaType(APPLICATION_ETSI_TSL_XML)));

        ValueCertificate certificate = new ValueCertificate(certificates.getSecondBevisporten());
        X509Certificate cert = certificate.getCertificateAsX509Object();
        boolean check = trustlistService.checkXml612(XMLTRUSTLISTURL, cert);
        assertTrue(check);
    }

//    @Test
//    @DisplayName("that a real ETSI TS 119 602 XML trustlist URL is parsed as an ETSI TS 119 602 XML trustlist")
//    void connectToTrustlistReturnsLoteWhenXmlUriIsCorrect602Xml() {
//        mockServer.expect(requestTo(XMLWEBUILDPIDTRUSTLISTURL))
//                .andRespond(withSuccess(getXmlWebuildPidTrustlist(), MediaType.parseMediaType(APPLICATION_ETSI_TSL_XML)));
//
//        LoTEXml602 lote = (LoTEXml602) trustlistService.connectToTrustlist(XMLWEBUILDPIDTRUSTLIST);
//
//        assertEquals("EU:EN_WEBUILD - PID Providers", lote.schemeInformation().schemeName().names().getFirst().value());
//    }

    @Test
    @DisplayName("that the ETSI TS 119 602 XML trustlist is parsed correctly into its lote object, with all trusted entities")
    void testXml602Mapping() {
        LoTEXml602 lote = trustlistService.xml602Mapping(getXmlWebuildPidTrustlist());
        assertAll(
                () -> assertNotNull(lote),
                () -> assertEquals("EU:EN_WEBUILD - PID Providers", lote.schemeInformation().schemeName().names().getFirst().value()),
                () -> assertEquals("en", lote.schemeInformation().schemeName().names().getFirst().lang()),
                () -> assertEquals(4, lote.trustedEntitiesList().trustedEntities().size())
        );
    }

    @Test
    @DisplayName("testCheckXML602 - certificate for a trusted entity on the XML 602 trustlist is valid")
    void testCheckXML602() {
        mockServer.expect(requestTo(XMLWEBUILDPIDTRUSTLISTURL))
                .andRespond(withSuccess(getXmlWebuildPidTrustlist(), MediaType.parseMediaType(APPLICATION_ETSI_TSL_XML)));

        X509Certificate cert = X509CertUtils.parse(BEGIN_CERTIFICATE + certificates.webuildPidDigdirCertificate() + END_CERTIFICATE);
        boolean check = trustlistService.checkXml602(XMLWEBUILDPIDTRUSTLISTURL, cert);
        assertTrue(check);
    }

    @Test
    @DisplayName("that a certificate not present in the XML 602 trustlist is invalid")
    void testCheckXML602ReturnsFalseWhenCertNotOnTrustlist() {
        mockServer.expect(requestTo(XMLWEBUILDPIDTRUSTLISTURL))
                .andRespond(withSuccess(getXmlWebuildPidTrustlist(), MediaType.parseMediaType(APPLICATION_ETSI_TSL_XML)));

        X509Certificate cert = X509CertUtils.parse(BEGIN_CERTIFICATE + certificates.certificateThatIsNotOnTrustlist() + END_CERTIFICATE);
        boolean check = trustlistService.checkXml602(XMLWEBUILDPIDTRUSTLISTURL, cert);
        assertFalse(check);
    }

    @Test
    @DisplayName("that checkIfCertificateFromJwsHeaderIsOnTrustlist dispatches .xml URLs to the ETSI TS 119 602 XML check")
    void checkCertificateAgainstXml602Trustlist() {
        mockServer.expect(requestTo(XMLWEBUILDPIDTRUSTLISTURL))
                .andRespond(withSuccess(getXmlWebuildPidTrustlist(), MediaType.parseMediaType(APPLICATION_ETSI_TSL_XML)));

        X509Certificate cert = X509CertUtils.parse(BEGIN_CERTIFICATE + certificates.webuildPidDigdirCertificate() + END_CERTIFICATE);
        ValidationStatus result = trustlistService.checkIfCertificateFromJwsHeaderIsOnTrustlist(cert, List.of(XMLWEBUILDPIDTRUSTLIST));

        assertEquals(ValidationStatus.VALID, result);
    }
}
