package com.claimsplatform.shared;

/**
 * The APAC markets the platform serves.
 *
 * <p>Each market reports in its own currency. Amounts are stored and aggregated
 * per market and are never converted: cross-market FX is an explicit non-goal of
 * this build (see {@code docs/architecture-plan.md}, §8). Holding the currency on
 * the market means the gap is visible in the model rather than hidden by a single
 * implied currency.
 */
public enum Market {

    AU("AUD"),
    NZ("NZD"),
    SG("SGD"),
    MY("MYR"),
    HK("HKD"),
    TH("THB");

    private final String currencyCode;

    Market(String currencyCode) {
        this.currencyCode = currencyCode;
    }

    public String currencyCode() {
        return currencyCode;
    }
}
