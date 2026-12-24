package com.zerog.neoessentials.crates.gui;

import com.zerog.neoessentials.chat.RichTextFormatter;
import com.zerog.neoessentials.crates.CrateDefinition;
import com.zerog.neoessentials.crates.CrateDefinition.Reward;
import com.zerog.neoessentials.crates.CrateState.Pending;
import com.zerog.neoessentials.crates.Crates;
import com.zerog.neoessentials.crates.GhostSweeper;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The screen that reveals a won reward. The reward is already chosen and recorded when it opens,
 * so nothing here can change it: it only plays the animation, driven by server ticks, and asks
 * {@link Crates#finish} to hand the reward over at the end or when the screen is closed early.
 */
public final class OpeningMenu extends CrateScreen {
    private static final int REEL_LENGTH = 45;
    /** Where the won reward sits in the reel, with a few more after it so the strip doesn't end on it. */
    private static final int TARGET = 40;
    private static final int FLICKERS = 10;
    private static final int[] FLICKER_SLOTS = {20, 21, 22, 23, 24, 29, 30, 31, 32, 33};

    private final CrateDefinition crate;
    private final Pending pending;
    private final Crates crates;
    private final ItemStack won;
    private final List<ItemStack> reel = new ArrayList<>();
    private int ticks;
    private int nextStep;
    private int step;
    private int delay = 1;
    private boolean ended;

    private OpeningMenu(int id, ServerPlayer viewer, CrateDefinition crate, Pending pending, Crates crates) {
        super(id, viewer);
        this.crate = crate;
        this.pending = pending;
        this.crates = crates;
        this.won = RewardIcons.icon(Reward.fromJson(pending.reward(), pending.rewardId()), viewer.level().getServer().registryAccess());
        if (crate.animation() == CrateDefinition.Animation.ROULETTE) {
            for (int i = 0; i < REEL_LENGTH; i++) reel.add(i == TARGET ? won : randomIcon());
        }
    }

    /** Opens the screen. @return null if it could not be shown; hand the reward over right away then */
    public static OpeningMenu open(ServerPlayer player, CrateDefinition crate, Pending pending, Crates crates) {
        OpeningMenu[] made = {null};
        Component title = RichTextFormatter.processTablistText(MessageUtil.localize("commands.neoessentials.crate.gui.opening_title", crate.displayName()));
        OptionalInt shown = player.openMenu(new SimpleMenuProvider((id, inventory, p) -> made[0] = new OpeningMenu(id, player, crate, pending, crates), title));
        return shown.isPresent() ? made[0] : null;
    }

    public ServerPlayer viewer() { return viewer; }
    public Pending pending() { return pending; }

    /** Called every server tick while the reward is not handed over yet. */
    public void tick() {
        if (ended) return;
        ticks++;
        switch (crate.animation()) {
            case INSTANT -> end();
            case SEQUENTIAL -> {
                if (ticks % 3 != 0) return;
                step++;
                ItemStack shown = step >= FLICKERS ? won : randomIcon();
                for (int slot : FLICKER_SLOTS) display.forceSetItem(slot, shown);
                broadcastChanges();
                if (step >= FLICKERS) end();
            }
            case ROULETTE -> {
                if (ticks < nextStep) return;
                for (int i = 0; i < 9; i++) {
                    int at = step - 4 + i;
                    display.forceSetItem(9 + i, at >= 0 && at < reel.size() ? reel.get(at) : ItemStack.EMPTY);
                }
                broadcastChanges();
                if (step >= TARGET) {
                    end();
                    return;
                }
                // Slows down over the last steps before the won reward.
                if (TARGET - step <= 8) delay = Math.min(delay + 1, 8);
                nextStep = ticks + delay;
                step++;
            }
        }
    }

    private void end() {
        for (int i = 0; i < 54; i++) display.forceSetItem(i, ItemStack.EMPTY);
        display.forceSetItem(22, won);
        broadcastChanges();
        crates.finish(viewer);
    }

    /** Stops the animation; the reward is being handed over. */
    public void stopAnimation() { ended = true; }

    private ItemStack randomIcon() {
        List<Reward> rewards = crate.rewards();
        if (rewards.isEmpty()) return won;
        return RewardIcons.icon(rewards.get(ThreadLocalRandom.current().nextInt(rewards.size())), viewer.level().getServer().registryAccess());
    }

    @Override public void clicked(int slot, int button, ContainerInput type, Player player) {
        // Only to watch.
    }

    @Override public void removed(Player player) {
        super.removed(player);
        if (!ended) crates.finish(viewer);
        GhostSweeper.closed(viewer);
    }
}
