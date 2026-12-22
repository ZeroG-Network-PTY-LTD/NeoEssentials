package com.zerog.neoessentials.money;

import com.zerog.neoessentials.api.economy.AccountRef;
import com.zerog.neoessentials.api.economy.TransactionRecord;
import com.zerog.neoessentials.api.economy.event.TransactionCommittedEvent;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Currency;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * Shows players their balance changes, for every reason (a payment, a shop trade, an auction sale,
 * a crate, an admin, another mod), as a line above the hotbar:
 * {@code +$10.00 shop sale · Balance $110.00}, green for money in, red for money out.
 *
 * <p>Listens to the public {@link TransactionCommittedEvent}, like any add-on could. Changes that
 * arrive in the same tick are added up per player and currency, and shown once at the end of the
 * tick, so a burst of trades shows the total and the balance after the last one. Turned off with
 * {@code notices.balanceChanges: false} in bank.json.
 */
@EventBusSubscriber(modid = "neoessentials")
public final class BalanceNotices {
    private BalanceNotices() {}

    /** What changed for one player in one currency this tick. Only touched on the server thread. */
    private static final class Pending {
        BigDecimal total = BigDecimal.ZERO;
        String reason;
        int count;
    }

    /** Player, then currency id. */
    private static final Map<UUID, Map<String, Pending>> PENDING = new LinkedHashMap<>();

    @SubscribeEvent
    public static void committed(TransactionCommittedEvent event) {
        Economy economy = Economy.get();
        if (economy == null || !economy.settings().showBalanceChanges()) return;
        TransactionRecord tx = event.transaction();
        for (TransactionRecord.BalanceChange change : tx.changes()) {
            if (!(change.account() instanceof AccountRef.Player player) || change.change().signum() == 0) continue;
            Pending p = PENDING.computeIfAbsent(player.uuid(), k -> new LinkedHashMap<>())
                .computeIfAbsent(change.currency(), k -> new Pending());
            p.total = p.total.add(change.change());
            p.reason = tx.reason();
            p.count++;
        }
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) return;
        Economy economy = Economy.get();
        if (economy == null) {
            PENDING.clear();
            return;
        }
        Map<String, Currency> currencies = economy.currencies();
        PENDING.forEach((uuid, byCurrency) -> {
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(uuid);
            if (player == null) return;
            MutableComponent line = Component.empty();
            byCurrency.forEach((currencyId, p) -> {
                Currency currency = currencies.get(currencyId);
                if (currency == null || p.total.signum() == 0) return;
                if (!line.getSiblings().isEmpty()) line.append(Component.literal("   "));
                line.append(describe(economy, uuid, currency, p));
            });
            if (!line.getSiblings().isEmpty()) player.displayClientMessage(line, true);
        });
        PENDING.clear();
    }

    private static Component describe(Economy economy, UUID player, Currency currency, Pending p) {
        long units = currency.toUnitsRounded(p.total);
        boolean in = units > 0;
        String amount = (in ? "+" : "-") + currency.format(Math.abs(units));
        String why = p.count == 1 ? label(p.reason) : p.count + " changes";
        MutableComponent line = Component.literal(amount).withStyle(in ? ChatFormatting.GREEN : ChatFormatting.RED)
            .append(Component.literal(" " + why).withStyle(ChatFormatting.GRAY));
        OptionalLong balance = economy.bank.balance(AccountId.player(player), currency);
        if (balance.isPresent()) {
            line.append(Component.literal(" · Balance ").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.literal(currency.format(balance.getAsLong())).withStyle(ChatFormatting.WHITE));
        }
        return line;
    }

    /** A few words for a transaction reason. Unknown ones (another mod's {@code modid:path}) show their path. */
    static String label(String reason) {
        if (reason == null || reason.isBlank()) return "";
        // The API names this mod's own reasons "neoessentials:<reason>".
        String prefix = com.zerog.neoessentials.api.economy.PaymentReason.NEOESSENTIALS + ":";
        if (reason.startsWith(prefix)) reason = reason.substring(prefix.length());
        return switch (reason) {
            case "pay" -> "payment";
            case "shop.buy", "shop.sell" -> "shop sale";
            case "shop.command" -> "shop";
            case "sell" -> "sold items";
            case "auction.buy" -> "auction";
            case "auction.list", "auction.fee" -> "auction fee";
            case "auction.list_refund" -> "auction fee back";
            case "shop.refund" -> "shop refund";
            case "shop.credit", "shop.debit" -> "shop";
            case "vault.deposit", "vault.withdraw", "api.deposit", "api.withdraw" -> "from a plugin";
            case "account.close" -> "account closed";
            case "account.import" -> "imported balance";
            case "crate.reward" -> "crate reward";
            case "account.open" -> "starting balance";
            case "admin.give", "admin.take", "admin.set", "admin.reset" -> "by an admin";
            case "undo" -> "undone payment";
            default -> {
                int colon = reason.indexOf(':');
                String path = colon >= 0 ? reason.substring(colon + 1) : reason;
                yield path.replace('.', ' ').replace('_', ' ');
            }
        };
    }
}
