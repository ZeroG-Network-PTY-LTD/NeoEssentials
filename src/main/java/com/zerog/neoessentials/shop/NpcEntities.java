package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.api.permissions.PermissionAPI;
import com.zerog.neoessentials.util.EntityTypeCompat;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;
import java.util.UUID;

/**
 * The entities of NPC shops. They are ordinary entities of a type every client already knows
 * (an armor stand unless an admin picked another), so players without the mod can join. The
 * shop id is in the entity's persistent data as {@code NeoEssentials_ShopId}, which is how
 * NPCs placed before this version are still found.
 */
@EventBusSubscriber(modid = "neoessentials")
public final class NpcEntities {
    private static final Logger LOGGER = LoggerFactory.getLogger(NpcEntities.class);
    static final String SHOP_ID_TAG = "NeoEssentials_ShopId";
    /** How far a shop mob that keeps its AI may wander before it is put back. */
    private static final double LEASH = 6.0;

    private NpcEntities() {}

    /** Makes the shop's entity at its spawn point and adds it to the level. Returns the entity's id. */
    static UUID spawn(ServerLevel level, NpcShop shop) {
        EntityType<?> type = type(shop.entityType()).orElse(EntityType.ARMOR_STAND);
        Entity entity = EntityTypeCompat.create(type, level);
        if (entity == null) {
            LOGGER.warn("Entity type '{}' could not be made for NPC shop {}; using an armor stand", shop.entityType(), shop.id());
            entity = new ArmorStand(EntityType.ARMOR_STAND, level);
        }
        if (entity instanceof LivingEntity living) {
            living.setInvulnerable(true);
            living.setSilent(true);
            living.setCustomName(MessageUtil.component("commands.neoessentials.npcshop.entity_display_name", shop.name()));
            living.setCustomNameVisible(true);
        }
        if (entity instanceof ArmorStand stand) {
            stand.setNoGravity(true);
        } else if (entity instanceof Mob mob && !shop.ai()) {
            mob.setNoAi(true);
            mob.goalSelector.removeAllGoals(g -> true);
            mob.targetSelector.removeAllGoals(g -> true);
        }
        entity.getPersistentData().putUUID(SHOP_ID_TAG, shop.id());
        entity.setPos(shop.spawn().x(), shop.spawn().y(), shop.spawn().z());
        level.addFreshEntity(entity);
        return entity.getUUID();
    }

    /** A registered entity type, or empty for an unknown id. Blank means the default armor stand. */
    static Optional<EntityType<?>> type(String id) {
        if (id == null || id.isBlank()) return Optional.of(EntityType.ARMOR_STAND);
        try {
            return EntityType.byString(id);
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    static Optional<UUID> shopId(Entity entity) {
        var data = entity.getPersistentData();
        return data.hasUUID(SHOP_ID_TAG) ? Optional.of(data.getUUID(SHOP_ID_TAG)) : Optional.empty();
    }

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)) return;
        Optional<UUID> id = shopId(event.getTarget());
        if (id.isEmpty()) return;
        event.setCanceled(true);
        Shops shops = Shops.get();
        Optional<NpcShop> shop = shops == null ? Optional.empty() : shops.npc(id.get());
        if (shop.isEmpty()) {
            player.sendSystemMessage(MessageUtil.component("commands.neoessentials.npcshop.entity_unlinked"));
            return;
        }
        if (shop.get().listings().isEmpty()) {
            player.sendSystemMessage(MessageUtil.component("commands.neoessentials.npcshop.no_items"));
            return;
        }
        if (!PermissionAPI.hasPermission(player.getUUID(), SignEvents.USE)) {
            player.sendSystemMessage(MessageUtil.component("commands.neoessentials.shop.no_permission_use"));
            return;
        }
        // Remember the entity, so the leash and /npcshop respawn find it after a restart.
        if (!event.getTarget().getUUID().equals(shop.get().entity())) shops.put(shop.get().withEntity(event.getTarget().getUUID()));
        NpcMenu.open(player, shop.get().id(), event.getTarget());
    }

    /** Puts a shop mob that keeps its AI back at its spawn point when it wanders off. */
    @SubscribeEvent
    public static void onTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.isNoAi() || mob.level().isClientSide()) return;
        Optional<UUID> id = shopId(mob);
        Shops shops = Shops.get();
        if (id.isEmpty() || shops == null) return;
        shops.npc(id.get()).ifPresent(shop -> {
            NpcShop.Spot spot = shop.spawn();
            if (mob.distanceToSqr(spot.x(), spot.y(), spot.z()) > LEASH * LEASH) {
                mob.teleportTo(spot.x(), spot.y(), spot.z());
                mob.getNavigation().stop();
            }
        });
    }
}
