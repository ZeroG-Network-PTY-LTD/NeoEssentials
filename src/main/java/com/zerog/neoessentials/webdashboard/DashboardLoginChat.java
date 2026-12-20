package com.zerog.neoessentials.webdashboard;

import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.util.ClickEventCompat;
import com.zerog.neoessentials.util.HoverEventCompat;
import com.zerog.neoessentials.util.MessageUtil;
import com.zerog.neoessentials.webdashboard.security.AuthenticationManager;
import com.zerog.neoessentials.webdashboard.security.MinecraftLogin;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

/**
 * The chat side of the dashboard login: the clickable link from {@code /dashboard} and the
 * Confirm/Deny prompt for a login started on the website. Call from the server thread (from an
 * HTTP thread, wrap in {@code server.execute(...)}).
 */
public final class DashboardLoginChat {

    private DashboardLoginChat() {}

    /** {@code /dashboard}: gives the player a one-time login link, or says why there is none. */
    public static void sendLoginLink(ServerPlayer player) {
        if (!ConfigManager.isWebDashboardEnabled()) {
            player.sendSystemMessage(MessageUtil.component("commands.neoessentials.dashboard.login.not_enabled"));
            return;
        }
        // Build with a dummy token first: this only asks "is there anywhere to send the player".
        if (buildLink("x") == null) {
            player.sendSystemMessage(MessageUtil.component("commands.neoessentials.dashboard.login.not_set_up"));
            return;
        }
        if (!DashboardAPI.getInstance().isRunning()) {
            player.sendSystemMessage(MessageUtil.component("commands.neoessentials.dashboard.login.not_running"));
            return;
        }
        AuthenticationManager auth = AuthenticationManager.getInstance();
        if (!auth.getAccountResolver().hasAccess(player.getUUID())) {
            player.sendSystemMessage(MessageUtil.component("commands.neoessentials.dashboard.login.no_access"));
            return;
        }

        String token = MinecraftLogin.getInstance().issueLinkToken(player.getUUID(), player.getGameProfile().getName());
        String link = buildLink(token);
        auth.logAuditEvent("LINK_ISSUED", player.getGameProfile().getName(), "in-game", "Dashboard login link issued");

        MutableComponent clickable = MessageUtil.component("commands.neoessentials.dashboard.login.link_text")
            .copy()
            .withStyle(s -> s.withClickEvent(ClickEventCompat.create(ClickEvent.Action.OPEN_URL, link)))
            .withStyle(s -> s.withHoverEvent(HoverEventCompat.create(HoverEvent.Action.SHOW_TEXT,
                MessageUtil.component("commands.neoessentials.dashboard.login.link_hover"))));

        player.sendSystemMessage(MessageUtil.component("commands.neoessentials.dashboard.login.header"));
        player.sendSystemMessage(clickable);
        player.sendSystemMessage(MessageUtil.component("commands.neoessentials.dashboard.login.link_note"));
    }

    /** The "Someone wants to log in as you" line with its Confirm and Deny buttons. */
    public static void sendConfirmPrompt(ServerPlayer player, MinecraftLogin.Started started) {
        MutableComponent confirm = MessageUtil.component("commands.neoessentials.dashboard.login.confirm_button")
            .copy()
            .withStyle(s -> s.withClickEvent(ClickEventCompat.create(ClickEvent.Action.RUN_COMMAND,
                "/dashboard confirm " + started.chatId())))
            .withStyle(s -> s.withHoverEvent(HoverEventCompat.create(HoverEvent.Action.SHOW_TEXT,
                MessageUtil.component("commands.neoessentials.dashboard.login.confirm_hover"))));
        MutableComponent deny = MessageUtil.component("commands.neoessentials.dashboard.login.deny_button")
            .copy()
            .withStyle(s -> s.withClickEvent(ClickEventCompat.create(ClickEvent.Action.RUN_COMMAND,
                "/dashboard deny " + started.chatId())))
            .withStyle(s -> s.withHoverEvent(HoverEventCompat.create(HoverEvent.Action.SHOW_TEXT,
                MessageUtil.component("commands.neoessentials.dashboard.login.deny_hover"))));

        MutableComponent line = MessageUtil.component("commands.neoessentials.dashboard.login.confirm_prompt",
            started.matchCode(), started.maskedIp()).copy();
        line.append(Component.literal("  ")).append(confirm).append(Component.literal(" ")).append(deny);
        player.sendSystemMessage(line);
    }

    /** The link for a token, or null when this server has no dashboard to send the player to. */
    private static String buildLink(String token) {
        return MinecraftLogin.buildLoginLink(
            ConfigManager.getExternalDashboardUrl(),
            ConfigManager.getExternalDashboardKeyId(),
            ConfigManager.isDashboardInternalUiEnabled(),
            ConfigManager.getWebDashboardPublicUrl(),
            ConfigManager.getInstance().getWebDashboardBindAddress(),
            ConfigManager.getInstance().getWebDashboardPort(),
            token);
    }
}
