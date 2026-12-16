package com.zerog.neoessentials.hologram;
import com.zerog.neoessentials.logging.LogCategory;
import com.zerog.neoessentials.logging.NeoLog;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
/**
 * Handles spawning, despawning, and updating {@link Display.TextDisplay} entities
 * for holographic displays.
 *
 * <h3>Spin / player-tracking</h3>
 * When {@link HologramData#spinEnabled} is {@code true} and
 * {@link HologramData#spinAxis} is {@code "Y"}, the renderer automatically
 * switches the billboard constraint to <b>FIXED</b> and computes the effective
 * Y rotation as:
 * <pre>
 *   total_yaw = yaw_angle_to_nearest_player + current_spin_offset
 * </pre>
 * This means the hologram completes full 360-degree rotations around its
 * vertical axis while the "front face" always tracks the nearest player in
 * the same dimension — so the text remains readable once per revolution and
 * follows whoever walks around it.
 *
 * <p>For X/Z-axis spins the original behaviour is preserved:
 * {@code CENTER} billboard is respected, and the rotation is applied as
 * a simple LEFT_ROTATION quaternion (X = pitch-spin, Z = roll-spin).
 *
 * <p>NeoForge 1.21.1 uses Mojang official mappings at runtime, so reflection
 * by field name is stable between dev and production.
 */
