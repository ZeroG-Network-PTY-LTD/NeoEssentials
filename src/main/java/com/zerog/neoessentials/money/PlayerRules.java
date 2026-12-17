package com.zerog.neoessentials.money;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.api.permissions.PermissionAPI;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.AccountRules;
import com.zerog.neoessentials.bank.BankSettings;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.config.ConfigManager;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/**
 * Per-player limits and rates: {@code bank.json} values, raised or lowered per player by
 * permission nodes and LuckPerms meta, the same nodes and keys the old economy read:
 *
 * <ul>
 *   <li>{@code neoessentials.economy.maxbalance.<500000|1000000|5000000|10000000|50000000|100000000>}
 *       or meta {@code neoessentials.max-balance}: a higher maximum balance (the highest wins)
 *   <li>{@code neoessentials.economy.paylimit.<25000|50000|100000|500000|1000000>} or meta
 *       {@code neoessentials.pay-limit}: a higher {@code /pay} limit (the highest wins)
 *   <li>{@code neoessentials.economy.taxexempt}, meta {@code neoessentials.tax-exempt true} or
 *       {@code neoessentials.tax-rate 0}: no pay tax; meta {@code neoessentials.tax-rate}: own rate
 *   <li>{@code neoessentials.economy.sellmultiplier.<125|150|175|200|250|300>} or meta
 *       {@code neoessentials.sell-multiplier}: a higher {@code /sell} multiplier (the highest wins)
 * </ul>
 *
 * The bank asks {@link #maximum} during payments, from any thread; permission checks are thread safe.
 */
final class PlayerRules implements AccountRules {
    private static final Logger LOGGER = LoggerFactory.getLogger(PlayerRules.class);
    private static final long[] MAX_BALANCE_TIERS = {100_000_000L, 50_000_000L, 10_000_000L, 5_000_000L, 1_000_000L, 500_000L};
    private static final long[] PAY_LIMIT_TIERS = {1_000_000L, 500_000L, 100_000L, 50_000L, 25_000L};
    private static final int[] SELL_TIERS = {300, 250, 200, 175, 150, 125};

    private volatile BankSettings settings;
    private final boolean luckPerms = ModList.get().isLoaded("luckperms");

    PlayerRules(BankSettings settings) { this.settings = settings; }

    void use(BankSettings newSettings) { settings = newSettings; }

    private BankSettings.CurrencySettings currency(String id) {
        return settings.currencies().stream().filter(c -> c.id().equals(id)).findFirst().orElse(settings.main());
    }

    @Override public long minimum(AccountId account, String currencyId) {
        return currency(currencyId).allowNegative() ? Long.MIN_VALUE : 0;
    }

    @Override public long maximum(AccountId account, String currencyId) {
        BankSettings.CurrencySettings c = currency(currencyId);
        BigDecimal max = c.maximumBalance();
        UUID player = account.playerUuid().orElse(null);
        if (player != null && currencyId.equals(settings.mainCurrency())) {
            BigDecimal own = meta(player, "neoessentials.max-balance").flatMap(PlayerRules::decimal).orElse(null);
            if (own != null && own.compareTo(max) > 0) max = own;
            for (long tier : MAX_BALANCE_TIERS) {
                if (BigDecimal.valueOf(tier).compareTo(max) > 0 && node(player, "neoessentials.economy.maxbalance." + tier)) {
                    max = BigDecimal.valueOf(tier);
                    break;
                }
            }
        }
        return units(max, c.toCurrency());
    }

    /** The pay tax in percent for this player. */
    double taxPercent(UUID player) {
        if (node(player, "neoessentials.economy.taxexempt")) return 0;
        if (meta(player, "neoessentials.tax-exempt").map("true"::equalsIgnoreCase).orElse(false)) return 0;
        Optional<BigDecimal> own = meta(player, "neoessentials.tax-rate").flatMap(PlayerRules::decimal)
            .filter(r -> r.signum() >= 0 && r.compareTo(BigDecimal.valueOf(100)) <= 0);
        return own.map(BigDecimal::doubleValue).orElse(settings.pay().taxPercent());
    }

    /** The most one {@code /pay} may send, in units of the main currency. */
    long payLimit(UUID player, Currency currency) {
        BigDecimal limit = settings.pay().maximumAmount();
        BigDecimal own = meta(player, "neoessentials.pay-limit").flatMap(PlayerRules::decimal).orElse(null);
        if (own != null && own.compareTo(limit) > 0) limit = own;
        for (long tier : PAY_LIMIT_TIERS) {
            if (BigDecimal.valueOf(tier).compareTo(limit) > 0 && node(player, "neoessentials.economy.paylimit." + tier)) {
                limit = BigDecimal.valueOf(tier);
                break;
            }
        }
        return units(limit, currency);
    }

    /** The {@code /sell} multiplier: {@code economy.sellMultiplier} in config.json, or higher for this player. */
    BigDecimal sellMultiplier(UUID player) {
        BigDecimal best = BigDecimal.ONE;
        try {
            JsonObject economy = ConfigManager.getInstance().getConfig(ConfigManager.MAIN_CONFIG).getAsJsonObject("economy");
            if (economy != null && economy.has("sellMultiplier")) best = economy.get("sellMultiplier").getAsBigDecimal();
        } catch (RuntimeException e) {
            LOGGER.debug("economy.sellMultiplier in config.json is not a number, using 1.0", e);
        }
        BigDecimal own = meta(player, "neoessentials.sell-multiplier").flatMap(PlayerRules::decimal).orElse(null);
        if (own != null && own.compareTo(best) > 0) best = own;
        for (int tier : SELL_TIERS) {
            BigDecimal value = BigDecimal.valueOf(tier, 2);
            if (value.compareTo(best) > 0 && node(player, "neoessentials.economy.sellmultiplier." + tier)) {
                best = value;
                break;
            }
        }
        return best;
    }

    private static long units(BigDecimal amount, Currency currency) {
        try {
            return currency.toUnitsRounded(amount);
        } catch (ArithmeticException tooLarge) {
            return Long.MAX_VALUE;
        }
    }

    /** OPs only get these graded bonuses when permissions.opsBypassEconomyModifierPermissions says so. */
    private static boolean node(UUID player, String node) {
        try {
            return ConfigManager.getInstance().isOpsBypassEconomyModifierPermissionsEnabled()
                ? PermissionAPI.hasPermission(player, node) : PermissionAPI.hasPermissionStrict(player, node);
        } catch (RuntimeException e) {
            LOGGER.debug("Permission check {} for {} failed", node, player, e);
            return false;
        }
    }

    private Optional<String> meta(UUID player, String key) {
        if (!luckPerms) return Optional.empty();
        try {
            var user = net.luckperms.api.LuckPermsProvider.get().getUserManager().getUser(player);
            if (user == null) return Optional.empty();
            return Optional.ofNullable(user.getCachedData()
                .getMetaData(net.luckperms.api.query.QueryOptions.defaultContextualOptions()).getMetaValue(key));
        } catch (RuntimeException | LinkageError e) {
            LOGGER.debug("Could not read LuckPerms meta {} for {}", key, player, e);
            return Optional.empty();
        }
    }

    private static Optional<BigDecimal> decimal(String text) {
        try {
            return Optional.of(new BigDecimal(text.trim()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
