package com.zerog.neoessentials.bank;

/** One account's balance slot for one currency. */
public record Holding(AccountId account, String currency) {}
