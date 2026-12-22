package net.eidas2sandkasse.trustlist;

import eu.europa.ec.eudi.etsi119602.datamodel.ETSI19602;

/**
 * The ETSI TS 119 602 list profile a validator accepts.
 */
public enum TrustlistType602 {

    PID_PROVIDERS(
            ETSI19602.EU_PID_PROVIDERS_LOTE,
            ETSI19602.EU_PID_PROVIDERS_STATUS_DETERMINATION_APPROACH,
            ETSI19602.EU_PID_PROVIDERS_SVC_TYPE_ISSUANCE,
            ETSI19602.EU_PID_PROVIDERS_SVC_TYPE_REVOCATION),

    WALLET_PROVIDERS(
            ETSI19602.EU_WALLET_PROVIDERS_LOTE,
            ETSI19602.EU_WALLET_PROVIDERS_STATUS_DETERMINATION_APPROACH,
            ETSI19602.EU_WALLET_PROVIDERS_SVC_TYPE_ISSUANCE,
            ETSI19602.EU_WALLET_PROVIDERS_SVC_TYPE_REVOCATION);

    private final String loteType;
    private final String statusDeterminationApproach;
    private final String issuanceServiceType;
    private final String revocationServiceType;

    TrustlistType602(String loteType, String statusDeterminationApproach, String issuanceServiceType, String revocationServiceType) {
        this.loteType = loteType;
        this.statusDeterminationApproach = statusDeterminationApproach;
        this.issuanceServiceType = issuanceServiceType;
        this.revocationServiceType = revocationServiceType;
    }

    public String loteType() {
        return loteType;
    }

    public String statusDeterminationApproach() {
        return statusDeterminationApproach;
    }

    public String issuanceServiceType() {
        return issuanceServiceType;
    }

    public String revocationServiceType() {
        return revocationServiceType;
    }

    public String serviceType(TrustlistService service) {
        return switch (service) {
            case ISSUANCE -> issuanceServiceType;
            case REVOCATION -> revocationServiceType;
        };
    }
}
