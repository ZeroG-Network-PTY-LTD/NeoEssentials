package com.zerog.neoessentials.crates.commands;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.zerog.neoessentials.api.permissions.PermissionAPI;
import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.crates.CrateDefinition;
import com.zerog.neoessentials.crates.CrateItems;
import com.zerog.neoessentials.crates.Crates;
import com.zerog.neoessentials.crates.gui.PreviewMenu;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * {@code /crate}: list, open, preview, keys, and for admins {@code key give|take|giveitem} and
 * {@code admin create|delete|addreward|setanimation|setkey|setchatname|setkeyname|setblock|removeblock|reload}.
 * Names, arguments, permission nodes and messages are the same as before the rewrite.
 */
public final class CrateCommands {
    private static final String OPEN = "neoessentials.crate.open";
    private static final String PREVIEW = "neoessentials.crate.preview";
    private static final String ADMIN = "neoessentials.crate.admin";

    private static final SuggestionProvider<CommandSourceStack> CRATES = (ctx, builder) -> {
        Crates crates = Crates.get();
        return SharedSuggestionProvider.suggest(crates == null ? List.of() : crates.crates().keySet(), builder);
    };
    private static final SuggestionProvider<CommandSourceStack> PLAYERS = (ctx, builder) ->
        SharedSuggestionProvider.suggest(ctx.getSource().getServer().getPlayerNames(), builder);

