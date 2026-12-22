package net.eidas2sandkasse.trustlist;

public enum TrustlistType612 {
    EAA(
            "http://uri.etsi.org/TrstSvc/TrustedList/TSLType/EUgeneric",
            "http://uri.etsi.org/TrstSvc/TrustedList/StatusDetn/EUappropriate",
            "ISSUANCE",
            "REVOCATION"

    );

    private final String tslType;
    private final String statusDeterminationApproach;
    private final String issuanceServiceType;
    private final String revocationServiceType;

    TrustlistType612(String tslType, String statusDeterminationApproach, String issuanceServiceType, String revocationServiceType) {
        this.tslType = tslType;
        this.statusDeterminationApproach = statusDeterminationApproach;
        this.issuanceServiceType = issuanceServiceType;
        this.revocationServiceType = revocationServiceType;
    }

    public String tslType() {
        return tslType;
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
