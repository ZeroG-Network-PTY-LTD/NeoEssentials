package com.zerog.neoessentials.crates;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.zerog.neoessentials.api.economy.crate.CrateEvent;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.chat.RichTextFormatter;
import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.crates.CrateBook.Key;
import com.zerog.neoessentials.crates.CrateBook.Opening;
import com.zerog.neoessentials.crates.CrateDefinition.Reward;
import com.zerog.neoessentials.crates.CrateState.Pending;
import com.zerog.neoessentials.crates.gui.OpeningMenu;
import com.zerog.neoessentials.items.ItemSpawnHelper;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.money.api.ApiEvents;
import com.zerog.neoessentials.money.api.Extensions;
import com.zerog.neoessentials.storage.StorageManager;
import com.zerog.neoessentials.util.MessageUtil;
import com.zerog.neoessentials.util.Place;
import com.zerog.neoessentials.util.ResourceUtil;
import com.zerog.neoessentials.util.SaveNow;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The crates as the game sees them: definitions from {@code crates.json}, the {@link Journal}
 * with keys and pending rewards, and the steps that move items. {@link #get()} is null while
 * crates are off, and {@link #offReason()} says why. Everything here runs on the server thread.
 *
 * <p>How an opening goes: {@link #open} spends the key and records the won reward (one journal
 * line), then the opening screen plays. When it ends, or the player closes it, leaves, or the
 * server stops, {@link #handOver} records the hand-over and then gives the reward. A reward that
 * could not be handed over (the server crashed during the animation) is given at the next join.
 *
 * <p>Other mods hear of it through {@link CrateEvent}: {@code Open} before the key is spent (and may
 * stop it), {@code KeyUsed} after, {@code RewardGiven} after each hand-over. Rewards may have parts
 * of types other mods registered ({@link CustomRewards}).
 */
public final class Crates {
    private static final Logger LOGGER = LoggerFactory.getLogger(Crates.class);
    static final Path FOLDER = ResourceUtil.getDataPath("crates");

    private static volatile Crates running;
    private static volatile String offReason = "Crates have not started yet.";

    final MinecraftServer server;
    private final Journal journal;
    final CrateBook book;
    private volatile Map<String, CrateDefinition> crates = Map.of();
    /** Openings whose screen is still playing, by player. */
    private final Map<UUID, OpeningMenu> playing = new HashMap<>();
    private boolean stopping;

    private Crates(MinecraftServer server, Journal journal, CrateBook book) {
        this.server = server;
        this.journal = journal;
        this.book = book;
    }

    public static Crates get() { return running; }
    public static String offReason() { return offReason; }

    // Starting and stopping

    static void start(MinecraftServer server) {
        if (running != null) return;
        if (!ConfigManager.isCratesModuleEnabled()) {
            offReason = "The crates module is turned off in main.json (modules.cratesEnabled).";
            LOGGER.info("Crates are turned off in config");
            return;
        }
        Journal journal = null;
        try {
            journal = new Journal(FOLDER.resolve("journal"), Clock.systemDefaultZone());
            CrateBook book = new CrateBook(journal, new SecureRandom());
            CrateImport.run(StorageManager.getInstance().getStore(), book, journal, FOLDER.resolve("imports"), Clock.systemDefaultZone());
            Crates crates = new Crates(server, journal, book);
            crates.loadDefinitions();
            running = crates;
            offReason = "";
            LOGGER.info("Crates started: {} crates, {} rewards waiting to be handed over, journal in {}",
                crates.crates.size(), journal.state().pending.size(), journal.folder());
        } catch (IOException | RuntimeException e) {
            offReason = "Crates could not start (the journal or the import of the old crate data failed, tried again at the next start): " + e.getMessage();
            LOGGER.error("Crates stay off. {}", offReason, e);
            if (journal != null) {
                try {
                    journal.close();
                } catch (IOException again) {
                    LOGGER.error("Could not close the crate journal", again);
                }
            }
        }
    }

    /** Hands over what is still playing while the players are still here, and takes no new openings. */
    static void stopping() {
        Crates c = running;
        if (c == null) return;
        c.stopping = true;
        for (OpeningMenu menu : List.copyOf(c.playing.values())) c.finish(menu.viewer());
    }

    /** After the players are gone. */
    static void stop() {
        Crates c = running;
        running = null;
        offReason = "The server is stopping.";
        if (c == null) return;
        try {
            c.journal.close();
        } catch (IOException e) {
            LOGGER.error("Could not close the crate journal", e);
        }
    }

    // Definitions

    /**
     * Reads crates.json again. A crate with a custom reward part whose type no installed mod
     * registered, or that the type refuses, is left out too.
     *
     * @return the crates that could not be read, and why
     */
    public List<String> loadDefinitions() {
        List<String> problems = new ArrayList<>();
        Map<String, CrateDefinition> read = CrateDefinition.all(ConfigManager.getInstance().getConfig(ConfigManager.CRATES_CONFIG), problems);
        crates = Map.copyOf(CustomRewards.leaveOutBroken(read, Extensions.current()::crateRewardType, problems));
        for (String p : problems) LOGGER.error("Crate left out: {}", p);
        return problems;
    }

    /**
     * Reads crates.json again and removes the holograms of crates that are gone. Used by
     * {@code /crate admin reload} and {@code /neoe reload}. The caller clears the config cache first.
     *
     * @param by who asked, for the journal
     * @return the crates that could not be read, and why
     */
    public List<String> reload(String by) {
        List<String> problems = loadDefinitions();
        removeOrphanHolograms(by);
        return problems;
    }

    public CrateDefinition crate(String id) { return id == null ? null : crates.get(CrateState.id(id)); }

    public Map<String, CrateDefinition> crates() {
        return new LinkedHashMap<>(crates);
    }

    /**
     * Saves a crate to crates.json, keeping the file's own spelling of the id and the rest of the
     * file. @return false if it could not be saved; nothing changed then
     */
    public boolean save(String id, JsonObject crateJson) {
        CrateDefinition parsed = CrateDefinition.fromJson(id, crateJson);
        JsonObject root = ConfigManager.getInstance().getConfig(ConfigManager.CRATES_CONFIG).deepCopy();
        JsonObject all = root.has("crates") ? root.getAsJsonObject("crates") : new JsonObject();
        String key = id;
        for (String existing : all.keySet()) if (existing.equalsIgnoreCase(id)) key = existing;
        all.add(key, crateJson);
        root.add("crates", all);
        if (!ConfigManager.getInstance().saveConfig(ConfigManager.CRATES_CONFIG, root)) return false;
        Map<String, CrateDefinition> next = new LinkedHashMap<>(crates);
        next.put(parsed.id(), parsed);
        crates = Map.copyOf(next);
        return true;
    }

    /** @return false if there was no such crate or it could not be saved */
    public boolean delete(String id) {
        JsonObject root = ConfigManager.getInstance().getConfig(ConfigManager.CRATES_CONFIG).deepCopy();
        if (crate(id) == null || !root.has("crates")) return false;
        JsonObject kept = new JsonObject();
        for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("crates").entrySet()) {
            if (!e.getKey().equalsIgnoreCase(id)) kept.add(e.getKey(), e.getValue());
        }
        root.add("crates", kept);
        if (!ConfigManager.getInstance().saveConfig(ConfigManager.CRATES_CONFIG, root)) return false;
        Map<String, CrateDefinition> next = new LinkedHashMap<>(crates);
        next.remove(CrateState.id(id));
        crates = Map.copyOf(next);
        return true;
    }

    // Keys

    public int keys(UUID player, String crate) { return book.state().keys(player, crate); }

    /**
     * Gives virtual keys. Works for a crate id that is not configured (yet), as before.
     *
     * @param by   who gave them, for the journal: a player's UUID, "console", "vote"
     * @param note free text, may be empty
     * @return false if it could not be recorded; then nothing was given
     */
    public boolean giveKeys(UUID player, String name, String crate, int amount, String by, String note) {
        try {
            book.giveKeys(player, name, crate, amount, by, note);
            return true;
        } catch (IOException e) {
            LOGGER.error("Could not give {} {} keys to {}", amount, crate, name, e);
            return false;
        }
    }

    /** @return how many keys were taken (up to {@code amount}), or -1 if it could not be recorded */
    public int takeKeys(UUID player, String name, String crate, int amount, String by) {
        try {
            return book.takeKeys(player, name, crate, amount, by);
        } catch (IOException e) {
            LOGGER.error("Could not take {} {} keys from {}", amount, crate, name, e);
            return -1;
        }
    }

    /** Makes key items and gives them. @return false if it could not be recorded; then nothing was given */
    public boolean giveKeyItems(ServerPlayer player, CrateDefinition crate, int amount, String by) {
        String serial;
        try {
            serial = book.mintKeyItems(player.getUUID(), player.getGameProfile().getName(), crate.id(), amount, by);
        } catch (IOException e) {
            LOGGER.error("Could not record {} {} key items for {}", amount, crate.id(), player.getGameProfile().getName(), e);
            return false;
        }
        CrateItems.give(player, CrateItems.keyItem(crate, amount, serial, server.registryAccess()));
        SaveNow.player(player);
        return true;
    }

    // Opening

    /**
     * Opens a crate for a player: with the key item in their main hand if it is one for this
     * crate, else with a virtual key. Tells the player when it can't.
     *
     * @return whether it opened
     */
    public boolean open(ServerPlayer player, CrateDefinition crate, boolean mayUseHeldKey) {
        if (stopping) return false;
        if (playing.containsKey(player.getUUID())) {
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.crate.already_opening"));
            return false;
        }
        ItemStack held = player.getMainHandItem();
        boolean useItem = mayUseHeldKey && crate.id().equals(CrateItems.keyCrate(held));
        Key key = useItem ? new Key.Item(CrateItems.keySerial(held)) : new Key.Virtual();
        CrateEvent.KeyKind keyKind = useItem ? CrateEvent.KeyKind.ITEM : CrateEvent.KeyKind.VIRTUAL;
        CrateEvent.Open asked = new CrateEvent.Open(player, crate.id(), keyKind);
        if (ApiEvents.cancelled(NeoForge.EVENT_BUS, asked)) {
            player.sendSystemMessage(asked.cancelMessage().isEmpty()
                ? MessageUtil.error("commands.neoessentials.crate.open_cancelled") : Component.literal(asked.cancelMessage()));
            return false;
        }
        Opening opening;
        try {
            opening = book.open(player.getUUID(), player.getGameProfile().getName(), crate, key);
        } catch (IOException e) {
            LOGGER.error("Could not record the opening of {} by {}", crate.id(), player.getGameProfile().getName(), e);
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.crate.storage_failed"));
            return false;
        }
        if (opening.refusal() != null) {
            player.sendSystemMessage(switch (opening.refusal()) {
                case NO_REWARDS -> MessageUtil.error("commands.neoessentials.crate.no_rewards", crate.chatName());
                case NO_KEYS -> MessageUtil.error("commands.neoessentials.crate.no_keys", crate.chatName());
                case KEY_USED_UP -> MessageUtil.error("commands.neoessentials.crate.key_used_up");
                case KEY_UNKNOWN -> MessageUtil.error("commands.neoessentials.crate.key_unknown", crate.chatName());
            });
            return false;
        }
        // The key is spent in the journal now, so the item goes in the same tick.
        if (useItem) held.shrink(1);
        ApiEvents.after(NeoForge.EVENT_BUS, new CrateEvent.KeyUsed(player, crate.id(), keyKind, opening.opened().id(), opening.opened().rewardId()));
        OpeningMenu menu;
        try {
            menu = OpeningMenu.open(player, crate, opening.opened(), this);
        } catch (RuntimeException e) {
            LOGGER.error("Could not show the opening screen of {} to {}", crate.id(), player.getGameProfile().getName(), e);
            menu = null;
        }
        if (menu == null) handOver(player, opening.opened(), false);
        else playing.put(player.getUUID(), menu);
        return true;
    }

    /** The opening screen ended, was closed, or the player left: hand the reward over now. */
    public void finish(ServerPlayer player) {
        OpeningMenu menu = playing.remove(player.getUUID());
        if (menu == null) return;
        menu.stopAnimation();
        // After a disconnect the player's data is already saved: leave the reward for the next join.
        if (player.hasDisconnected()) return;
        handOver(player, menu.pending(), false);
    }

    void tick() {
        for (OpeningMenu menu : List.copyOf(playing.values())) menu.tick();
    }

    void joined(ServerPlayer player) {
        List<Pending> waiting = book.state().pending(player.getUUID());
        if (waiting.isEmpty()) return;
        player.sendSystemMessage(MessageUtil.success("commands.neoessentials.crate.pending_delivered", waiting.size()));
        for (Pending p : waiting) handOver(player, p, true);
    }

    void left(ServerPlayer player) {
        // Fired before the player's data is saved, so items given here are kept.
        OpeningMenu menu = playing.remove(player.getUUID());
        if (menu == null) return;
        menu.stopAnimation();
        handOver(player, menu.pending(), false);
    }

    /**
     * Records the hand-over, then gives the reward (item, money, custom parts, commands) and saves
     * the player's file, so a crash can't take back an item the journal says was given. Money or
     * custom parts that can't be given now are recorded as owed and given at the next join.
     */
    void handOver(ServerPlayer player, Pending p, boolean earlier) {
        String name = player.getGameProfile().getName();
        try {
            if (book.deliver(p.id(), name, "crates") == null) return;
        } catch (IOException e) {
            LOGGER.error("Could not record the hand-over of crate reward #{} to {}; it stays waiting for the next join", p.id(), name, e);
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.crate.reward_later", chatName(p.crate())));
            return;
        }
        Reward reward = Reward.fromJson(p.reward(), p.rewardId());
        List<String> what = new ArrayList<>();
        // What the player is told they won: every part except commands, which may name ranks or
        // permissions. A reward of only commands is shown by its id, as before.
        List<String> shown = new ArrayList<>();

        if (reward.hasItem()) {
            ItemStack stack = CrateItems.stack(reward.item(), server.registryAccess());
            ItemSpawnHelper.SpawnResult allowed = stack.isEmpty() ? null : ItemSpawnHelper.canSpawnItem(player, stack);
            if (allowed == null) {
                what.add("item " + reward.item().get("item").getAsString() + " NOT given: not a known item");
            } else if (!allowed.isSuccess()) {
                player.sendSystemMessage(MessageUtil.error("commands.neoessentials.crate.reward_item_denied", allowed.getErrorMessage()));
                what.add(stack.getCount() + "x " + stack.getHoverName().getString() + " withheld: " + allowed.getErrorMessage());
            } else {
                String itemName = stack.getCount() + "x " + stack.getHoverName().getString();
                shown.add(itemName);
                int dropped = CrateItems.give(player, stack);
                what.add(itemName + (dropped > 0 ? " (" + dropped + " dropped, inventory full)" : ""));
            }
        }
        if (reward.money() != null) {
            String paid = payMoney(player, p, reward.money());
            what.add(paid);
            // Money that was not paid starts with "money ...": the player gets the money_owed
            // message for it instead, so it is not listed as won.
            if (!paid.startsWith("money ")) shown.add(paid);
        }
        for (JsonObject part : reward.custom()) {
            what.add(CustomRewards.give(player, p, part, earlier, Extensions.current()::crateRewardType, book));
            shown.add(CustomRewards.forPlayer(part));
        }
        for (String command : reward.commands()) {
            String line = (command.startsWith("/") ? command.substring(1) : command).replace("{player}", name);
            try {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), line);
                what.add("ran /" + line);
            } catch (RuntimeException e) {
                LOGGER.error("Crate reward command failed: /{}", line, e);
                what.add("FAILED /" + line);
            }
        }
        // The item, and anything the commands gave.
        SaveNow.player(player);
        if (reward.broadcastRare()) {
            String template = !reward.broadcastMessage().isEmpty() ? reward.broadcastMessage()
                : "&6{player} &7received a rare reward from &6" + chatName(p.crate()) + "&7!";
            Component message = RichTextFormatter.processTablistText(template.replace("{player}", name));
            for (ServerPlayer other : server.getPlayerList().getPlayers()) other.sendSystemMessage(message);
        }
        CrateDefinition crate = crate(p.crate());
        player.sendSystemMessage(MessageUtil.success("commands.neoessentials.crate.opened", crate != null ? crate.displayName() : p.crate(),
            shown.isEmpty() ? reward.id() : String.join(" + ", shown)));
        try {
            book.given(p, name, what.isEmpty() ? "nothing" : String.join("; ", what));
        } catch (IOException e) {
            LOGGER.error("Could not write what crate reward #{} gave: {}", p.id(), what, e);
        }
        LOGGER.info("{} received crate reward #{} ({} / {}){}: {}", name, p.id(), p.crate(), p.rewardId(), earlier ? " won earlier" : "", what);
        ApiEvents.after(NeoForge.EVENT_BUS, new CrateEvent.RewardGiven(player, p.crate(), p.id(), p.rewardId(), what, earlier));
    }

    /** @return what happened, for the journal */
    private String payMoney(ServerPlayer player, Pending p, BigDecimal money) {
        Economy economy = Economy.get();
        String problem;
        if (economy == null) {
            problem = "economy off: " + Economy.offReason();
        } else {
            long units;
            try {
                units = economy.currency().toUnitsRounded(money);
            } catch (ArithmeticException tooLarge) {
                units = -1;
            }
            if (units < 0) {
                LOGGER.error("Crate {} reward {} has money {}, which is not an amount that can be paid", p.crate(), p.rewardId(), money.toPlainString());
                return "money " + money.toPlainString() + " is not a usable amount, not paid";
            }
            if (units == 0) {
                player.sendSystemMessage(MessageUtil.warning("commands.neoessentials.crate.money_too_small", money.toPlainString()));
                return "money " + money.toPlainString() + " rounds to nothing, not paid";
            }
            // A player without an account gets one with the payment, so a refused payment opens nothing.
            PaymentResult result = economy.grant(player.getUUID(), units, "crate.reward", "crates",
                "Crate " + p.crate() + ", reward " + p.rewardId() + ", opening #" + p.id());
            if (result.ok()) return economy.format(units);
            if (result instanceof PaymentResult.Unconfirmed u) {
                // The bank settles it and tells the admins; paying again could pay twice.
                Economy.adminNotice("Crate reward #" + p.id() + " for " + player.getGameProfile().getName() + ": payment #"
                    + u.transaction().seq() + " of " + economy.format(units) + " was not confirmed by the database");
                return economy.format(units) + " (payment #" + u.transaction().seq() + " not confirmed yet)";
            }
            problem = "refused: " + result;
        }
        JsonObject rest = new JsonObject();
        rest.addProperty("id", p.rewardId());
        rest.addProperty("money", money.toPlainString());
        try {
            book.owe(p, rest, problem);
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.crate.money_owed", money.toPlainString()));
            return "money " + money.toPlainString() + " NOT paid (" + problem + "), owed until the next join";
        } catch (IOException e) {
            LOGGER.error("Could not record crate money {} owed to {} for reward #{}", money, player.getGameProfile().getName(), p.id(), e);
            Economy.adminNotice("Crate reward #" + p.id() + " still owes " + player.getGameProfile().getName() + " " + money.toPlainString()
                + " (" + problem + "); recording it failed: " + e.getMessage());
            return "money " + money.toPlainString() + " NOT paid (" + problem + ") and could not be recorded as owed";
        }
    }

    private String chatName(String crateId) {
        CrateDefinition crate = crate(crateId);
        return crate != null ? crate.chatName() : crateId;
    }

    // Crate blocks

    static Place place(ServerLevel level, BlockPos pos) {
        return new Place(level.dimension().location().toString(), pos.getX(), pos.getY(), pos.getZ());
    }

    /** The crate a block is, or null. */
    public CrateDefinition crateAt(ServerLevel level, BlockPos pos) {
        CrateState.Block block = book.state().block(place(level, pos).toString());
        return block == null ? null : crate(block.crate());
    }

    /** @return false if it could not be recorded */
    public boolean setBlock(ServerLevel level, BlockPos pos, CrateDefinition crate, String by) {
        Place place = place(level, pos);
        CrateState.Block old = book.state().block(place.toString());
        String hologram = CrateHolograms.show(crate, level, pos, old == null ? "" : old.hologram());
        try {
            book.setBlock(place, crate.id(), hologram, by);
            return true;
        } catch (IOException e) {
            LOGGER.error("Could not record crate block {} at {}", crate.id(), place, e);
            return false;
        }
    }

    /** @return false if there was no crate block there or it could not be recorded */
    public boolean removeBlock(ServerLevel level, BlockPos pos, String by) {
        Place place = place(level, pos);
        CrateState.Block old = book.state().block(place.toString());
        try {
            if (!book.removeBlock(place, by)) return false;
        } catch (IOException e) {
            LOGGER.error("Could not record the removal of the crate block at {}", place, e);
            return false;
        }
        CrateHolograms.remove(server, old.hologram());
        return true;
    }

    /**
     * Removes the holograms of crate blocks whose crate is gone. The blocks themselves stay, and
     * work again if the crate comes back, as before.
     */
    public void removeOrphanHolograms(String by) {
        for (Map.Entry<String, CrateState.Block> e : book.state().blocks().entrySet()) {
            CrateState.Block b = e.getValue();
            if (b.hologram().isEmpty() || crate(b.crate()) != null) continue;
            CrateHolograms.remove(server, b.hologram());
            try {
                book.setBlock(Place.parse(e.getKey()).orElseThrow(), b.crate(), "", by);
            } catch (IOException ex) {
                LOGGER.error("Could not record that the hologram of the crate block at {} was removed", e.getKey(), ex);
            }
        }
    }

    public Path journalFolder() { return journal.folder(); }
}
