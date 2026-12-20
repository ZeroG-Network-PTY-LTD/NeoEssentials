/**
 * The economy as the game sees it: the bank from {@code com.zerog.neoessentials.bank}, opened at
 * server start by {@link com.zerog.neoessentials.money.EconomyLifecycle}, and reached through
 * {@link com.zerog.neoessentials.money.Economy#get()} (null while the economy is off;
 * {@link com.zerog.neoessentials.money.Economy#offReason()} says why).
 *
 * <h2>How a feature charges a player</h2>
 * There is one entry point: {@link com.zerog.neoessentials.money.Economy#pay(com.zerog.neoessentials.bank.Payment)}.
 * {@code charge(...)} and {@code payOut(...)} are short forms for a single move to or from the
 * server account. A trade is always one payment holding every move (price, tax, fee), so it
 * happens completely or not at all. No feature sets a balance.
 * <pre>{@code
 * Economy economy = Economy.get();
 * if (economy == null) { tell the player Economy.offReason(); return; }
 * long price = economy.currency().toUnits(new BigDecimal("12.50"));   // money is counted in units (cents)
 * PaymentResult result = economy.charge(player.getUUID(), price, "kit.buy", player.getUUID().toString(), "Kit starter");
 * }</pre>
 * The reason is a short dotted word for the records ({@code shop.buy}, {@code kit.buy}); {@code by}
 * is who caused it, a player's UUID or a name like {@code console}; the note is free text.
 *
 * <h2>Take money, hand over goods</h2>
 * All on the server thread, in one go, so nothing can change in between:
 * <ol>
 * <li>Check the goods first: the items are there, there is room for them, the stock is left.</li>
 * <li>Make the one payment.</li>
 * <li>Only when the result is {@code Completed}, hand over the goods.</li>
 * </ol>
 * {@code Rejected} means nothing changed: tell the player why. {@code Unconfirmed} means the
 * database stopped answering and the payment may or may not have happened: hand over nothing and
 * refund nothing; the bank sorts it out and writes a notice for the admins. If the goods
 * unexpectedly can't be handed over after a completed payment, pay it back with
 * {@link com.zerog.neoessentials.money.Economy#refund}, giving it the {@code Completed}
 * transaction and a note saying why; never by changing balances. A refund undoes that
 * transaction exactly and other mods can't cancel it, so a player is never left charged for
 * nothing. If the bank refuses it anyway (the money was spent since), write down what is owed
 * with {@link com.zerog.neoessentials.money.Economy#adminNotice}.
 *
 * <h2>Accounts</h2>
 * A player's account opens with the starting balance from {@code bank.json} when they first join
 * ({@link com.zerog.neoessentials.money.Economy#ensureAccount}). Reading a balance never opens one.
 * Payments to or from a player without an account are refused with {@code NO_ACCOUNT}. Where
 * paying someone who never joined makes sense, such as the API or a crate, use
 * {@link com.zerog.neoessentials.money.Economy#grant} or {@code pay(payment, true)}: the account
 * then opens as part of the payment, so a refused payment leaves no new account behind.
 *
 * <h2>Threads</h2>
 * Payments and balance reads are quick and belong on the server thread. Reading history or looking
 * up a transaction reads storage: run it with {@link com.zerog.neoessentials.money.Economy#read}.
 *
 * <h2>bank.json</h2>
 * {@code config/neoessentials/bank.json} is made at the first start from the old
 * {@code economy.json}, which is left as it was. Its fields:
 * <ul>
 * <li>{@code mainCurrency}: the id of the currency used by commands, shops and Vault.</li>
 * <li>{@code currencies}: per currency its {@code id}, {@code symbol}, {@code name},
 * {@code namePlural}, {@code decimals} (0 to 6; can't be changed once money exists),
 * {@code startingBalance}, {@code maximumBalance} and {@code allowNegative}.</li>
 * <li>{@code pay.taxPercent}: the part of a {@code /pay} that goes to the tax account.
 * {@code pay.maximumAmount}: the most one {@code /pay} may send.
 * {@code pay.acceptByDefault}: whether players accept payments before using {@code /paytoggle}.</li>
 * <li>{@code inactiveAccounts.remove} and {@code afterDays}: close the accounts of players who
 * have not joined for that many days, paying what is left back to the server account.</li>
 * </ul>
 * Where the money is stored follows {@code storage.type} in main.json: {@code json} keeps the
 * ledger in {@code neoessentials/bank/ledger}, {@code mysql} in the {@code ne_bank_*} tables.
 * Readable records of every transaction are in {@code neoessentials/bank/records}.
 * Changes are read by {@code /neoe reload}, except a different currency, which needs a restart.
 *
 * <p>Not API: other mods use {@code com.zerog.neoessentials.api.economy}. Their payments come
 * through the same {@code money.api.PaymentGate} as {@code Economy.pay}, so they are refused,
 * cancelled and recorded the same way.
 */
package com.zerog.neoessentials.money;
