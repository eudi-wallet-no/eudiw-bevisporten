package no.idporten.eudiw.issuer.openid4vci;

import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import no.idporten.eudiw.issuer.authoritativesources.JUnitClaimsSource;
import no.idporten.eudiw.issuer.claimssource.ClaimsSource;
import no.idporten.eudiw.issuer.claimssource.ClaimsSourceService;
import no.idporten.eudiw.issuer.claimssource.CredentialIssueContext;
import no.idporten.eudiw.issuer.config.CredentialIssuerTenant;
import no.idporten.eudiw.issuer.credentials.CredentialCreateService;
import no.idporten.eudiw.issuer.credentials.configurations.CredentialIssuerContext;
import no.idporten.eudiw.issuer.credentials.configurations.ExtendedCredentialConfiguration;
import no.idporten.eudiw.issuer.credentials.formats.CredentialFormat;
import no.idporten.eudiw.issuer.credentials.status.persistence.CredentialIssuanceTransactionDao;
import no.idporten.eudiw.issuer.credentials.types.Claim;
import no.idporten.eudiw.issuer.credentials.types.StringValue;
import no.idporten.eudiw.issuer.issuance.authz.SubjectCredentialTransactionDao;
import no.idporten.eudiw.issuer.issuance.preauth.IssuanceTransactionId;
import no.idporten.eudiw.issuer.issuance.status.CredentialIssuanceStatusService;
import no.idporten.eudiw.issuer.logging.audit.AuditService;
import no.idporten.eudiw.issuer.metrics.MetricService;
import no.idporten.eudiw.issuer.oauth2.AccessTokenCredentialValidationContext;
import no.idporten.eudiw.issuer.oauth2.AccessTokenValidationService;
import no.idporten.eudiw.issuer.openid4vci.notification.NotificationId;
import no.idporten.eudiw.issuer.openid4vci.proofs.ProofService;
import no.idporten.eudiw.issuer.openid4vci.proofs.BindingKeys;
import no.idporten.eudiw.issuer.openid4vci.protocol.Credential;
import no.idporten.eudiw.issuer.openid4vci.protocol.CredentialRequest;
import no.idporten.eudiw.issuer.openid4vci.protocol.CredentialResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.net.URI;
import java.util.List;

import static no.idporten.eudiw.issuer.TestData.bindingKeys;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@DisplayName("When issuing credentials")
@ExtendWith(MockitoExtension.class)
public class CredentialIssuerServiceTest {

    @Mock
    private ClaimsSourceService claimsSourceService;

    @Mock
    private AccessTokenValidationService accessTokenValidationService;

    @Mock
    private ProofService proofService;

    @Mock
    private CredentialIssuanceStatusService credentialIssuanceStatusService;

    @Mock
    private CredentialCreateService credentialCreateService;

    @Mock
    private CredentialIssuanceTransactionDao credentialIssuanceTransactionDao;

    @Mock
    private SubjectCredentialTransactionDao subjectCredentialTransactionDao;

    @Mock
    private AuditService auditService;

    @Mock
    private MetricService metricService;

    @InjectMocks
    private CredentialIssuerService credentialIssuerService;

    @Captor
    private ArgumentCaptor<AccessTokenCredentialValidationContext> accessTokenCredentialValidationContextCaptor;

    @Captor
    private ArgumentCaptor<CredentialIssueContext> credentialIssueContextCaptor;

    @DisplayName("When issuing credentials")
    @Nested
    class IssueTests {

        @Captor
        private ArgumentCaptor<CredentialIssueContext> credentialIssueContextCaptor;

