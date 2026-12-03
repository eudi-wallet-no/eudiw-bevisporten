package no.idporten.eudiw.verifier.trustlist;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.Valid;
import net.eidas2sandkasse.trustlist.TrustlistType;
import no.idporten.eudiw.verifier.ErrorCode;
import no.idporten.eudiw.verifier.VerificationException;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@Validated
@ConfigurationProperties("trustlists")
public record TrustlistsProperties(
        @DefaultValue("3s") Duration readTimeout,
        @DefaultValue("3s") Duration connectTimeout,
        Map<@NotBlank String, @Valid @NotNull TrustlistEntry> namedTrustlists,
        List<@NotBlank String> pid,
        List<@NotBlank String> attestations
) {

    public TrustlistsProperties {
        namedTrustlists = namedTrustlists == null ? Map.of() : Map.copyOf(namedTrustlists);
        pid = pid == null ? List.of() : List.copyOf(pid);
        attestations = attestations == null ? List.of() : List.copyOf(attestations);
        for (String name : pid) {
            TrustlistEntry entry = requiredEntry(namedTrustlists, name);
            if (entry.format() == TrustlistFormat.ETSI_612_XML
                    || (entry.validator() != null && entry.validator().listType() != TrustlistType.PID_PROVIDERS)) {
                throw new IllegalArgumentException("Invalid PID trustlist: " + name);
            }
        }
        for (String name : attestations) {
            if (requiredEntry(namedTrustlists, name).format() != TrustlistFormat.ETSI_612_XML) {
                throw new IllegalArgumentException("Invalid attestation trustlist: " + name);
            }
        }
    }

    /**
     * Trustlists for PID credentials, in configured priority order. These are always ETSI TS 119 602
     * lists, delivered either as XML or as JSON in a JWS/JWT.
     */
    public List<TrustlistReference> getPidTrustlists() {
        return resolveTrustlists(pid);
    }

    /**
     * Trustlists for non-PID attestations, in configured priority order. These are always
     * ETSI TS 119 612 lists, which are always XML.
     */
    public List<TrustlistReference> getAttestationTrustlists() {
        return resolveTrustlists(attestations);
    }

    private List<TrustlistReference> resolveTrustlists(List<String> names) {
        return names.stream()
                .map(name -> {
                    TrustlistEntry entry = requiredEntry(namedTrustlists, name);
                    return new TrustlistReference(name, entry.listUri(), entry.format());
                })
                .toList();
    }

    private static TrustlistEntry requiredEntry(Map<String, TrustlistEntry> entries, String name) {
        TrustlistEntry entry = entries.get(name);
        if (entry == null) {
            throw new VerificationException(ErrorCode.INVALID_REQUEST, "Unknown trustlist: " + name);
        }
        return entry;
    }
}
