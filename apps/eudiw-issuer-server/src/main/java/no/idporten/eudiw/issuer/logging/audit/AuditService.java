package no.idporten.eudiw.issuer.logging.audit;

import com.nimbusds.jose.util.Base64;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jose.util.X509CertUtils;
import com.nimbusds.jwt.JWT;
import com.nimbusds.oauth2.sdk.id.Identifier;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import net.minidev.json.JSONArray;
import net.minidev.json.JSONObject;
import no.idporten.eudiw.issuer.IssuerServerException;
import no.idporten.eudiw.issuer.ErrorCode;
import no.idporten.eudiw.issuer.claimssource.CredentialIssueContext;
import no.idporten.eudiw.issuer.context.CredentialRevokeContext;
import no.idporten.eudiw.issuer.credentials.status.integration.StatusEntry;
import no.idporten.eudiw.issuer.issuance.preauth.IssuanceTransactionId;
import no.idporten.eudiw.issuer.jwt.JwtClaims;
import no.idporten.eudiw.issuer.openid4vci.proofs.AttestationStatus;
import no.idporten.eudiw.issuer.openid4vci.proofs.AttestedKeys;
import no.idporten.eudiw.issuer.openid4vci.proofs.BindingKeys;
import no.idporten.eudiw.issuer.openid4vci.proofs.KeyAttestation;
import no.idporten.eudiw.issuer.openid4vci.notification.NotificationId;
import no.idporten.eudiw.issuer.openid4vci.protocol.CredentialRequest;
import no.idporten.eudiw.issuer.openid4vci.protocol.Proofs;

