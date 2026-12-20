package com.zerog.neoessentials.commands.utility;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.zerog.neoessentials.util.MessageUtil;
import com.zerog.neoessentials.util.PermissionValidator;
import com.zerog.neoessentials.webdashboard.DashboardAPI;
import com.zerog.neoessentials.webdashboard.DashboardLifecycleManager;
import com.zerog.neoessentials.api.permissions.PermissionAPI;
import com.zerog.neoessentials.webdashboard.DashboardLoginChat;
import com.zerog.neoessentials.webdashboard.security.AuthenticationManager;
import com.zerog.neoessentials.webdashboard.security.DashboardAccountResolver;
import com.zerog.neoessentials.webdashboard.security.MinecraftLogin;
import com.zerog.neoessentials.webdashboard.security.ApiKeyManager;
import com.zerog.neoessentials.webdashboard.security.User;
import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.logging.LogCategory;
import com.zerog.neoessentials.logging.NeoLog;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * The {@code /dashboard} command.
 *
 * <p>For players (permission {@code neoessentials.dashboard.access}):
 * <ul>
 *   <li>{@code /dashboard}: a clickable one-time login link (valid 5 minutes).</li>
 *   <li>{@code /dashboard confirm <id>} and {@code /dashboard deny <id>}: run by the chat
 *       buttons when someone logs in from the website. Hidden: no help or tab suggestions.</li>
 * </ul>
 *
 * <p>For admins (permission {@code neoessentials.admin.dashboard}, unchanged):
 * <ul>
 *   <li>{@code /dashboard status | start | stop | restart | url}: manage the REST API server.</li>
 *   <li>{@code /dashboard pair "<dashboardUrl>" <code>}: pair with an external dashboard (see
 *       {@link com.zerog.neoessentials.webdashboard.security.DashboardUserSyncWebhook}). The URL
 *       must be quoted: Brigadier's unquoted strings cannot contain ':' or '/'.</li>
 *   <li>{@code /dashboard unpair}: clear the pairing and revoke its API key.</li>
 * </ul>
 */
