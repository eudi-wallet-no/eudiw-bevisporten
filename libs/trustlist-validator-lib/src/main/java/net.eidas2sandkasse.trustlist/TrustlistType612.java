package net.eidas2sandkasse.trustlist;

public enum TrustlistType612 {
    EAA(
            "http://uri.etsi.org/TrstSvc/TrustedList/TSLType/EUgeneric",
            "http://uri.etsi.org/TrstSvc/TrustedList/StatusDetn/EUappropriate"
    );

    private final String tslType;
    private final String statusDeterminationApproach;

    TrustlistType612(String tslType, String statusDeterminationApproach) {
        this.tslType = tslType;
        this.statusDeterminationApproach = statusDeterminationApproach;
    }

    public String tslType() {
        return tslType;
    }

    public String statusDeterminationApproach() {
        return statusDeterminationApproach;
    }
}
