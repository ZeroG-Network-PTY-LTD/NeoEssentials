package com.zerog.neoessentials.crates;

import com.zerog.neoessentials.api.permissions.PermissionAPI;
import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.crates.gui.PreviewMenu;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Connects the crates to the game: start and stop, joins and quits, ticks, and clicks on crate blocks. */
@EventBusSubscriber(modid = "neoessentials")
public final class CrateEvents {
    /** Holding left click fires again and again; without a pause the preview would reopen all the time. */
    private static final long PREVIEW_PAUSE_MS = 400;
    private static final Map<UUID, Long> lastPreview = new HashMap<>();

    private CrateEvents() {}

    // Low, so the economy and holograms are up first.
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void started(ServerStartedEvent event) { Crates.start(event.getServer()); }

    // High, so rewards still playing are handed over while the economy runs and the players are here.
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void stopping(ServerStoppingEvent event) { Crates.stopping(); }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) { Crates.stop(); }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        Crates crates = Crates.get();
        if (crates != null) crates.tick();
        GhostSweeper.tick(event.getServer());
    }

    @SubscribeEvent
    public static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        CrateItems.sweep(player);
        Crates crates = Crates.get();
        if (crates != null) crates.joined(player);
    }

    @SubscribeEvent
    public static void left(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        lastPreview.remove(player.getUUID());
        Crates crates = Crates.get();
        if (crates != null) crates.left(player);
    }

    @SubscribeEvent
    public static void leftClick(PlayerInteractEvent.LeftClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)) return;
        // Sneaking lets the click through, so a crate block can still be broken.
        if (player.isShiftKeyDown() || !ConfigManager.isCratesModuleEnabled()) return;
        Crates crates = Crates.get();
        CrateDefinition crate = crates == null ? null : crates.crateAt(level, event.getPos());
        if (crate == null) return;
        event.setCanceled(true);
        long now = System.currentTimeMillis();
        Long last = lastPreview.get(player.getUUID());
        if (last != null && now - last < PREVIEW_PAUSE_MS) return;
        lastPreview.put(player.getUUID(), now);
        if (!PermissionAPI.hasPermission(player.getUUID(), "neoessentials.crate.preview")) {
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.general.no_permission"));
            return;
        }
        PreviewMenu.open(player, crate);
    }

    @SubscribeEvent
    public static void rightClick(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)) return;
        if (!ConfigManager.isCratesModuleEnabled()) return;
        Crates crates = Crates.get();
        CrateDefinition crate = crates == null ? null : crates.crateAt(level, event.getPos());
        if (crate == null) return;
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!PermissionAPI.hasPermission(player.getUUID(), "neoessentials.crate.open")) {
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.general.no_permission"));
            return;
        }
        if (!mayOpen(player, crate)) return;
        crates.open(player, crate, true);
    }

    /** The optional per-crate permission ({@code crateSettings.permission-based-crate-open}). Tells the player if not. */
    static boolean mayOpen(ServerPlayer player, CrateDefinition crate) {
        if (ConfigManager.isPermissionBasedCrateOpen() && !PermissionAPI.hasPermission(player.getUUID(), "neoessentials.crate.open." + crate.id())) {
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.crate.no_permission_specific", crate.chatName()));
            return false;
        }
        return true;
    }
}