    private CrateCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (!ConfigManager.isCratesModuleEnabled()) return;
        dispatcher.register(Commands.literal("crate")
            // Anyone with a crate permission sees /crate; each part checks its own node below, so a
            // player with preview but not open can still use /crate preview (#156).
            .requires(anyOf(OPEN, PREVIEW, ADMIN))
            .executes(ctx -> list(ctx.getSource()))
            .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
            .then(Commands.literal("open").requires(allowed(OPEN)).then(crateArg().executes(ctx -> open(ctx.getSource(), crateName(ctx)))))
            .then(Commands.literal("preview").requires(allowed(PREVIEW)).then(crateArg().executes(ctx -> preview(ctx.getSource(), crateName(ctx)))))
            .then(Commands.literal("keys")
                .executes(ctx -> keys(ctx.getSource(), null))
                .then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYERS)
                    .executes(ctx -> keys(ctx.getSource(), StringArgumentType.getString(ctx, "player")))))
            .then(Commands.literal("key").requires(allowed(ADMIN))
                .then(keyCommand("give", (ctx) -> giveKeys(ctx.getSource(), player(ctx), crateName(ctx), amount(ctx))))
                .then(keyCommand("take", (ctx) -> takeKeys(ctx.getSource(), player(ctx), crateName(ctx), amount(ctx))))
                .then(keyCommand("giveitem", (ctx) -> giveKeyItems(ctx.getSource(), player(ctx), crateName(ctx), amount(ctx)))))
            .then(Commands.literal("admin").requires(allowed(ADMIN))
                .then(Commands.literal("create").then(Commands.argument("id", StringArgumentType.word())
                    .then(Commands.argument("displayName", StringArgumentType.greedyString())
                        .executes(ctx -> create(ctx.getSource(), StringArgumentType.getString(ctx, "id"), StringArgumentType.getString(ctx, "displayName"))))))
                .then(Commands.literal("delete").then(crateArg().executes(ctx -> delete(ctx.getSource(), crateName(ctx)))))
                .then(Commands.literal("addreward").then(crateArg().then(Commands.argument("weight", DoubleArgumentType.doubleArg(0.01))
                    .executes(ctx -> addReward(ctx.getSource(), crateName(ctx), DoubleArgumentType.getDouble(ctx, "weight"))))))
                .then(Commands.literal("setanimation").then(crateArg().then(Commands.argument("animation", StringArgumentType.word())
                    .executes(ctx -> setAnimation(ctx.getSource(), crateName(ctx), StringArgumentType.getString(ctx, "animation"))))))
                .then(Commands.literal("setkey").then(crateArg().executes(ctx -> setKey(ctx.getSource(), crateName(ctx)))))
                .then(Commands.literal("setchatname").then(crateArg().then(Commands.argument("name", StringArgumentType.greedyString())
                    .executes(ctx -> setName(ctx.getSource(), crateName(ctx), "chatDisplayName", StringArgumentType.getString(ctx, "name"))))))
                .then(Commands.literal("setkeyname").then(crateArg().then(Commands.argument("name", StringArgumentType.greedyString())
                    .executes(ctx -> setName(ctx.getSource(), crateName(ctx), "crateKeyDisplayName", StringArgumentType.getString(ctx, "name"))))))
                .then(Commands.literal("setblock").then(crateArg().executes(ctx -> setBlock(ctx.getSource(), crateName(ctx)))))
                .then(Commands.literal("removeblock").executes(ctx -> removeBlock(ctx.getSource())))
                .then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource())))));
    }

    private interface Run { int run(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException; }

    private static LiteralArgumentBuilder<CommandSourceStack> keyCommand(String name, Run run) {
        return Commands.literal(name).then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYERS)
            .then(crateArg().then(Commands.argument("amount", IntegerArgumentType.integer(1)).executes(run::run))));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> crateArg() {
        return Commands.argument("crate", StringArgumentType.word()).suggests(CRATES);
    }

    private static String crateName(CommandContext<CommandSourceStack> ctx) { return StringArgumentType.getString(ctx, "crate"); }
    private static String player(CommandContext<CommandSourceStack> ctx) { return StringArgumentType.getString(ctx, "player"); }
    private static int amount(CommandContext<CommandSourceStack> ctx) { return IntegerArgumentType.getInteger(ctx, "amount"); }

    private static Predicate<CommandSourceStack> allowed(String node) {
        return source -> source.getPlayer() == null || PermissionAPI.hasPermission(source.getPlayer().getUUID(), node);
    }

    private static Predicate<CommandSourceStack> anyOf(String... nodes) {
        return source -> {
            if (source.getPlayer() == null) return true;
            for (String node : nodes) if (PermissionAPI.hasPermission(source.getPlayer().getUUID(), node)) return true;
            return false;
        };
    }

    /** Who did it, for the journal: a player's UUID, else the source's name such as "Server". */
    private static String by(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        return player != null ? player.getUUID().toString() : source.getTextName();
    }

    /** The running crates, or null after telling the source why they are off. */
    private static Crates crates(CommandSourceStack source) {
        Crates crates = Crates.get();
        if (crates == null) source.sendFailure(MessageUtil.error("commands.neoessentials.crate.off", Crates.offReason()));
        return crates;
    }

    /** The crate, or null after telling the source there is none by that name. */
    private static CrateDefinition crate(CommandSourceStack source, Crates crates, String id) {
        CrateDefinition crate = crates.crate(id);
        if (crate == null) source.sendFailure(MessageUtil.error("commands.neoessentials.crate.not_found", id));
        return crate;
    }

    private static ServerPlayer self(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) source.sendFailure(MessageUtil.error("commands.neoessentials.general.player_only"));
        return player;
    }

    private static ServerPlayer online(CommandSourceStack source, String name) {
        ServerPlayer player = source.getServer().getPlayerList().getPlayerByName(name);
        if (player == null) source.sendFailure(MessageUtil.error("commands.neoessentials.general.player_not_found", name));
        return player;
    }

    // Players

    private static int list(CommandSourceStack source) {
        Crates crates = crates(source);
        if (crates == null) return 0;
        var ids = crates.crates().keySet();
        String text = ids.isEmpty() ? "§7(none)" : "§e" + String.join("§7, §e", ids);
        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.crate.list", text), false);
        return 1;
    }

    /** Opens with a virtual key; a key item opens a crate block instead, as before. */
    private static int open(CommandSourceStack source, String id) {
        Crates crates = crates(source);
        if (crates == null) return 0;
        CrateDefinition crate = crate(source, crates, id);
        ServerPlayer player = crate == null ? null : self(source);
        if (player == null) return 0;
        if (ConfigManager.isPermissionBasedCrateOpen() && !PermissionAPI.hasPermission(player.getUUID(), "neoessentials.crate.open." + crate.id())) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.crate.no_permission_specific", crate.chatName()));
            return 0;
        }
        return crates.open(player, crate, false) ? 1 : 0;
    }

    private static int preview(CommandSourceStack source, String id) {
        Crates crates = crates(source);
        if (crates == null) return 0;
        CrateDefinition crate = crate(source, crates, id);
        ServerPlayer player = crate == null ? null : self(source);
        if (player == null) return 0;
        PreviewMenu.open(player, crate);
        return 1;
    }

    private static int keys(CommandSourceStack source, String name) {
        Crates crates = crates(source);
        if (crates == null) return 0;
        ServerPlayer target = name == null ? self(source) : online(source, name);
        if (target == null) return 0;
        // Someone else's keys need the admin node.
        ServerPlayer asking = source.getPlayer();
        if (asking != null && !asking.getUUID().equals(target.getUUID()) && !PermissionAPI.hasPermission(asking.getUUID(), ADMIN)) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.general.no_permission"));
            return 0;
        }
        if (crates.crates().isEmpty()) {
            source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.crate.keys_none_configured"), false);
            return 1;
        }
        String shownName = target.getGameProfile().getName();
        source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.crate.keys_header", shownName), false);
        for (CrateDefinition crate : crates.crates().values()) {
            int keys = crates.keys(target.getUUID(), crate.id());
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.crate.keys_line", crate.chatName(), keys), false);
        }
        return 1;
    }

    // Keys

    private static int giveKeys(CommandSourceStack source, String name, String id, int amount) {
        Crates crates = crates(source);
        if (crates == null) return 0;
        CrateDefinition crate = crate(source, crates, id);
        ServerPlayer target = crate == null ? null : online(source, name);
        if (target == null) return 0;
        if (!crates.giveKeys(target.getUUID(), target.getGameProfile().getName(), crate.id(), amount, by(source), "")) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.crate.storage_failed"));
            return 0;
        }
        source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.crate.keys_given", amount, crate.chatName(), name), true);
        return 1;
    }

    private static int takeKeys(CommandSourceStack source, String name, String id, int amount) {
        Crates crates = crates(source);
        if (crates == null) return 0;
        CrateDefinition crate = crate(source, crates, id);
        ServerPlayer target = crate == null ? null : online(source, name);
        if (target == null) return 0;
        int taken = crates.takeKeys(target.getUUID(), target.getGameProfile().getName(), crate.id(), amount, by(source));
        if (taken < 0) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.crate.storage_failed"));
            return 0;
        }
        if (taken == 0) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.crate.keys_none_to_take", name, crate.chatName()));
            return 0;
        }
        if (taken < amount) {
            source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.crate.keys_taken_all", taken, crate.chatName(), name), true);
            return 1;
        }
        source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.crate.keys_taken", taken, crate.chatName(), name), true);
        return 1;
    }

    private static int giveKeyItems(CommandSourceStack source, String name, String id, int amount) {
        Crates crates = crates(source);
        if (crates == null) return 0;
        CrateDefinition crate = crate(source, crates, id);
        ServerPlayer target = crate == null ? null : online(source, name);
        if (target == null) return 0;
        if (!crates.giveKeyItems(target, crate, amount, by(source))) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.crate.storage_failed"));
            return 0;
        }
        source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.crate.key_item_given", amount, crate.chatName(), name), true);
        return 1;
    }

    // Admin

    private static int create(CommandSourceStack source, String id, String displayName) {
        Crates crates = crates(source);
        if (crates == null) return 0;
        if (crates.crate(id) != null) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.crate.already_exists", id));
            return 0;
        }
        JsonObject json = new JsonObject();
        json.addProperty("displayName", displayName);
        json.addProperty("block", "minecraft:chest");
        json.addProperty("animation", "sequential");
        JsonObject key = new JsonObject();
        key.addProperty("item", "minecraft:tripwire_hook");
        key.addProperty("count", 1);
        json.add("keyItem", key);
        json.add("rewards", new JsonArray());
        if (!crates.save(id, json)) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.crate.save_failed", id));
            return 0;
        }
        source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.crate.created", id), false);
        return 1;
    }

    private static int delete(CommandSourceStack source, String id) {
        Crates crates = crates(source);
        if (crates == null) return 0;
        if (crates.crate(id) == null) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.crate.not_found", id));
            return 0;
        }
        if (!crates.delete(id)) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.crate.save_failed", id));
            return 0;
        }
        crates.removeOrphanHolograms(by(source));
        source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.crate.deleted", id), false);
        return 1;
    }

    private static int addReward(CommandSourceStack source, String id, double weight) {
        ServerPlayer player = self(source);
        ItemStack held = player == null ? null : held(source, player);
        if (held == null) return 0;
        return edit(source, id, (crate, json) -> {
            JsonObject reward = new JsonObject();
            reward.addProperty("id", HexFormat.of().toHexDigits(ThreadLocalRandom.current().nextInt()));
            reward.addProperty("weight", weight);
            reward.add("item", CrateItems.json(held, source.getServer().registryAccess()));
            reward.addProperty("broadcastRare", false);
            if (!json.has("rewards")) json.add("rewards", new JsonArray());
            json.getAsJsonArray("rewards").add(reward);
        }, crate -> MessageUtil.success("commands.neoessentials.crate.reward_added", crate.chatName()));
    }

    private static int setAnimation(CommandSourceStack source, String id, String animation) {
        String parsed = CrateDefinition.Animation.parse(animation).name().toLowerCase(Locale.ROOT);
        return edit(source, id, (crate, json) -> json.addProperty("animation", parsed),
            crate -> MessageUtil.success("commands.neoessentials.crate.animation_set", crate.chatName(), parsed));
    }

    private static int setKey(CommandSourceStack source, String id) {
        ServerPlayer player = self(source);
        ItemStack held = player == null ? null : held(source, player);
        if (held == null) return 0;
        return edit(source, id, (crate, json) -> json.add("keyItem", CrateItems.json(held, source.getServer().registryAccess())),
            crate -> MessageUtil.success("commands.neoessentials.crate.key_item_set", crate.chatName()));
    }

    private static int setName(CommandSourceStack source, String id, String field, String name) {
        return edit(source, id, (crate, json) -> json.addProperty(field, name), crate -> field.equals("chatDisplayName")
            ? MessageUtil.success("commands.neoessentials.crate.chat_name_set", crate.chatName())
            : MessageUtil.success("commands.neoessentials.crate.key_name_set", crate.keyName()));
    }

    private interface Change { void apply(CrateDefinition crate, JsonObject json); }

    /** Changes a copy of the crate's JSON and saves it; the running crate changes only if the save worked. */
    private static int edit(CommandSourceStack source, String id, Change change, java.util.function.Function<CrateDefinition, net.minecraft.network.chat.Component> done) {
        Crates crates = crates(source);
        if (crates == null) return 0;
        CrateDefinition crate = crate(source, crates, id);
        if (crate == null) return 0;
        JsonObject json = crate.json().deepCopy();
        change.apply(crate, json);
        if (!crates.save(crate.id(), json)) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.crate.save_failed", id));
            return 0;
        }
        CrateDefinition saved = crates.crate(crate.id());
        source.sendSuccess(() -> done.apply(saved), false);
        return 1;
    }

    private static ItemStack held(CommandSourceStack source, ServerPlayer player) {
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.crate.hold_item"));
            return null;
        }
        return held.copy();
    }

    private static int setBlock(CommandSourceStack source, String id) {
        Crates crates = crates(source);
        if (crates == null) return 0;
        CrateDefinition crate = crate(source, crates, id);
        ServerPlayer player = crate == null ? null : self(source);
        if (player == null) return 0;
        BlockPos pos = lookingAt(source, player);
        if (pos == null) return 0;
        if (!crates.setBlock((ServerLevel) player.level(), pos, crate, by(source))) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.crate.storage_failed"));
            return 0;
        }
        source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.crate.block_set", crate.chatName()), false);
        return 1;
    }

    private static int removeBlock(CommandSourceStack source) {
        Crates crates = crates(source);
        ServerPlayer player = crates == null ? null : self(source);
        if (player == null) return 0;
        BlockPos pos = lookingAt(source, player);
        if (pos == null) return 0;
        if (!crates.removeBlock((ServerLevel) player.level(), pos, by(source))) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.crate.no_block_in_sight"));
            return 0;
        }
        source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.crate.block_removed"), false);
        return 1;
    }

    private static BlockPos lookingAt(CommandSourceStack source, ServerPlayer player) {
        HitResult hit = player.pick(6.0, 0f, false);
        if (hit.getType() != HitResult.Type.BLOCK) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.crate.no_block_in_sight"));
            return null;
        }
        return ((BlockHitResult) hit).getBlockPos();
    }

    private static int reload(CommandSourceStack source) {
        Crates crates = crates(source);
        if (crates == null) return 0;
        ConfigManager.getInstance().clearCache();
        List<String> problems = crates.reload(by(source));
        source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.crate.reloaded"), false);
        Consumer<String> tell = p -> source.sendFailure(MessageUtil.error("commands.neoessentials.crate.left_out", p));
        problems.forEach(tell);
        return 1;
    }
}
