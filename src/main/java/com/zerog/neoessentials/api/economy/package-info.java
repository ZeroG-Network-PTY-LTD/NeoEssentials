/**
 * The NeoEssentials economy for other mods: balances, payments that are recorded like every other
 * payment, events before and after money moves, and ways to add item prices, crate rewards and
 * shop economies.
 * Start at {@link com.zerog.neoessentials.api.economy.NeoEssentialsEconomy#api()}. The developer
 * guide is in {@code docs/developers/} of the NeoEssentials repository.
 *
 * <h2>Depending on it</h2>
 * Compile against the API jar {@code com.zerog.neoessentials:neoessentials-api} (its own version,
 * see {@link com.zerog.neoessentials.api.economy.NeoEssentialsEconomy#API_VERSION}) as
 * {@code compileOnly}; the classes come with the NeoEssentials mod jar at run time. Declare the
 * dependency as optional so your mod also loads without NeoEssentials:
 * <pre>{@code
 * [[dependencies.mymod]]
 *     modId = "neoessentials"
 *     type = "optional"
 *     versionRange = "[1.0.9,)"
 *     ordering = "AFTER"
 *     side = "BOTH"
 * }</pre>
 * Keep every use of this package in one class of your own and only touch that class after
 * checking that the API is there. {@code ModList.get().isLoaded("neoessentials")} alone is not
 * enough: NeoEssentials builds from before this API match that version range too and don't have
 * it. Check the class as well, from a class that never names an API type:
 * <pre>{@code
 * static boolean apiInstalled() {
 *     if (!ModList.get().isLoaded("neoessentials")) return false;
 *     try {
 *         Class.forName("com.zerog.neoessentials.api.economy.NeoEssentialsEconomy", false,
 *             MyMod.class.getClassLoader());
 *         return true;
 *     } catch (ClassNotFoundException e) {
 *         return false;
 *     }
 * }
 * }</pre>
 * Check {@link com.zerog.neoessentials.api.economy.NeoEssentialsEconomy#isAtLeast(int, int)} before
 * using anything added after 1.0.
 *
 * <h2>Paying</h2>
 * <pre>{@code
 * EconomyApi economy = NeoEssentialsEconomy.api();
 * PaymentReason reward = PaymentReason.of("mymod", "quest.reward");
 * PaymentResult result = economy.payNow(PaymentRequest.give(reward, player.getUUID(), new BigDecimal("25")));
 * switch (result) {
 *     case PaymentResult.Completed done -> giveTheQuestItem();
 *     case PaymentResult.Refused no -> player.sendSystemMessage(Component.literal(no.message()));
 *     case PaymentResult.Unconfirmed unsure -> { } // the bank sorts it out; hand over nothing yet
 *     default -> { }                               // a kind of result added in a later version
 * }
 * }</pre>
 * Every payment is one bank transaction: all its moves happen or none do. Its reason, with your
 * mod id as namespace, shows in the transaction records and gets a folder of its own there
 * ({@code reasons/mod-mymod/}). Amounts are never rounded: more decimals than the currency has is
 * refused. Payments never set a balance.
 *
 * <h2>Events</h2>
 * All on {@code NeoForge.EVENT_BUS}, all on the server thread.
 * <ul>
 * <li>{@link com.zerog.neoessentials.api.economy.event.PaymentAttemptEvent}: before every payment,
 * {@code /bank undo} and payments through Vault and the old APIs included; cancel it and nothing
 * changes.</li>
 * <li>{@link com.zerog.neoessentials.api.economy.event.AccountOpeningEvent}: before a player's
 * account opens; cancel it and the player stays without one.</li>
 * <li>{@link com.zerog.neoessentials.api.economy.event.TransactionCommittedEvent}: after every
 * transaction, once, in the ledger's order, also those of other servers on a shared database. It
 * can't undo anything; pay the other way to make up for something.</li>
 * <li>{@link com.zerog.neoessentials.api.economy.event.EconomyStateEvent}: the economy started or
 * is stopping.</li>
 * <li>{@link com.zerog.neoessentials.api.economy.shop.ShopTradeEvent},
 * {@link com.zerog.neoessentials.api.economy.auction.AuctionEvent},
 * {@link com.zerog.neoessentials.api.economy.crate.CrateEvent} and
 * {@link com.zerog.neoessentials.api.economy.sell.SellEvent}: the trades behind the payments,
 * with the items. The {@code Pre}, {@code Listing}, {@code Buying}, {@code Cancelling} and
 * {@code Open} events can be cancelled; the others tell what happened.</li>
 * <li>{@link com.zerog.neoessentials.api.economy.event.RegisterEconomyExtensionsEvent}: once per
 * server start, to register item price sources, crate reward types and shop economies.</li>
 * </ul>
 *
 * <h2>From the old API</h2>
 * The old classes keep working and are deprecated:
 * <table class="striped">
 * <caption>Old and new</caption>
 * <thead><tr><th>Old</th><th>New</th></tr></thead>
 * <tbody>
 * <tr><td>{@code EconomyAPI.getBalance(uuid)}, {@code EconomyService.getBalance}</td><td>{@code api().balance(uuid)}</td></tr>
 * <tr><td>{@code EconomyAPI.deposit}, {@code EconomyService.deposit}</td><td>{@code payNow(PaymentRequest.give(...))}</td></tr>
 * <tr><td>{@code EconomyAPI.withdraw}, {@code EconomyService.withdraw}</td><td>{@code payNow(PaymentRequest.charge(...))}</td></tr>
 * <tr><td>{@code EconomyAPI.payPlayer}</td><td>{@code payNow(PaymentRequest.transfer(...))}, or the builder with a move to {@code AccountRef.tax()} for a tax</td></tr>
 * <tr><td>{@code EconomyAPI.getTransactionHistory}</td><td>{@code history(uuid, limit)}</td></tr>
 * <tr><td>{@code EconomyAPI.setBalance}, {@code EconomyService.setBalance}, {@code resetBalance}, {@code deleteAccount}</td><td>none: features don't set balances</td></tr>
 * <tr><td>{@code EconomyDepositEvent}, {@code EconomyWithdrawEvent}</td><td>{@code PaymentAttemptEvent}</td></tr>
 * <tr><td>{@code EconomyTransactionEvent}</td><td>{@code TransactionCommittedEvent} with reason {@code neoessentials:pay}</td></tr>
 * <tr><td>{@code ShopTransactionEvent}</td><td>{@code ShopTradeEvent.Post}</td></tr>
 * </tbody>
 * </table>
 * The Vault-style API ({@code vault-api}) is not affected. The old shop economy slot
 * ({@code shop.api.ShopEconomyRegistry}) keeps working; register a
 * {@link com.zerog.neoessentials.api.economy.shop.ShopEconomy} instead.
 *
 * <p>{@link com.zerog.neoessentials.api.economy.EconomyService} lives in this package for
 * historical reasons and is in the jar, but is not part of this API.
 */
package com.zerog.neoessentials.api.economy;
