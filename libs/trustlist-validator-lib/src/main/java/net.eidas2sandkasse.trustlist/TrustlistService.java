package net.eidas2sandkasse.trustlist;

/**
 * The service in the list whose certificates are used as trust anchors.
 */
public enum TrustlistService {
    /** Signers of issued PIDs or wallet unit/instance attestations, etc. */
    ISSUANCE,
    /** Signers of revocation information, e.g. token status lists. */
    REVOCATION
}
