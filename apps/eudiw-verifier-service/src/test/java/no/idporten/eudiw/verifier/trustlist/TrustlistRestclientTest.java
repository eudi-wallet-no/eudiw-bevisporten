package no.idporten.eudiw.verifier.trustlist;

import net.eidas2sandkasse.trustlist.TrustlistValidator;
import no.idporten.eudiw.verifier.testdata.TrustlistTestdata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.URI;

import static no.idporten.eudiw.verifier.testdata.TrustlistTestdata.getJsonTrustlist;
import static no.idporten.eudiw.verifier.testdata.TrustlistTestdata.getXmlTrustlist;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@SpringBootTest
@ActiveProfiles("junit")
@DisplayName("When using trustlist REST client")
public class TrustlistRestclientTest {

    @Autowired
    private TrustlistsProperties trustlistProperties;

    @MockitoBean
    TrustlistValidator trustlistValidator;

    private @Qualifier("trustlist") RestClient restClientXml;
    private MockRestServiceServer mockServerXml;

    public static final String TRUSTLIST_MEDIA_TYPE_XML = "application/vnd.etsi.tsl+xml";

    @BeforeEach
    void setUp() {
        // Both XML and JSON
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(trustlistProperties.connectTimeout());
        factory.setReadTimeout(trustlistProperties.readTimeout());

        // Only XML
        RestClient.Builder builder = RestClient.builder()
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.ACCEPT, TRUSTLIST_MEDIA_TYPE_XML);

        mockServerXml = MockRestServiceServer.bindTo(builder).build();
        restClientXml = builder.build();
    }

    @Test
    @DisplayName("and requesting a trustlist XML then request should include trustlist+xml accept header and response should be parsed successfully")
    void restClientShouldIncludeTrustlistXmlAcceptHeader() {

        URI xmlTrustlist = trustlistProperties.getAttestationTrustlists().getFirst().uri();
        mockServerXml.expect(requestTo(xmlTrustlist))
                .andExpect(header(HttpHeaders.ACCEPT, TRUSTLIST_MEDIA_TYPE_XML))
                .andRespond(withSuccess(getXmlTrustlist(),
                        new MediaType("application", "vnd.etsi.tsl+xml", java.nio.charset.StandardCharsets.UTF_8)));

        String response = restClientXml.get()
                .uri(xmlTrustlist)
                .retrieve()
                .body(String.class);

        assertNotNull(response);
        assertEquals(getXmlTrustlist(), response);

        mockServerXml.verify();
    }
}
