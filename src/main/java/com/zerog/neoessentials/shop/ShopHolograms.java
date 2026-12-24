package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.hologram.HologramData;
import com.zerog.neoessentials.hologram.HologramLine;
import com.zerog.neoessentials.hologram.HologramManager;
import com.zerog.neoessentials.hologram.HologramRenderer;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.util.CompoundTagCompat;
import com.zerog.neoessentials.util.MessageUtil;
import com.zerog.neoessentials.util.Place;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Interaction;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/**
 * The optional floating text above a sign shop, made with the hologram system. Clicking its
 * hitbox trades like clicking the sign. Ids and entity tags are the ones the old shops used, so
 * holograms already in the world keep working: {@code shop_<dimension>_<x>_<y>_<z>}, and the
 * sign key in the entity tag {@code neoessentials_shop_key}. Server thread only.
 */
@EventBusSubscriber(modid = "neoessentials")
public final class ShopHolograms {
    private static final Logger LOGGER = LoggerFactory.getLogger(ShopHolograms.class);
    static final String PREFIX = "shop_";
    static final String SHOP_KEY_TAG = "neoessentials_shop_key";

    private ShopHolograms() {}

    static String id(SignShop shop) {
        Place s = shop.sign();
        return (PREFIX + s.dimension() + "_" + s.x() + "_" + s.y() + "_" + s.z()).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
    }

    /** Shows, updates or hides the hologram to match the shop. */
    static void refresh(SignShop shop) {
        if (!shop.hologram().enabled()) {
            delete(shop);
            return;
        }
        HologramManager holograms = HologramManager.getInstance();
        HologramData data = holograms.getHologram(id(shop));
        Optional<ServerLevel> level = level(shop.sign().dimension());
        if (data == null) {
            data = new HologramData();
            data.id = id(shop);
            data.world = shop.sign().dimension();
            data.refreshInterval = 10;
            data.visible = true;
            data.interactive = true;
            data.entities = new ArrayList<>();
        } else {
            HologramData old = data;
            level.ifPresent(l -> HologramRenderer.despawn(old, l));
        }
        data.x = shop.sign().x() + shop.hologram().x();
        data.y = shop.sign().y() + shop.hologram().y();
        data.z = shop.sign().z() + shop.hologram().z();
        data.lines = lines(shop);
        holograms.registerHologram(data);
        if (level.isPresent()) {
            HologramRenderer.spawn(data, level.get());
            tag(data, shop);
        }
    }

    static void delete(SignShop shop) {
        HologramData data = HologramManager.getInstance().getHologram(id(shop));
        if (data == null) return;
        level(data.world).ifPresent(l -> HologramRenderer.despawn(data, l));
        HologramManager.getInstance().removeHologram(data.id);
    }

    /** Removes shop holograms whose shop is gone or has its hologram off. After start and reload. */
    public static void cleanOrphans() {
        Shops shops = Shops.get();
        if (shops == null) return;
        Set<String> wanted = shops.signs().stream().filter(s -> s.hologram().enabled()).map(ShopHolograms::id).collect(Collectors.toSet());
        for (HologramData h : List.copyOf(HologramManager.getInstance().getAllHolograms())) {
            if (!h.id.startsWith(PREFIX) || wanted.contains(h.id)) continue;
            level(h.world).ifPresent(l -> HologramRenderer.despawn(h, l));
            HologramManager.getInstance().removeHologram(h.id);
            LOGGER.info("Removed shop hologram '{}': no shop with a hologram there", h.id);
        }
    }

    /** Puts the shop key back on hologram entities after the hologram system spawned them afresh. */
    public static void retagAll() {
        Shops shops = Shops.get();
        if (shops == null) return;
        for (SignShop shop : shops.signs()) {
            if (!shop.hologram().enabled()) continue;
            HologramData data = HologramManager.getInstance().getHologram(id(shop));
            if (data != null) tag(data, shop);
        }
    }

    private static void tag(HologramData data, SignShop shop) {
        if (data.entities != null) data.entities.forEach(e -> tagOne(e, shop));
        if (data.interactionEntity != null) tagOne(data.interactionEntity, shop);
    }

    private static void tagOne(Object entity, SignShop shop) {
        if (entity instanceof Entity e) e.getPersistentData().putString(SHOP_KEY_TAG, shop.key());
    }

    private static List<HologramLine> lines(SignShop shop) {
        List<HologramLine> lines = new CopyOnWriteArrayList<>();
        String owner = shop.admin() ? "&6[Admin Shop]" : "&e" + shop.ownerName();
        if (shop.commandShop()) {
            lines.add(new HologramLine(owner + " &7| &d" + shop.commands().label()));
        } else {
            lines.add(new HologramLine(owner + " &7| &f" + (shop.item() == null ? "?" : shop.item().replace("minecraft:", "")) + " &8x" + shop.quantity()));
        }
        String symbol = Economy.symbol();
        String buy = shop.buy() == null ? "" : "&aBuy: &f" + symbol + shop.buy().toPlainString();
        String sell = shop.sell() == null ? "" : "&cSell: &f" + symbol + shop.sell().toPlainString();
        lines.add(new HologramLine(!buy.isEmpty() && !sell.isEmpty() ? buy + " &7| " + sell
            : !buy.isEmpty() ? buy : !sell.isEmpty() ? sell : "&7(no transactions)"));
        return lines;
    }

    // Clicks on the hologram's hitbox

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getHand() != InteractionHand.MAIN_HAND) return;
        Optional<SignShop> shop = shopOf(event.getTarget());
        if (shop.isEmpty()) return;
        event.setCanceled(true);
        if (SignEvents.clickAllowed(player)) SignEvents.use(player, shop.get(), true, "hologram");
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttack(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Optional<SignShop> shop = shopOf(event.getTarget());
        if (shop.isEmpty()) return;
        event.setCanceled(true);
        if (SignEvents.clickAllowed(player)) SignEvents.use(player, shop.get(), false, "hologram");
    }

    /** The shop behind a hologram hitbox, by its tag, or by the hologram's id when the tag is missing. */
    private static Optional<SignShop> shopOf(Entity target) {
        Shops shops = Shops.get();
        if (shops == null || !(target instanceof Interaction)) return Optional.empty();
        var tag = target.getPersistentData();
        if (!tag.contains("neoessentials_hologram")) return Optional.empty();
        String holoId = CompoundTagCompat.getString(tag, "neoessentials_hologram_id");
        if (!holoId.startsWith(PREFIX)) return Optional.empty();
        HologramData holo = HologramManager.getInstance().getHologram(holoId);
        if (holo == null || !holo.interactive) return Optional.empty();
        if (tag.contains(SHOP_KEY_TAG)) return shops.sign(CompoundTagCompat.getString(tag, SHOP_KEY_TAG));
        for (SignShop s : shops.signs()) {
            if (s.hologram().enabled() && id(s).equals(holoId)) {
                tag.putString(SHOP_KEY_TAG, s.key());
                return Optional.of(s);
            }
        }
        return Optional.empty();
    }

    private static Optional<ServerLevel> level(String dimension) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return Optional.empty();
        for (ServerLevel l : server.getAllLevels()) {
            if (HologramRenderer.dimensionKey(l).equals(dimension)) return Optional.of(l);
        }
        return Optional.empty();
    }
}