        @DisplayName("then a valid credential request with access_token from valid authorization with valid scope will invoke the correct claims source")
        @Test
        void testInvokeClaimsSource() {
            String transactionId = "111";
            JWTClaimsSet jwtClaimsSet = new JWTClaimsSet.Builder()
                    .issuer("https://junit.idporten.no")
                    .claim("scope", "openid profile foo:bar")
                    .claim("tx_id", transactionId)
                    .build();
            PlainJWT accessToken = new PlainJWT(jwtClaimsSet);
            CredentialRequest credentialRequest = CredentialRequest.builder().credentialConfigurationId("cid").build();
            ClaimsSource claimsSource = mock(JUnitClaimsSource.class);
            ExtendedCredentialConfiguration credentialConfiguration = ExtendedCredentialConfiguration.builder()
                    .scope("foo:bar")
                    .format(CredentialFormat.SD_JWT_VC)
                    .credentialType("foodoc")
                    .credentialIssuerContext(CredentialIssuerContext.builder()
                            .authorizationServer("junit")
                            .credentialDataSourceUri(URI.create("class://" + claimsSource.getClass().getName()))
                            .build())
                    .build();
            CredentialIssuerTenant credentialIssuerTenant = spy(CredentialIssuerTenant.builder().credentialIssuer(URI.create("https://junit.idporten.no")).build());
            doReturn(credentialConfiguration).when(credentialIssuerTenant).findCredentialConfiguration(eq("cid"));

            List<Claim> claims = List.of(Claim.builder().path("n1").path("p1").value(new StringValue("v1")).build());
            when(claimsSource.issueClaims(credentialIssueContextCaptor.capture())).thenReturn(claims);
            when(claimsSourceService.findClaimsSource(any(URI.class))).thenReturn(claimsSource);
            BindingKeys bindingKeys = bindingKeys();
            when(proofService.validateProofs(any(), any(), any())).thenReturn(bindingKeys);
            when(credentialCreateService.createCredentials(any(), anyList()))
                    .thenReturn(List.of(Credential.builder().credential("{credential-with-n1-p1-v1}").build()));
            IssuanceTransactionId issuanceTransactionId = new IssuanceTransactionId(transactionId);
            when(credentialIssuanceStatusService.credentialIssued(eq("cid"), eq(issuanceTransactionId))).thenReturn(new NotificationId("nid"));
            CredentialResponse credentialResponse = credentialIssuerService.issueCredentials(credentialIssuerTenant, credentialRequest, accessToken);
            List<Credential> credentials = credentialResponse.getCredentials();
            assertAll(
                    () -> assertEquals(accessToken, credentialIssueContextCaptor.getValue().accessToken()),
                    () -> assertSame(bindingKeys, credentialIssueContextCaptor.getValue().bindingKeys()),
                    () -> assertEquals(1, credentials.size()),
                    () -> assertTrue(credentials.getFirst().getCredential().contains("n1")),
                    () -> assertTrue(credentials.getFirst().getCredential().contains("p1")),
                    () -> assertTrue(credentials.getFirst().getCredential().contains("v1")),
                    () -> assertEquals("nid", credentialResponse.getNotificationId().getValue())
            );
            verify(accessTokenValidationService).validateAccessTokenForCredentialConfiguration(eq(accessToken), accessTokenCredentialValidationContextCaptor.capture());
            assertAll(
                    () -> assertEquals("junit", accessTokenCredentialValidationContextCaptor.getValue().authorizationServer()),
                    () -> assertEquals("foo:bar", accessTokenCredentialValidationContextCaptor.getValue().scope())
            );
            verify(proofService).validateProofs(eq(credentialIssuerTenant), eq(credentialConfiguration), any());
            verify(credentialIssuanceStatusService).credentialIssued(eq("cid"), any(IssuanceTransactionId.class));
            verify(auditService).logReceiveCredentialRequest(credentialIssuerTenant.getCredentialIssuer().toString(), credentialRequest, accessToken);
            verify(auditService).logIssueCredentials(credentialIssueContextCaptor.capture(),  eq(issuanceTransactionId), eq(1), eq(new NotificationId("nid")));
            assertAll(
                    () -> assertEquals("junit", credentialIssueContextCaptor.getValue().credentialConfiguration().getCredentialIssuerContext().getAuthorizationServer()),
                    () -> assertEquals("foo:bar", credentialIssueContextCaptor.getValue().credentialConfiguration().getScope()),
                    () -> assertEquals(accessToken, credentialIssueContextCaptor.getValue().accessToken())
            );
        }

        @DisplayName("then authorization code flow starts transaction before credentials are created")
        @Test
        void testAuthorizationCodeFlowStartsTransactionBeforeCredentialCreation() {
            JWTClaimsSet jwtClaimsSet = new JWTClaimsSet.Builder()
                    .issuer("https://junit.idporten.no")
                    .claim("scope", "openid profile foo:bar")
                    .subject("12345678901")
                    .build();
            PlainJWT accessToken = new PlainJWT(jwtClaimsSet);
            CredentialRequest credentialRequest = CredentialRequest.builder().credentialConfigurationId("cid").build();
            ClaimsSource claimsSource = mock(JUnitClaimsSource.class);
            ExtendedCredentialConfiguration credentialConfiguration = ExtendedCredentialConfiguration.builder()
                    .scope("foo:bar")
                    .format(CredentialFormat.SD_JWT_VC)
                    .credentialType("foodoc")
                    .credentialIssuerContext(CredentialIssuerContext.builder()
                            .authorizationServer("junit")
                            .credentialDataSourceUri(URI.create("class://" + claimsSource.getClass().getName()))
                            .build())
                    .build();
            CredentialIssuerTenant credentialIssuerTenant = spy(CredentialIssuerTenant.builder().credentialIssuer(URI.create("https://junit.idporten.no")).build());
            doReturn(credentialConfiguration).when(credentialIssuerTenant).findCredentialConfiguration(eq("cid"));

            when(claimsSource.issueClaims(any())).thenReturn(List.of(Claim.builder().path("n1").value(new StringValue("v1")).build()));
            when(claimsSourceService.findClaimsSource(any(URI.class))).thenReturn(claimsSource);
            when(proofService.validateProofs(any(), any(), any())).thenReturn(bindingKeys());
            when(credentialCreateService.createCredentials(any(), anyList()))
                    .thenReturn(List.of(Credential.builder().credential("{credential}").build()));
            when(credentialIssuanceStatusService.credentialIssued(eq("cid"), any(IssuanceTransactionId.class)))
                    .thenReturn(new NotificationId("nid"));

            credentialIssuerService.issueCredentials(credentialIssuerTenant, credentialRequest, accessToken);

            InOrder inOrder = inOrder(credentialIssuanceTransactionDao, credentialCreateService);
            inOrder.verify(credentialIssuanceTransactionDao).insertTransaction(anyString(), eq("cid"), isNull(), anyLong());
            inOrder.verify(credentialCreateService).createCredentials(any(), anyList());
            verify(subjectCredentialTransactionDao).insertSubjectCredentialTransaction(eq("12345678901"), anyString(), anyLong());
            verify(credentialIssuanceStatusService).credentialIssued(eq("cid"), any(IssuanceTransactionId.class));
        }

    }

}