@SuppressWarnings({"unchecked", "UnusedAssignment"})
public final class HologramRenderer {
    private static final Logger LOGGER = LoggerFactory.getLogger(HologramRenderer.class);
    /** NBT tag placed in persistent data so stale entities can be identified on world reload. */
    private static final String TAG_MARKER = "neoessentials_hologram";
    private static final String TAG_ID     = "neoessentials_hologram_id";
    // -- Reflected accessors for Display.TextDisplay private fields -------------
    private static EntityDataAccessor<Component>   DATA_TEXT;
    private static EntityDataAccessor<Integer>     DATA_BG;
    private static EntityDataAccessor<Byte>        DATA_STYLE;
    private static EntityDataAccessor<Byte>        DATA_TEXT_OPACITY;
    private static EntityDataAccessor<Integer>     DATA_LINE_WIDTH;
    // -- Reflected accessors for Display (base class) ---------------------------
    private static EntityDataAccessor<Byte>        DATA_BILLBOARD;
    private static EntityDataAccessor<Quaternionf> DATA_LEFT_ROTATION;
    private static EntityDataAccessor<Integer>     DATA_INTERP_DURATION;
    private static EntityDataAccessor<Integer>     DATA_INTERP_START_DELTA;
    private static EntityDataAccessor<Vector3f>    DATA_SCALE;
    private static EntityDataAccessor<Float>       DATA_VIEW_RANGE;
    static {
        try {
            DATA_TEXT         = reflectAccessor(Display.TextDisplay.class, "DATA_TEXT_ID");
            DATA_BG           = reflectAccessor(Display.TextDisplay.class, "DATA_BACKGROUND_COLOR_ID");
            DATA_STYLE        = reflectAccessor(Display.TextDisplay.class, "DATA_STYLE_FLAGS_ID");
            DATA_TEXT_OPACITY = reflectAccessor(Display.TextDisplay.class, "DATA_TEXT_OPACITY_ID");
            DATA_LINE_WIDTH   = reflectAccessor(Display.TextDisplay.class, "DATA_LINE_WIDTH_ID");
            NeoLog.debug(LOGGER, LogCategory.GENERAL, "[Hologram] Display.TextDisplay data accessors resolved.");
        } catch (Exception e) {
            LOGGER.error("[Hologram] Failed to resolve Display.TextDisplay data accessors.", e);
        }
        try {
            DATA_BILLBOARD          = reflectAccessor(Display.class, "DATA_BILLBOARD_RENDER_CONSTRAINTS_ID");
            DATA_LEFT_ROTATION      = reflectAccessor(Display.class, "DATA_LEFT_ROTATION_ID");
            DATA_INTERP_DURATION    = reflectAccessor(Display.class, "DATA_TRANSFORMATION_INTERPOLATION_DURATION_ID");
            DATA_INTERP_START_DELTA = reflectAccessor(Display.class, "DATA_TRANSFORMATION_INTERPOLATION_START_DELTA_TICKS_ID");
            DATA_SCALE              = reflectAccessor(Display.class, "DATA_SCALE_ID");
            DATA_VIEW_RANGE         = reflectAccessor(Display.class, "DATA_VIEW_RANGE_ID");
            NeoLog.debug(LOGGER, LogCategory.GENERAL, "[Hologram] Display base-class data accessors resolved.");
        } catch (Exception e) {
            LOGGER.warn("[Hologram] Failed to resolve Display base-class accessors: {}", e.getMessage());
        }
    }
    private HologramRenderer() {}
    // -- Public API -------------------------------------------------------------
    /** Returns the dimension key string (e.g. {@code "minecraft:overworld"}). */
    public static String dimensionKey(ServerLevel level) {
        return level.dimension().identifier().toString();
    }
    /**
     * A hologram line. Never written to the world save: holograms live in the DataStore and are
     * spawned from there, so a saved copy could only ever come back as a duplicate. Saved entities
     * load asynchronously, after their chunk already counts as loaded, so no cleanup pass at spawn
     * time can reliably see them. Unsaved entities are also not removed when their chunk unloads;
     * they stay in memory, hidden, and show again when it reloads.
     */
    private static final class LineEntity extends Display.TextDisplay {
        /**
         * Second copy of the text, back to back with this one, or null if not needed. The client
         * only draws text from its front, so a line spinning around X or Y would otherwise be
         * invisible for half of every turn.
         */
        @Nullable private LineEntity back;
        /** True if this is itself such a back copy. */
        private boolean isBack;
        LineEntity(ServerLevel level) { super(EntityTypes.TEXT_DISPLAY, level); }
        @Override public boolean shouldBeSaved() { return false; }
    }
    /** The clickable hitbox. Never saved, for the same reason as {@link LineEntity}. */
    private static final class HitboxEntity extends net.minecraft.world.entity.Interaction {
        HitboxEntity(ServerLevel level) { super(EntityTypes.INTERACTION, level); }
        @Override public boolean shouldBeSaved() { return false; }
    }
    /** True for any entity tagged as part of a hologram, including copies saved by older versions. */
    static boolean isHologramEntity(net.minecraft.world.entity.Entity entity) {
        return (entity instanceof Display.TextDisplay || entity instanceof net.minecraft.world.entity.Interaction)
            && entity.getPersistentData().contains(TAG_MARKER);
    }
    /** False once the entity was really removed (e.g. {@code /kill}); an unloaded chunk doesn't count. */
    private static boolean isAlive(@Nullable net.minecraft.world.entity.Entity entity, ServerLevel level) {
        return entity != null && !entity.isRemoved() && entity.level() == level
            && (!(entity instanceof LineEntity line) || line.back == null || isAlive(line.back, level));
    }
    /** Whether the spin ever turns the text's back to the viewer. A Z spin only rolls it. */
    private static boolean needsBackSide(HologramData data) {
        return data.spinEnabled && !"Z".equalsIgnoreCase(data.spinAxis);
    }
    /** Whether the hologram's chunk is loaded. Periodic updates skip it otherwise, and never force a load. */
    private static boolean isChunkLoaded(HologramData data, ServerLevel level) {
        return level.isLoaded(net.minecraft.core.BlockPos.containing(data.x, data.y, data.z));
    }

