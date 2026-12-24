package com.zerog.neoessentials.bank;

/**
 * Balance limits, in units. Asked on every payment, so limits can depend on rank or a config
 * reload. A limit only stops a payment that moves the balance further past it: lowering the maximum
 * never traps the money someone already has.
 */
public interface AccountRules {
    long minimum(AccountId account, String currency);
    long maximum(AccountId account, String currency);

    static AccountRules between(long minimum, long maximum) {
        return new AccountRules() {
            @Override public long minimum(AccountId account, String currency) { return minimum; }
            @Override public long maximum(AccountId account, String currency) { return maximum; }
        };
    }
}