public class DashboardCommand {
    private static final Logger LOGGER = LoggerFactory.getLogger(DashboardCommand.class);
    private static final Gson GSON = new Gson();
    private static final HttpClient PAIR_CLIENT = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(8))
        .build();

    /** Admins keep the same permission as before. */
    private static boolean isAdmin(CommandSourceStack source) {
        return PermissionValidator.validateAdminPermission(source, "neoessentials.admin.dashboard").hasPermission();
    }

    /** A player allowed to use the dashboard at all. */
    private static boolean hasDashboardAccess(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        return player != null && PermissionAPI.hasPermission(player.getUUID(), DashboardAccountResolver.NODE_ACCESS);
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (!ConfigManager.getInstance().isCommandEnabled("dashboard")) {
            return;
        }
        dispatcher.register(Commands.literal("dashboard")
            .requires(source -> hasDashboardAccess(source) || isAdmin(source))
            .executes(DashboardCommand::sendLoginLink)
            // "/dashboard link" and "/dashboard login" do the same as bare "/dashboard": players
            // guess these words, so they should not hit "unknown command".
            .then(Commands.literal("link")
                .executes(DashboardCommand::sendLoginLink))
            .then(Commands.literal("login")
                .executes(DashboardCommand::sendLoginLink))
            .then(Commands.literal("start")
                .requires(DashboardCommand::isAdmin)
                .executes(DashboardCommand::startDashboard))
            .then(Commands.literal("stop")
                .requires(DashboardCommand::isAdmin)
                .executes(DashboardCommand::stopDashboard))
            .then(Commands.literal("restart")
                .requires(DashboardCommand::isAdmin)
                .executes(DashboardCommand::restartDashboard))
            .then(Commands.literal("status")
                .requires(DashboardCommand::isAdmin)
                .executes(DashboardCommand::showStatus))
            .then(Commands.literal("url")
                .requires(DashboardCommand::isAdmin)
                .executes(DashboardCommand::showUrl))
            .then(Commands.literal("pair")
                .requires(source -> isAdmin(source) && PermissionValidator.validatePermission(source, "neoessentials.dashboard.pair").hasPermission())
                .then(Commands.argument("dashboardUrl", StringArgumentType.string())
                    .then(Commands.argument("code", StringArgumentType.word())
                        .executes(ctx -> pair(ctx,
                            StringArgumentType.getString(ctx, "dashboardUrl"),
                            StringArgumentType.getString(ctx, "code"))))))
            .then(Commands.literal("unpair")
                .requires(source -> isAdmin(source) && PermissionValidator.validatePermission(source, "neoessentials.dashboard.pair").hasPermission())
                .executes(DashboardCommand::unpair))
            // Hidden: "/dashboard confirm <id>" and "/dashboard deny <id>", run by the chat
            // buttons. They are plain word arguments with no suggestions (not literals), so
            // tab completion and help never offer them. Anything else typed here is rejected.
            .then(Commands.argument("answer", StringArgumentType.word())
                .suggests((context, builder) -> builder.buildFuture())
                .requires(CommandSourceStack::isPlayer)
                .then(Commands.argument("id", StringArgumentType.word())
                    .suggests((context, builder) -> builder.buildFuture())
                    .executes(DashboardCommand::answerLoginPrompt)))
        );
        NeoLog.debug(LOGGER, LogCategory.COMMANDS, "Registered /dashboard command");
    }

    // ── Player login ───────────────────────────────────────────────────────────

    private static int sendLoginLink(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(MessageUtil.component("commands.neoessentials.dashboard.login.players_only"));
            return 0;
        }
        DashboardLoginChat.sendLoginLink(player);
        return 1;
    }

    /** The Confirm/Deny chat buttons. Only the player the request is for can answer it. */
    private static int answerLoginPrompt(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayer();
        String word = StringArgumentType.getString(ctx, "answer").toLowerCase(java.util.Locale.ROOT);
        boolean approve = word.equals("confirm");
        if (player == null || (!approve && !word.equals("deny"))) {
            source.sendFailure(Component.literal("Unknown or incomplete command"));
            return 0;
        }

        String name = player.getGameProfile().getName();
        MinecraftLogin.Answer answer = MinecraftLogin.getInstance()
            .answer(player.getUUID(), StringArgumentType.getString(ctx, "id"), approve);
        AuthenticationManager audit = AuthenticationManager.getInstance();
        switch (answer) {
            case CONFIRMED:
                audit.logAuditEvent("CONFIRM_APPROVED", name, "in-game", "Player confirmed a website login");
                source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.login.confirmed"), false);
                return 1;
            case DENIED:
                audit.logAuditEvent("CONFIRM_DENIED", name, "in-game", "Player denied a website login");
                source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.login.denied"), false);
                return 1;
            case EXPIRED:
                source.sendFailure(MessageUtil.component("commands.neoessentials.dashboard.login.confirm_expired"));
                return 0;
            default:
                source.sendFailure(MessageUtil.component("commands.neoessentials.dashboard.login.confirm_unknown"));
                return 0;
        }
    }

    // ── Dashboard pairing (mutual handshake with an external dashboard) ────────

    private static int pair(CommandContext<CommandSourceStack> ctx, String dashboardUrl, String code) {
        CommandSourceStack source = ctx.getSource();
        String normalizedUrl = dashboardUrl.replaceAll("/+$", "");

        String modToken = ApiKeyManager.getInstance().createKey("dashboard-pairing", User.Role.ADMIN);
        String keyId = ApiKeyManager.extractKeyId(modToken);

        String serverName = ServerLifecycleHooks.getCurrentServer() != null
            ? ServerLifecycleHooks.getCurrentServer().getMotd()
            : "Minecraft Server";

        JsonObject body = new JsonObject();
        body.addProperty("code", code);
        body.addProperty("modToken", modToken);
        body.addProperty("serverName", serverName);
        // Lets a paired dashboard auto-configure its WebSocket bridge without the admin having
        // to hand-enter this separately after pairing — the REST API and WebSocket server are
        // independently configured ports on this side (config.json's port vs websocketPort).
        body.addProperty("websocketPort", ConfigManager.getInstance().getWebDashboardWebSocketPort());

        try {
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(normalizedUrl + "/api/pair/complete"))
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();

            HttpResponse<String> response = PAIR_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                if (keyId != null) ApiKeyManager.getInstance().revoke(keyId);
                source.sendFailure(Component.literal("§cPairing failed — dashboard responded with " + response.statusCode() + ". Is the code correct and not expired?"));
                return 0;
            }

            JsonObject json = GSON.fromJson(response.body(), JsonObject.class);
            if (json == null || !json.has("success") || !json.get("success").getAsBoolean() || !json.has("dashboardToken")) {
                if (keyId != null) ApiKeyManager.getInstance().revoke(keyId);
                String message = json != null && json.has("message") ? json.get("message").getAsString() : "unexpected response";
                source.sendFailure(Component.literal("§cPairing failed — " + message));
                return 0;
            }

            String dashboardToken = json.get("dashboardToken").getAsString();

            ConfigManager.setExternalDashboardUrl(normalizedUrl);
            ConfigManager.setExternalDashboardToken(dashboardToken);
            ConfigManager.setExternalDashboardKeyId(keyId != null ? keyId : "");

            source.sendSuccess(() -> Component.literal("§8[§bNE§8] §r§aPaired with dashboard at " + normalizedUrl + "."), false);
            source.sendSuccess(() -> Component.literal("§7Both directions are now connected — the dashboard can control this server, and this server can push account-sync events to it."), false);
            NeoLog.debug(LOGGER, LogCategory.COMMANDS, "Dashboard pairing completed with {}", normalizedUrl);
            return 1;
        } catch (Exception e) {
            if (keyId != null) ApiKeyManager.getInstance().revoke(keyId);
            NeoLog.error(LOGGER, LogCategory.COMMANDS, "Dashboard pairing failed", e);
            source.sendFailure(Component.literal("§cCould not reach the dashboard at " + normalizedUrl + " — " + e.getMessage()));
            return 0;
        }
    }

    private static int unpair(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String keyId = ConfigManager.getExternalDashboardKeyId();
        String url = ConfigManager.getExternalDashboardUrl();

        if (url == null || url.isBlank()) {
            source.sendSuccess(() -> Component.literal("§7Not currently paired with any dashboard."), false);
            return 1;
        }

        if (keyId != null && !keyId.isBlank()) {
            ApiKeyManager.getInstance().revoke(keyId);
        }
        ConfigManager.clearExternalDashboard();

        source.sendSuccess(() -> Component.literal("§8[§bNE§8] §r§aUnpaired from " + url + " and revoked its API key."), false);
        return 1;
    }

    // ── Existing commands ──────────────────────────────────────────────────────

    private static int showStatus(CommandContext<CommandSourceStack> context) {
        DashboardLifecycleManager.DashboardStatus status = DashboardLifecycleManager.getStatus();
        CommandSourceStack source = context.getSource();

        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.separator"), false);
        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.title"), false);
        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.separator"), false);
        source.sendSuccess(() -> Component.literal(""), false);

        String runningStatus = MessageUtil.localize(status.running ? "commands.neoessentials.dashboard.status_running" : "commands.neoessentials.dashboard.status_offline");
        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.status_line", runningStatus), false);

        String configStatus = MessageUtil.localize(status.configEnabled ? "commands.neoessentials.dashboard.config_enabled" : "commands.neoessentials.dashboard.config_disabled");
        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.config_line", configStatus), false);

        if (status.manuallyDisabled) {
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.override_manually_disabled"), false);
        }

        if (status.running) {
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.api_line", status.url), false);
        }

        source.sendSuccess(() -> Component.literal(""), false);
        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.footer_separator"), false);

        if (!status.running) {
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.hint_start"), false);
        } else {
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.hint_stop"), false);
        }

        return 1;
    }

    private static int startDashboard(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();

        if (!ConfigManager.isWebDashboardEnabled()) {
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.disabled_in_config"), false);
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.enable_in_config_hint"), false);
            return 0;
        }

        if (DashboardAPI.getInstance().isRunning()) {
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.already_running"), false);
            return 0;
        }

        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.starting"), false);

        boolean success = DashboardLifecycleManager.startDashboard(source.getServer());

        if (success) {
            DashboardLifecycleManager.DashboardStatus status = DashboardLifecycleManager.getStatus();
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.started_success"), false);
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.api_line", status.url), false);
            return 1;
        } else {
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.failed_start"), false);
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.check_logs"), false);
            return 0;
        }
    }

    private static int stopDashboard(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();

        if (!DashboardAPI.getInstance().isRunning()) {
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.not_running"), false);
            return 0;
        }

        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.stopping"), false);

        boolean success = DashboardLifecycleManager.stopDashboard();

        if (success) {
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.stopped_success"), false);
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.hint_restart"), false);
            return 1;
        } else {
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.failed_stop"), false);
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.check_logs"), false);
            return 0;
        }
    }

    private static int restartDashboard(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();

        if (!DashboardAPI.getInstance().isRunning()) {
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.not_running"), false);
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.hint_start_instead"), false);
            return 0;
        }

        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.restarting"), false);

        boolean stopSuccess = DashboardLifecycleManager.stopDashboard();
        if (!stopSuccess) {
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.failed_stop"), false);
            return 0;
        }

        try { Thread.sleep(500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }

        boolean startSuccess = DashboardLifecycleManager.startDashboard(source.getServer());

        if (startSuccess) {
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.restarted_success"), false);
            return 1;
        } else {
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.failed_restart"), false);
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.check_logs"), false);
            return 0;
        }
    }

    private static int showUrl(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();

        if (!DashboardAPI.getInstance().isRunning()) {
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.error_not_running"), false);
            source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.hint_start_it"), false);
            return 0;
        }

        DashboardLifecycleManager.DashboardStatus status = DashboardLifecycleManager.getStatus();
        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.urls_header"), false);
        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.dashboard.api_line", status.url), false);
        return 1;
    }

}