    /**
     * Spawn all {@link Display.TextDisplay} entities for the hologram.
     * Removes any previously tracked entities first to avoid duplicates.
     */
    public static void spawn(HologramData data, ServerLevel level) {
        despawn(data, level);
        if (!data.visible || data.lines.isEmpty()) return;
        if (data.entities == null) data.entities = new ArrayList<>();
        // Seed the player-facing yaw before the first spawn so the text has a
        // sensible orientation immediately (defaults to 0 if no players are present).
        refreshPlayerFacingYaw(data, level);
        ServerPlayer nearestPlayer = findNearestPlayer(data, level);
        for (int i = 0; i < data.lines.size(); i++) {
            HologramLine line = data.lines.get(i);
            double lineY = data.lineYWithHover(i);
            Component text = HologramTextProcessor.process(line.currentText(), nearestPlayer);
            try {
                LineEntity entity = spawnLine(data, level, lineY, text, false);
                // Tracked before its back copy exists, so despawn() finds it whatever happens next.
                data.entities.add(entity);
                if (needsBackSide(data)) entity.back = spawnLine(data, level, lineY, text, true);
            } catch (Throwable e) {
                // Catches Errors too (e.g. a version-drifted vanilla API elsewhere in this loop)
                // so a single bad hologram line can't crash the whole server-started event.
                LOGGER.error("[Hologram] Failed to spawn line {} of '{}': {}", i, data.id, e.getMessage(), e);
            }
        }
        if (data.interactive) {
            spawnInteractionEntity(data, level);
        }
        data.lastRefreshMs = System.currentTimeMillis();
        NeoLog.debug(LOGGER, LogCategory.GENERAL, "[Hologram] Spawned {} line entity(ies) for '{}'.", data.entities.size(), data.id);
    }
    private static LineEntity spawnLine(HologramData data, ServerLevel level, double y, Component text, boolean isBack) {
        LineEntity entity = new LineEntity(level);
        entity.isBack = isBack;
        entity.setPos(data.x, y, data.z);
        entity.setNoGravity(true);
        entity.setPermanentlyInvulnerable(true);
        entity.setSilent(true);
        entity.getPersistentData().putBoolean(TAG_MARKER, true);
        entity.getPersistentData().putString(TAG_ID, data.id);
        applyText(entity, text, data);
        applyBillboardAndRotation(entity, data);
        level.addFreshEntity(entity);
        return entity;
    }
    /**
     * Spawns (or re-spawns) the invisible {@code minecraft:interaction} hitbox that makes
     * this hologram clickable — see {@link HologramData#interactionEntity} for why this
     * is necessary at all (a {@code Display.TextDisplay} can never be targeted directly).
     * Sized to cover the full vertical span of the hologram's lines, centred horizontally.
     */
    private static void spawnInteractionEntity(HologramData data, ServerLevel level) {
        try {
            net.minecraft.world.entity.Interaction entity = new HitboxEntity(level);

            double topY = data.lineY(data.lines.size() - 1);
            double bottomY = data.lineY(0);
            float height = (float) Math.max(0.5, (topY - bottomY) + 0.6);
            float width = 2.0f;

            net.minecraft.nbt.CompoundTag dims = new net.minecraft.nbt.CompoundTag();
            dims.putFloat("width", width);
            dims.putFloat("height", height);
            entity.load(net.minecraft.world.level.storage.TagValueInput.create(
                net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess(), dims));

            entity.setPos(data.x, bottomY - 0.2, data.z);
            entity.setPermanentlyInvulnerable(true);
            entity.setSilent(true);
            entity.getPersistentData().putBoolean(TAG_MARKER, true);
            entity.getPersistentData().putString(TAG_ID, data.id);
            level.addFreshEntity(entity);
            data.interactionEntity = entity;
        } catch (Throwable e) {
            LOGGER.error("[Hologram] Failed to spawn interaction hitbox for '{}': {}", data.id, e.getMessage(), e);
        }
    }
    /**
     * Update the rotation (spin) and Y position (hover) for all live entities
     * of the given hologram. Called every animation tick by {@link HologramScheduler}.
     *
     * <p>For Y-axis spin with player tracking, this method re-computes the
     * angle from the hologram to the nearest player before applying the quaternion.
     * This is safe because it is always invoked on the Minecraft server thread.
     */
    public static void updateRotationsAndPositions(HologramData data, ServerLevel level) {
        if (data.entities == null || data.entities.isEmpty() || !isChunkLoaded(data, level)) return;
        if (data.entities.size() != data.lines.size()) {
            spawn(data, level);
            return;
        }
        // For Y-axis spin with player tracking: refresh the heading angle so the
        // front face follows the nearest player through each 360-degree revolution.
        if (isYTrackingSpin(data)) {
            refreshPlayerFacingYaw(data, level);
        }
        for (int i = 0; i < data.lines.size(); i++) {
            try {
                if (!(data.entities.get(i) instanceof LineEntity entity) || !isAlive(entity, level)) {
                    spawn(data, level);
                    return;
                }
                // Hover: update entity Y position
                if (data.hoverEnabled) {
                    entity.setPos(data.x, data.lineYWithHover(i), data.z);
                    if (entity.back != null) entity.back.setPos(data.x, data.lineYWithHover(i), data.z);
                }
                // Spin: update rotation quaternion
                if (data.spinEnabled && DATA_LEFT_ROTATION != null) {
                    applySpinRotation(entity, data);
                    if (entity.back != null) applySpinRotation(entity.back, data);
                }
            } catch (Exception e) {
                NeoLog.debug(LOGGER, LogCategory.GENERAL, "[Hologram] updateRotationsAndPositions error for '{}' line {}: {}",
                        data.id, i, e.getMessage());
            }
        }
    }
    /**
     * Discard all entities of this hologram. Works for entities in unloaded chunks too, so it
     * never has to load one. As a fallback it also sweeps loaded entities tagged with this
     * hologram's id that it has no reference to.
     */
    public static void despawn(HologramData data, ServerLevel level) {
        if (data.entities == null) {
            data.entities = new ArrayList<>();
        } else {
            for (net.minecraft.world.entity.Entity e : data.entities) {
                e.discard();
                if (e instanceof LineEntity line && line.back != null) line.back.discard();
            }
            data.entities.clear();
        }
        if (data.interactionEntity != null) {
            data.interactionEntity.discard();
            data.interactionEntity = null;
        }

        try {
            List<net.minecraft.world.entity.Entity> orphans = new ArrayList<>();
            level.getAllEntities().forEach(entity -> {
                if (isHologramEntity(entity) && data.id.equals(
                        com.zerog.neoessentials.util.CompoundTagCompat.getString(entity.getPersistentData(), TAG_ID))) {
                    orphans.add(entity);
                }
            });
            for (var e : orphans) e.discard();
            if (!orphans.isEmpty()) {
                NeoLog.debug(LOGGER, LogCategory.GENERAL, "[Hologram] Discarded {} orphaned/untracked entity(ies) for '{}'.",
                    orphans.size(), data.id);
            }
        } catch (Exception e) {
            NeoLog.debug(LOGGER, LogCategory.GENERAL, "Failed to sweep orphaned entities for '{}'", data.id, e);
        }
    }
    /**
     * Spawn all holograms in the given dimension, replacing any already spawned. Copies saved into
     * the world by older versions are dropped as their chunks load, see
     * {@link HologramEventHandler#onEntityJoin}.
     */
    public static void spawnAllForWorld(ServerLevel level, String dimKey) {
        for (HologramData d : HologramManager.getInstance().getHologramsForWorld(dimKey)) {
            spawn(d, level);
        }
    }
    /**
     * Despawn all holograms in the given dimension.
     */
    public static void despawnAllForWorld(ServerLevel level, String dimKey) {
        for (HologramData d : HologramManager.getInstance().getHologramsForWorld(dimKey)) {
            despawn(d, level);
        }
    }
    /**
     * Refresh all line texts (called by the scheduler for placeholder updates).
     *
     * @param player optional player for per-player placeholder context; if {@code null}
     *               (e.g. the scheduler's periodic tick has no specific viewer in mind),
     *               falls back to the nearest online player — see {@link #findNearestPlayer}
     */
    public static void refreshAllLines(HologramData data, ServerLevel level, @Nullable ServerPlayer player) {
        if (!isChunkLoaded(data, level)) return;
        if (data.entities == null || data.entities.size() != data.lines.size()) {
            spawn(data, level);
            return;
        }
        ServerPlayer effectivePlayer = player != null ? player : findNearestPlayer(data, level);
        for (int i = 0; i < data.lines.size(); i++) {
            Component text = HologramTextProcessor.process(data.lines.get(i).currentText(), effectivePlayer);
            updateLineText(data, i, text, level);
        }
        data.lastRefreshMs = System.currentTimeMillis();
    }
    /**
     * Update a single line's text. Performs a full respawn if the entity is missing.
     */
    public static void updateLineText(HologramData data, int lineIndex, Component text, ServerLevel level) {
        if (!isChunkLoaded(data, level)) return;
        if (data.entities == null || lineIndex >= data.entities.size()) {
            spawn(data, level);
            return;
        }
        try {
            if (data.entities.get(lineIndex) instanceof LineEntity line && isAlive(line, level)) {
                applyText(line, text, data);
                if (line.back != null) applyText(line.back, text, data);
            } else {
                spawn(data, level);
            }
        } catch (Exception e) {
            NeoLog.debug(LOGGER, LogCategory.GENERAL, "[Hologram] updateLineText failed for '{}'[{}]: {}", data.id, lineIndex, e.getMessage());
        }
    }
    // -- Internal helpers -------------------------------------------------------
    /**
     * Apply text and visual settings to a TextDisplay via entity data (reflection-backed).
     */
    private static void applyText(Display.TextDisplay entity, Component text, HologramData data) {
        try {
            if (DATA_TEXT  != null) entity.getEntityData().set(DATA_TEXT, text);
            if (DATA_BG    != null) entity.getEntityData().set(DATA_BG,   data.backgroundColorArgb);
            if (DATA_STYLE != null) {
                byte flags = 0x00;
                if (data.textShadow)          flags |= 0x01;
                if (data.seeThrough)          flags |= 0x02;
                if (data.textAlign == 1)      flags |= 0x08;
                else if (data.textAlign == 2) flags |= 0x10;
                entity.getEntityData().set(DATA_STYLE, flags);
            }
            if (DATA_TEXT_OPACITY != null) {
                entity.getEntityData().set(DATA_TEXT_OPACITY, (byte) Math.max(0, Math.min(255, data.textOpacity)));
            }
            if (DATA_LINE_WIDTH != null) {
                entity.getEntityData().set(DATA_LINE_WIDTH, Math.max(1, data.lineWidth));
            }
        } catch (Exception e) {
            NeoLog.debug(LOGGER, LogCategory.GENERAL, "[Hologram] applyText error: {}", e.getMessage());
        }
    }
    /**
     * Apply billboard constraint, scale, viewRange, and initial spin rotation.
     * Called once on every (re)spawn.
     *
     * <h4>Billboard override for Y-axis tracking spin</h4>
     * When Y-axis spin with player tracking is active the billboard is forced to
     * <b>FIXED (0)</b>.  CENTER/VERTICAL billboards override the Y component of
     * LEFT_ROTATION automatically, making any Y-axis spin invisible to the client.
     * Using FIXED + LEFT_ROTATION(yaw_to_nearest_player + spin_offset) produces a
     * correct 360-degree rotation whose front face always follows the viewer.
     */
    private static void applyBillboardAndRotation(LineEntity entity, HologramData data) {
        try {
            if (DATA_BILLBOARD != null) {
                byte mode;
                if (isYTrackingSpin(data)) {
                    // FIXED is required so LEFT_ROTATION is not overridden by the billboard.
                    mode = 0;
                } else {
                    mode = (byte) Math.max(0, Math.min(3, data.billboardMode));
                }
                entity.getEntityData().set(DATA_BILLBOARD, mode);
            }
            if (DATA_SCALE != null) {
                float s = Math.max(0.1f, Math.min(10.0f, data.scale));
                entity.getEntityData().set(DATA_SCALE, new Vector3f(s, s, s));
            }
            if (DATA_VIEW_RANGE != null) {
                entity.getEntityData().set(DATA_VIEW_RANGE, Math.max(0.1f, Math.min(8.0f, data.viewRange)));
            }
            if (data.spinEnabled && DATA_LEFT_ROTATION != null) {
                if (DATA_INTERP_DURATION    != null) entity.getEntityData().set(DATA_INTERP_DURATION, 1);
                if (DATA_INTERP_START_DELTA != null) entity.getEntityData().set(DATA_INTERP_START_DELTA, 0);
                entity.getEntityData().set(DATA_LEFT_ROTATION, rotationFor(entity, data));
            }
        } catch (Exception e) {
            NeoLog.debug(LOGGER, LogCategory.GENERAL, "[Hologram] applyBillboardAndRotation error for '{}': {}", data.id, e.getMessage());
        }
    }
    /** The hologram's current rotation, turned half a circle around the text's own Y for a back copy. */
    private static Quaternionf rotationFor(LineEntity entity, HologramData data) {
        Quaternionf rotation = buildRotationQuat(data);
        return entity.isBack ? rotation.rotateY((float) Math.PI) : rotation;
    }
    /**
     * Update LEFT_ROTATION for a live entity based on the hologram's current spin state.
     */
    private static void applySpinRotation(LineEntity entity, HologramData data) {
        try {
            if (DATA_LEFT_ROTATION != null) {
                if (DATA_INTERP_START_DELTA != null) entity.getEntityData().set(DATA_INTERP_START_DELTA, 0);
                entity.getEntityData().set(DATA_LEFT_ROTATION, rotationFor(entity, data));
            }
        } catch (Exception e) {
            NeoLog.debug(LOGGER, LogCategory.GENERAL, "[Hologram] applySpinRotation error: {}", e.getMessage());
        }
    }
    /**
     * Build a {@link Quaternionf} for the current spin state.
     *
     * <ul>
     *   <li><b>Y-axis</b> — {@code rotationY(spinPlayerYaw + currentSpinAngle)}.
     *       The spinPlayerYaw component orients the "front face" toward the nearest
     *       player; the currentSpinAngle drives the continuous 360-degree revolution.
     *       Together they produce a spin that follows the viewer.
     *   <li><b>X / Z</b> — simple rotation around the given axis (works with CENTER
     *       billboard for visible pitch or roll effects).
     * </ul>
     */
    private static Quaternionf buildRotationQuat(HologramData data) {
        String axis = data.spinAxis != null ? data.spinAxis.toUpperCase() : "Y";
        if (axis.equals("Y") && data.spinEnabled) {
            // Combined rotation: face-toward-player offset + accumulated spin.
            float playerRad = (float) Math.toRadians(data.spinPlayerYaw);
            float spinRad   = (float) Math.toRadians(data.currentSpinAngle);
            return new Quaternionf().rotationY(playerRad + spinRad);
        }
        float radians = (float) Math.toRadians(data.currentSpinAngle);
        return switch (axis) {
            case "X" -> new Quaternionf().rotationX(radians);
            case "Z" -> new Quaternionf().rotationZ(radians);
            default  -> new Quaternionf().rotationY(radians);
        };
    }
    /**
     * Scan all players in {@code level} and store the yaw angle (degrees) from
     * the hologram's centre to the nearest one in {@link HologramData#spinPlayerYaw}.
     *
     * <p>The angle is computed as {@code atan2(dx, dz)} — this is the rotation
     * around the world Y axis that turns the entity's default south-facing front
     * to point directly at the player.  If no players are present the stored yaw
     * is left unchanged (retaining the last known good value, or 0° on first spawn).
     */
    private static void refreshPlayerFacingYaw(HologramData data, ServerLevel level) {
        double minDist = Double.MAX_VALUE;
        for (ServerPlayer player : level.players()) {
            double dist = data.distanceXZ(player.getX(), player.getZ());
            if (dist < minDist) {
                minDist = dist;
                double dx = player.getX() - data.x;
                double dz = player.getZ() - data.z;
                // atan2(dx, dz): clockwise angle from +Z (the entity's default front/south)
                // to the hologram-to-player direction vector when viewed from above.
                data.spinPlayerYaw = (float) Math.toDegrees(Math.atan2(dx, dz));
            }
        }
    }
    /**
     * Finds the nearest online player (in this level) to the hologram, or {@code null}
     * if nobody is online there. A shared {@code Display.TextDisplay} has exactly one
     * text value visible to everyone — there's no per-viewer rendering — so player-context
     * placeholders like {@code {neoessentials_name}} can't mean "whoever's currently
     * looking"; the nearest player is the closest well-defined stand-in for that.
     */
    @Nullable
    private static ServerPlayer findNearestPlayer(HologramData data, ServerLevel level) {
        ServerPlayer nearest = null;
        double minDist = Double.MAX_VALUE;
        for (ServerPlayer player : level.players()) {
            double dist = data.distanceXZ(player.getX(), player.getZ());
            if (dist < minDist) {
                minDist = dist;
                nearest = player;
            }
        }
        return nearest;
    }
    /**
     * Returns {@code true} when Y-axis tracking spin is active:
     * spin is enabled, axis is "Y", and player tracking is enabled.
     */
    private static boolean isYTrackingSpin(HologramData data) {
        return data.spinEnabled
                && "Y".equalsIgnoreCase(data.spinAxis != null ? data.spinAxis : "Y")
                && data.spinTrackPlayer;
    }
    // -- Reflection -------------------------------------------------------------
    @SuppressWarnings("unchecked")
    private static <T> EntityDataAccessor<T> reflectAccessor(Class<?> cls, String fieldName) throws Exception {
        Field f = cls.getDeclaredField(fieldName);
        f.setAccessible(true);
        return (EntityDataAccessor<T>) f.get(null);
    }
}
