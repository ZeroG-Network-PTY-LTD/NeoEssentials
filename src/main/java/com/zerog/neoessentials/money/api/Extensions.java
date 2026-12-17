package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.ItemPriceSource;
import com.zerog.neoessentials.api.economy.PaymentReason;
import com.zerog.neoessentials.api.economy.crate.CrateRewardType;
import com.zerog.neoessentials.api.economy.event.RegisterEconomyExtensionsEvent;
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
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * What mods registered in {@link RegisterEconomyExtensionsEvent} for one server start: crate
 * reward types and item price sources. Frozen when the event ends.
 */
public final class Extensions implements RegisterEconomyExtensionsEvent.Registrar {
    private static final Logger LOGGER = LoggerFactory.getLogger(Extensions.class);
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9_]{1,63}:[a-z0-9_./-]+");
    private static volatile Extensions current = frozenEmpty();

    /** @param order registration order, so ties in priority keep it */
    private record Source(String id, int priority, int order, ItemPriceSource source) {}

    private final Map<String, CrateRewardType> rewardTypes = new LinkedHashMap<>();
    private final List<Source> sources = new ArrayList<>();
    private final Set<String> priceIds = new HashSet<>();
    private volatile boolean frozen;

    public static Extensions current() { return current; }

    public static void use(Extensions extensions) { current = extensions; }

    private static Extensions frozenEmpty() {
        Extensions e = new Extensions();
        e.freeze();
        return e;
    }

    @Override public synchronized void registerCrateRewardType(String id, CrateRewardType type) {
        check(id);
        Objects.requireNonNull(type);
        if (rewardTypes.containsKey(id)) throw new IllegalArgumentException("Crate reward type " + id + " is already registered");
        rewardTypes.put(id, type);
    }

    @Override public synchronized void registerPriceSource(String id, int priority, ItemPriceSource source) {
        check(id);
        Objects.requireNonNull(source);
        if (!priceIds.add(id)) throw new IllegalArgumentException("Price source " + id + " is already registered");
        sources.add(new Source(id, priority, sources.size(), source));
    }

    private void check(String id) {
        if (frozen) throw new IllegalStateException("Register economy extensions during RegisterEconomyExtensionsEvent only");
        if (id == null || !ID.matcher(id).matches()) throw new IllegalArgumentException("An id must look like modid:name: " + id);
        if (id.startsWith(PaymentReason.NEOESSENTIALS + ":")) throw new IllegalArgumentException("The namespace neoessentials is reserved: " + id);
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
            } catch (RuntimeException e) {
                LOGGER.error("Price source {} failed, asking the next one", s.id(), e);
                continue;
            }
            if (price != null && price.isPresent() && price.get().signum() > 0) return price;
        }
        return Optional.empty();
    }
}
