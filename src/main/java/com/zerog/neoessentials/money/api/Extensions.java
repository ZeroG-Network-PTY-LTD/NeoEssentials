package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.ItemPriceSource;
import com.zerog.neoessentials.api.economy.PaymentReason;
import com.zerog.neoessentials.api.economy.crate.CrateRewardType;
import com.zerog.neoessentials.api.economy.event.RegisterEconomyExtensionsEvent;
import com.zerog.neoessentials.api.economy.shop.ShopEconomy;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * What mods registered in {@link RegisterEconomyExtensionsEvent} for one server start: crate
 * reward types, item price sources and shop economies. Frozen when the event ends. A bad or
 * repeated id is logged and left out.
 */
public final class Extensions implements RegisterEconomyExtensionsEvent.Registrar {
    private static final Logger LOGGER = LoggerFactory.getLogger(Extensions.class);
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9_]{1,63}:[a-z0-9_./-]+");
    private static volatile Extensions current = frozenEmpty();

    /** @param order registration order, so ties in priority keep it */
    private record Source(String id, int priority, int order, ItemPriceSource source) {}

    /** A shop economy a mod registered. */
    public record Shop(String id, int priority, ShopEconomy economy) {}

    private final Map<String, CrateRewardType> rewardTypes = new LinkedHashMap<>();
    private final List<Source> sources = new ArrayList<>();
    private final Set<String> priceIds = new HashSet<>();
    private final List<Shop> shops = new ArrayList<>();
    private volatile boolean frozen;

    public static Extensions current() { return current; }

    public static void use(Extensions extensions) { current = extensions; }

    private static Extensions frozenEmpty() {
        Extensions e = new Extensions();
        e.freeze();
        return e;
    }

    @Override public synchronized void registerCrateRewardType(String id, CrateRewardType type) {
        if (!usable(id, type, "crate reward type")) return;
        if (rewardTypes.containsKey(id)) {
            skip(id, "crate reward type", "it is already registered");
            return;
        }
        rewardTypes.put(id, type);
    }

    @Override public synchronized void registerPriceSource(String id, int priority, ItemPriceSource source) {
        if (!usable(id, source, "price source")) return;
        if (!priceIds.add(id)) {
            skip(id, "price source", "it is already registered");
            return;
        }
        sources.add(new Source(id, priority, sources.size(), source));
    }

    @Override public synchronized void registerShopEconomy(String id, int priority, ShopEconomy economy) {
        if (!usable(id, economy, "shop economy")) return;
        if (shops.stream().anyMatch(s -> s.id().equals(id))) {
            skip(id, "shop economy", "it is already registered");
            return;
        }
        shops.add(new Shop(id, priority, economy));
    }

    /**
     * The shop economy that pays for shop trades: the highest priority, the first registered of
     * equal ones. Empty when no mod registered one.
     */
    public synchronized Optional<Shop> shopEconomy() {
        Shop best = null;
        for (Shop s : shops) {
            if (best == null || s.priority() > best.priority()) best = s;
        }
        return Optional.ofNullable(best);
    }

    /**
     * A bad registration is logged and left out, not thrown: an exception would stop the event at
     * this listener, and the mods whose listeners come later would register nothing.
     */
    private boolean usable(String id, Object what, String kind) {
        if (frozen) throw new IllegalStateException("Register economy extensions during RegisterEconomyExtensionsEvent only");
        if (id == null || !ID.matcher(id).matches()) return skip(id, kind, "an id must look like modid:name, in lowercase");
        if (id.startsWith(PaymentReason.NEOESSENTIALS + ":")) return skip(id, kind, "the namespace neoessentials is reserved");
        if (what == null) return skip(id, kind, "it is null");
        return true;
    }

    private static boolean skip(String id, String kind, String why) {
        LOGGER.error("The {} {} is left out: {}", kind, id, why, new IllegalArgumentException("registered here"));
        return false;
    }

    /** Ends registration. */
    public void freeze() { frozen = true; }

    public Optional<CrateRewardType> crateRewardType(String id) {
        synchronized (this) {
            return Optional.ofNullable(rewardTypes.get(id));
        }
    }

    /**
     * The price of one item: the first answer of the sources, highest priority first. The built-in
     * {@code /setworth} table counts as priority 0, registered before every mod. A source that
     * throws is logged and skipped; a price of zero or less counts as no answer.
     */
    public Optional<BigDecimal> price(ItemPriceSource builtIn, ItemStack one, UUID seller) {
        List<Source> ordered;
        synchronized (this) {
            ordered = new ArrayList<>(sources);
        }
        ordered.add(new Source("neoessentials:worth", 0, -1, builtIn));
        ordered.sort(Comparator.comparingInt(Source::priority).reversed().thenComparingInt(Source::order));
        for (Source s : ordered) {
            Optional<BigDecimal> price;
            try {
                price = s.source().price(one, seller);
            } catch (Throwable t) {
                ApiEvents.rethrowIfFatal(t);
                LOGGER.error("Price source {} failed, asking the next one", s.id(), t);
                continue;
            }
            if (price != null && price.isPresent() && price.get().signum() > 0) return price;
        }
        return Optional.empty();
    }
}