import no.idporten.logging.audit.AuditEntry;
import no.idporten.logging.audit.AuditLogger;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class AuditService {

    // Attributes for audit logging
    protected static final String CREDENTIAL_CONFIGURATION_ID = "credential_configuration_id";
    protected static final String ACCESS_TOKEN = "access_token";
    protected static final String CREDENTIAL_ISSUER = "credential_issuer";
    protected static final String AUTHORIZATION_SERVER = "authorization_server";
    protected static final String ISSUANCE_TRANSACTION_ID = "issuance_transaction_id";
    protected static final String NOTIFICATION_ID = "notification_id";
    protected static final String FORMAT = "format";
    protected static final String STATUS = "status";
    protected static final String INSTANCES = "instances";
    protected static final String SUBJECT = "subject";
    protected static final String TOKEN_STATUS_LIST = "token_status_list";
    protected static final String KEY_ATTESTATIONS = "key_attestations";
    protected static final String PROOFS_JWT = "proofs_jwt";
    protected static final String PROOFS_ATTESTATION = "proofs_attestation";

    @Qualifier("auditLogger")
    private final AuditLogger auditLogger;


    public AuditService(AuditLogger auditLogger) {
        this.auditLogger = auditLogger;
    }

    public void logStartCredentialIssuanceTransaction(@NotEmpty String credentialIssuer, @NotEmpty String credentialConfigurationId, IssuanceTransactionId issuanceTransactionId, @NotNull JWT accessToken) {
        auditLogger.log(AuditEntry.builder()
                .auditId(AuditID.START_CREDENTIAL_ISSUANCE.auditIdentifier())
                .logNullAttributes(false)
                .attribute(CREDENTIAL_CONFIGURATION_ID, credentialConfigurationId)
                .attribute(CREDENTIAL_ISSUER, credentialIssuer)
                .attribute(ISSUANCE_TRANSACTION_ID, identifierValue(issuanceTransactionId))
                .attribute(ACCESS_TOKEN, maskJWT(accessToken))
                .build());
    }

    public void logCreateCredentialOffer(@NotEmpty String credentialIssuer, @NotEmpty List<String> credentialConfigurationId) {
        auditLogger.log(AuditEntry.builder()
                .auditId(AuditID.CREATE_CREDENTIAL_OFFER.auditIdentifier())
                .logNullAttributes(false)
                .attribute(CREDENTIAL_CONFIGURATION_ID, credentialConfigurationId)
                .attribute(CREDENTIAL_ISSUER, credentialIssuer)
                .build());
    }

    public void logReceiveCredentialRequest(String credentialIssuer, CredentialRequest credentialRequest, JWT accessToken) {
        Proofs proofs = credentialRequest.getProofs();
        auditLogger.log(AuditEntry.builder()
                .auditId(AuditID.RECEIVE_CREDENTIAL_REQUEST.auditIdentifier())
                .logNullAttributes(false)
                .attribute(CREDENTIAL_ISSUER, credentialIssuer)
                .attribute(CREDENTIAL_CONFIGURATION_ID, credentialRequest.getCredentialConfigurationId())
                .attribute(PROOFS_JWT, proofs == null ? null : proofs.getJwt())
                .attribute(PROOFS_ATTESTATION, proofs == null ? null : proofs.getAttestation())
                .attribute(ACCESS_TOKEN, maskJWT(accessToken))
                .build());
    }

    public void logIssueCredentials(CredentialIssueContext context, IssuanceTransactionId issuanceTransactionId, int instances, NotificationId notificationId) {
        auditLogger.log(AuditEntry.builder()
                .auditId(AuditID.ISSUE_CREDENTIAL.auditIdentifier())
                .logNullAttributes(false)
                .attribute(SUBJECT, context.personIdentifier())
                .attribute(CREDENTIAL_CONFIGURATION_ID, context.credentialConfiguration().getCredentialConfigurationId())
                .attribute(AUTHORIZATION_SERVER, context.credentialConfiguration().getCredentialIssuerContext().getAuthorizationServer())
                .attribute(FORMAT, context.credentialConfiguration().getFormat().formatIdentifier())
                .attribute(INSTANCES, instances)
                .attribute(NOTIFICATION_ID, identifierValue(notificationId))
                .attribute(ACCESS_TOKEN, maskJWT(context.accessToken()))
                .attribute(ISSUANCE_TRANSACTION_ID, identifierValue(issuanceTransactionId))
                .attribute(KEY_ATTESTATIONS, compactKeyAttestations(context.bindingKeys()))
                .build());
    }

    /**
     * Summary of each distinct key attestation, without the attested keys.
     */
    private JSONArray compactKeyAttestations(BindingKeys bindingKeys) {
        if (bindingKeys == null) {
            return null;
        }
        Map<String, KeyAttestation> distinctKeyAttestations = new LinkedHashMap<>();
        bindingKeys.keys().stream()
                .filter(AttestedKeys::isAttested)
                .map(AttestedKeys::keyAttestation)
                .forEach(keyAttestation -> distinctKeyAttestations.putIfAbsent(keyAttestation.jwt().serialize(), keyAttestation));
        if (distinctKeyAttestations.isEmpty()) {
            return null;
        }
        JSONArray compact = new JSONArray();
        distinctKeyAttestations.values().forEach(keyAttestation -> compact.add(compactKeyAttestation(keyAttestation)));
        return compact;
    }

    private JSONObject compactKeyAttestation(KeyAttestation keyAttestation) {
        JSONObject compact = new JSONObject();
        compact.put("key_storage", keyAttestation.keyStorage());
        compact.put("user_authentication", keyAttestation.userAuthentication());
        if (keyAttestation.certification() != null) {
            compact.put("certification", keyAttestation.certification().toString());
        }
        AttestationStatus keyStorageStatus = keyAttestation.keyStorageStatus();
        if (keyStorageStatus != null && keyStorageStatus.statusList() != null) {
            JSONObject statusList = new JSONObject();
            statusList.put("uri", keyStorageStatus.statusList().uri().toString());
            statusList.put("idx", keyStorageStatus.statusList().index());
            compact.put("status_list", statusList);
        }
        compact.put("attested_keys", attestedKeysCount(keyAttestation));
        X509Certificate certificate = leafCertificate(keyAttestation);
        if (certificate != null) {
            compact.put("x5c_subject", certificate.getSubjectX500Principal().getName());
            compact.put("x5c_issuer", certificate.getIssuerX500Principal().getName());
        }
        return compact;
    }

    private static int attestedKeysCount(KeyAttestation keyAttestation) {
        List<Object> attestedKeys = JwtClaims.getListClaim(JwtClaims.claimsSet(keyAttestation.jwt()), "attested_keys")
                .orElse(List.of());
        return attestedKeys.size();
    }

    private static X509Certificate leafCertificate(KeyAttestation keyAttestation) {
        List<Base64> chain = keyAttestation.jwt().getHeader().getX509CertChain();
        return chain == null || chain.isEmpty() ? null : X509CertUtils.parse(chain.getFirst().decode());
    }

    public void logIssueCredentialStatus(CredentialIssueContext context, List<StatusEntry> statusEntries) {
        auditLogger.log(AuditEntry.builder()
                .auditId(AuditID.ISSUE_CREDENTIAL_STATUS.auditIdentifier())
                .logNullAttributes(false)
                .attribute(CREDENTIAL_CONFIGURATION_ID, context.credentialConfiguration().getCredentialConfigurationId())
                .attribute(TOKEN_STATUS_LIST, compactTokenStatusList(statusEntries, null))
                .build());
    }

    public void logRevokeCredential(CredentialRevokeContext context, List<StatusEntry> statusEntries, String status) {
        auditLogger.log(AuditEntry.builder()
                .auditId(AuditID.REVOKE_CREDENTIAL.auditIdentifier())
                .logNullAttributes(false)
                .attribute(CREDENTIAL_CONFIGURATION_ID, context.credentialConfiguration().getCredentialConfigurationId())
                .attribute(ISSUANCE_TRANSACTION_ID, identifierValue(context.transactionId()))
                .attribute(ACCESS_TOKEN, maskJWT(context.accessToken()))
                .attribute(TOKEN_STATUS_LIST, compactTokenStatusList(statusEntries, status))
                .build());
    }

    private JSONObject compactTokenStatusList(List<StatusEntry> entries, String status) {
        JSONArray compactEntries = new JSONArray();
        Map<String, List<Integer>> groupedIndexes = new LinkedHashMap<>();
        entries.forEach(entry -> {
            groupedIndexes
                    .computeIfAbsent(entry.uri().toString(), ignored -> new ArrayList<>())
                    .add(entry.idx());
        });
        groupedIndexes.forEach((uri, indexes) -> {
            JSONObject compactEntry = new JSONObject();
            JSONArray indexArray = new JSONArray();
            indexArray.addAll(indexes);
            compactEntry.put("uri", uri);
            compactEntry.put("indexes", indexArray);
            compactEntry.put("count", indexes.size());
            compactEntries.add(compactEntry);
        });

        JSONObject compact = new JSONObject();
        compact.put("entries", compactEntries);
        compact.put("count", entries.size());
        if (StringUtils.hasText(status)) {
            compact.put("status", status);
        }
        return compact;
    }

    public void logWalletStatusUpdate(String credentialConfigurationId, IssuanceTransactionId issuanceTransactionId, NotificationId notificationId, String status) {
        auditLogger.log(AuditEntry.builder()
                .auditId(AuditID.WALLET_UPDATED_STATUS.auditIdentifier())
                .logNullAttributes(false)
                .attribute(CREDENTIAL_CONFIGURATION_ID, credentialConfigurationId)
                .attribute(ISSUANCE_TRANSACTION_ID, identifierValue(issuanceTransactionId))
                .attribute(NOTIFICATION_ID, identifierValue(notificationId))
                .attribute(STATUS, status)
                .build());
    }

    protected static String identifierValue(Identifier identifier) {
        return identifier != null ? identifier.getValue() : null;
    }

    protected static String maskJWT(JWT accessToken) {
        if (accessToken == null || accessToken.getParsedParts() == null || accessToken.getParsedParts().length < 2) {
            throw new IssuerServerException(ErrorCode.INVALID_CREDENTIAL_REQUEST,"Invalid token");
        }
        Base64URL[] parsedParts = accessToken.getParsedParts();
        return "%s.%s.".formatted(parsedParts[0].toString(), parsedParts[1].toString());
    }

}
