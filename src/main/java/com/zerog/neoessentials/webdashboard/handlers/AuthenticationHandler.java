package com.zerog.neoessentials.webdashboard.handlers;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.logging.LogCategory;
import com.zerog.neoessentials.logging.NeoLog;
import com.zerog.neoessentials.webdashboard.DashboardAPI;
import com.zerog.neoessentials.webdashboard.DashboardLoginChat;
import com.zerog.neoessentials.webdashboard.security.ApiKeyManager;
import com.zerog.neoessentials.webdashboard.security.AuthenticationManager;
import com.zerog.neoessentials.webdashboard.security.DashboardAccountResolver;
import com.zerog.neoessentials.webdashboard.security.DiscordAuthConfig;
import com.zerog.neoessentials.webdashboard.security.DiscordAuthProvider;
import com.zerog.neoessentials.webdashboard.security.DiscordUser;
import com.zerog.neoessentials.webdashboard.security.MinecraftLogin;
import com.zerog.neoessentials.webdashboard.security.Session;
import com.zerog.neoessentials.webdashboard.security.User;
import com.zerog.neoessentials.webdashboard.util.RequestBodyUtil;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Handler for {@code /api/auth/*}: how people prove who they are to the dashboard.
 * See docs/dashboard-login.md for the contract (the paired Laravel dashboard is built against it).
 *
 * <pre>
 * POST   /api/auth/link/redeem     {token}                  one-time link from /dashboard
 * POST   /api/auth/confirm/start   {minecraftName}          website login, player confirms in game
 * GET    /api/auth/confirm/status  ?requestId=
 * POST   /api/auth/login           {username, password}     optional password login
 * POST   /api/auth/password        {currentPassword?, newPassword}   set or change own password
 * DELETE /api/auth/password        {currentPassword}        remove own password
 * GET    /api/auth/validate        POST /api/auth/logout
 * GET    /api/auth/discord-status  GET /api/auth/options
 * </pre>
 *
 * Two kinds of caller. A browser gets a session (body {@code sessionId} plus the
 * {@code sessionId} cookie). The paired external dashboard (Bearer API key) gets the player's
 * identity instead and signs the user in on its own side.
 */
public class AuthenticationHandler implements HttpHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger(AuthenticationHandler.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static final Pattern MINECRAFT_NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final String SESSION_COOKIE_MAX_AGE = "86400";

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().add("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
        exchange.getResponseHeaders().add("Access-Control-Allow-Headers", "Content-Type, Authorization");

        if ("OPTIONS".equals(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(204, -1);
            return;
        }

        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        int base = path.indexOf("/api/auth");
        String sub = base < 0 ? path : path.substring(base + "/api/auth".length());
        while (sub.endsWith("/") && sub.length() > 1) sub = sub.substring(0, sub.length() - 1);

        try {
            if ("POST".equals(method) && sub.equals("/login")) {
                handleLogin(exchange);
            } else if ("POST".equals(method) && sub.equals("/link/redeem")) {
                handleLinkRedeem(exchange);
            } else if ("POST".equals(method) && sub.equals("/confirm/start")) {
                handleConfirmStart(exchange);
            } else if ("GET".equals(method) && sub.equals("/confirm/status")) {
                handleConfirmStatus(exchange);
            } else if (sub.equals("/password") && ("POST".equals(method) || "DELETE".equals(method))) {
                handlePassword(exchange, "DELETE".equals(method));
            } else if ("POST".equals(method) && sub.equals("/logout")) {
                handleLogout(exchange);
            } else if ("GET".equals(method) && sub.equals("/validate")) {
                handleValidate(exchange);
            } else if ("GET".equals(method) && sub.equals("/discord-status")) {
                handleAccountDiscordStatus(exchange);
            } else if ("GET".equals(method) && sub.equals("/options")) {
                handleOptions(exchange);
            } else {
                sendError(exchange, 400, "invalid_endpoint", "Invalid endpoint");
            }
        } catch (JsonParseException | IllegalStateException badBody) {
            sendError(exchange, 400, "invalid_body", "The request body is not valid JSON.");
        } catch (Exception e) {
            NeoLog.error(LOGGER, LogCategory.WEB_DASHBOARD, "Error handling authentication request", e);
            sendError(exchange, 500, "internal_error", "Internal server error");
        }
    }

    // ── Password login ──────────────────────────────────────────────────────────

    /**
     * POST /api/auth/login  {username, password}. {@code username} may also be the Minecraft
     * name. Refused for accounts without a password and for players without dashboard access.
     */
    private void handleLogin(HttpExchange exchange) throws IOException {
        JsonObject request = RequestBodyUtil.readJsonObject(exchange);
        String username = str(request, "username");
        String password = str(request, "password");
        if (username == null || username.isEmpty()) {
            sendError(exchange, 400, "missing_username", "Missing username");
            return;
        }
        if (password == null) {
            sendError(exchange, 400, "missing_password", "Missing password");
            return;
        }

        String ip = remoteIp(exchange);
        if (!MinecraftLogin.getInstance().tryAcquireLogin(ip)) {
            exchange.getResponseHeaders().set("Retry-After", "60");
            sendError(exchange, 429, "rate_limited", "Too many login attempts. Wait a minute and try again.");
            return;
        }
        String userAgent = exchange.getRequestHeaders().getFirst("User-Agent");
        AuthenticationManager authManager = AuthenticationManager.getInstance();
        AuthenticationManager.AuthResult result = authManager.authenticateDetailed(username, password, ip, userAgent);

        if (result.session() == null) {
            switch (result.error()) {
                case "no_password":
                    sendError(exchange, 403, "no_password",
                        "This account has no password. Log in with Minecraft, or set a password in Settings first.");
                    break;
                case "no_access":
                    sendError(exchange, 403, "no_access", "This account no longer has dashboard access.");
                    break;
                case "disabled":
                    sendError(exchange, 403, "disabled", "This account is disabled.");
                    break;
                default:
                    // Old wording kept: both frontends already show it.
                    sendError(exchange, 401, "Invalid credentials or account locked", "Invalid credentials or account locked");
            }
            return;
        }

        Session session = result.session();
        JsonObject response = new JsonObject();
        response.addProperty("success", true);
        response.addProperty("sessionId", session.getSessionId());
        response.addProperty("authType", "password");
        response.add("session", session.toJson());
        User user = authManager.getUser(session.getUserId());
        if (user != null) {
            response.add("user", user.toJson());
        }
        setSessionCookie(exchange, session.getSessionId());
        sendJson(exchange, 200, response);
    }

    // ── Link from /dashboard ────────────────────────────────────────────────────

    /** POST /api/auth/link/redeem  {token}. Browser: session. Paired server: identity. */
    private void handleLinkRedeem(HttpExchange exchange) throws IOException {
        JsonObject request = RequestBodyUtil.readJsonObject(exchange);
        Boolean viaServer = resolveCaller(exchange);
        if (viaServer == null) return;
        String ip = viaServer ? callerIp(exchange, request) : remoteIp(exchange);
        AuthenticationManager auth = AuthenticationManager.getInstance();

        MinecraftLogin.LinkGrant grant = MinecraftLogin.getInstance().redeemLinkToken(str(request, "token"));
        if (grant == null) {
            auth.logAuditEvent("LINK_REDEEM_FAILED", "unknown", ip, "Invalid, used or expired link token");
            sendError(exchange, 400, "invalid_or_expired", "This login link is invalid or has expired. Run /dashboard again.");
            return;
        }
        completeLogin(exchange, grant.uuid(), grant.mcName(), viaServer, ip, "minecraft", "Link", null);
    }

    // ── Website login confirmed in game ─────────────────────────────────────────

    /** Outcome of the server-thread part of confirm/start. */
    private record StartOutcome(MinecraftLogin.Started started, String error) {}

    /** POST /api/auth/confirm/start  {minecraftName, [method], [clientIp]} */
    private void handleConfirmStart(HttpExchange exchange) throws IOException {
        JsonObject request = RequestBodyUtil.readJsonObject(exchange);
        Boolean viaServer = resolveCaller(exchange);
        if (viaServer == null) return;
        String ip = viaServer ? callerIp(exchange, request) : remoteIp(exchange);
        AuthenticationManager auth = AuthenticationManager.getInstance();
        MinecraftLogin login = MinecraftLogin.getInstance();

        String name = str(request, "minecraftName");
        if (name == null || !MINECRAFT_NAME.matcher(name).matches()) {
            sendError(exchange, 400, "invalid_name", "Enter a valid Minecraft name.");
            return;
        }
        String method = "discord".equalsIgnoreCase(str(request, "method")) ? "discord" : "minecraft";

        if (!login.tryAcquireRate(ip, name)) {
            auth.logAuditEvent("CONFIRM_RATE_LIMITED", name, ip, "Too many login requests");
            exchange.getResponseHeaders().set("Retry-After", "60");
            sendError(exchange, 429, "rate_limited", "Too many attempts. Wait a minute and try again.");
            return;
        }
        if ("discord".equals(method) && !DiscordAuthConfig.load().isEnabled()) {
            sendError(exchange, 403, "discord_disabled", "Discord login is turned off on this server.");
            return;
        }

        MinecraftServer server = DashboardAPI.getInstance().getServer();
        if (server == null) {
            sendError(exchange, 503, "server_unavailable", "The game server is not ready.");
            return;
        }

        // Looking up players and sending chat must happen on the server thread. The state lets a
        // request that timed out here cancel the task before it sends a prompt nobody waits for:
        // 0 = queued, 1 = running (must finish), 2 = cancelled.
        AtomicInteger taskState = new AtomicInteger(0);
        Supplier<StartOutcome> task = () -> {
            if (!taskState.compareAndSet(0, 1)) return new StartOutcome(null, "cancelled");
            ServerPlayer player = server.getPlayerList().getPlayerByName(name);
            if (player == null) return new StartOutcome(null, "not_online");
            if (!auth.getAccountResolver().hasAccess(player.getUUID())) return new StartOutcome(null, "no_access");
            MinecraftLogin.Started started = login.startConfirm(
                player.getUUID(), player.getGameProfile().getName(), ip, viaServer, method);
            DashboardLoginChat.sendConfirmPrompt(player, started);
            return new StartOutcome(started, null);
        };
        StartOutcome outcome;
        CompletableFuture<StartOutcome> future = server.submit(task);
        try {
            outcome = future.get(5, TimeUnit.SECONDS);
        } catch (TimeoutException late) {
            if (taskState.compareAndSet(0, 2)) {
                // Never started: it will now do nothing when its turn comes.
                future.cancel(false);
                sendError(exchange, 503, "server_unavailable", "The game server did not answer in time.");
                return;
            }
            // Already running: let it finish, so the prompt that goes out also gets its answer.
            try {
                outcome = future.get(5, TimeUnit.SECONDS);
            } catch (Exception stillBusy) {
                sendError(exchange, 503, "server_unavailable", "The game server did not answer in time.");
                return;
            }
        } catch (Exception e) {
            NeoLog.warn(LOGGER, LogCategory.WEB_DASHBOARD, "confirm/start could not reach the server thread: {}", e.toString());
            sendError(exchange, 503, "server_unavailable", "The game server did not answer in time.");
            return;
        }

        if (outcome.error() != null) {
            auth.logAuditEvent("CONFIRM_REFUSED", name, ip, outcome.error());
            if ("not_online".equals(outcome.error())) {
                sendError(exchange, 404, "not_online", "That player is not on the server right now.");
            } else {
                sendError(exchange, 403, "no_access", "That player does not have dashboard access.");
            }
            return;
        }

        MinecraftLogin.Started started = outcome.started();
        auth.logAuditEvent("CONFIRM_REQUESTED", name, ip, "Website login requested (" + method + ")");
        JsonObject response = new JsonObject();
        response.addProperty("success", true);
        response.addProperty("requestId", started.requestId());
        response.addProperty("matchCode", started.matchCode());
        response.addProperty("expiresIn", started.expiresInSeconds());
        sendJson(exchange, 200, response);
    }

    /** GET /api/auth/confirm/status?requestId= */
    private void handleConfirmStatus(HttpExchange exchange) throws IOException {
        Boolean viaServer = resolveCaller(exchange);
        if (viaServer == null) return;
        String requestId = queryParam(exchange, "requestId");
        if (requestId == null || requestId.isEmpty()) {
            sendError(exchange, 400, "missing_request_id", "Missing requestId");
            return;
        }

        MinecraftLogin.Poll poll = MinecraftLogin.getInstance().poll(requestId, viaServer);
        if (poll.status() != MinecraftLogin.Status.CONFIRMED) {
            JsonObject response = new JsonObject();
            response.addProperty("success", true);
            response.addProperty("status", poll.status().name().toLowerCase(Locale.ROOT));
            sendJson(exchange, 200, response);
            return;
        }

        String ip = viaServer ? callerIp(exchange, new JsonObject()) : remoteIp(exchange);
        completeLogin(exchange, poll.uuid(), poll.mcName(), viaServer, ip, poll.method(), "Confirm", "confirmed");
    }

    // ── Shared: turn a verified Minecraft identity into an answer ───────────────

    /**
     * The player has proven who they are in game (link token or Confirm click). Applies the
     * account rules (access, account, role) and answers: a session for a browser, the identity
     * for the paired server. {@code statusField} is added as {@code status} when not null.
     */
    private void completeLogin(HttpExchange exchange, UUID uuid, String mcName, boolean viaServer, String ip,
                               String method, String howLabel, String statusField) throws IOException {
        AuthenticationManager auth = AuthenticationManager.getInstance();
        User.Role minimumRole = null;
        boolean allowCreate = true;

        if ("discord".equals(method)) {
            DiscordAuthConfig discord = DiscordAuthConfig.load();
            if (!discord.isEnabled()) {
                sendError(exchange, 403, "discord_disabled", "Discord login is turned off on this server.");
                return;
            }
            DiscordAuthProvider provider = DiscordAuthProvider.getInstance();
            if (!provider.isAvailable()) {
                sendError(exchange, 503, "discord_unavailable",
                    "Discord login is unavailable. Install Simple Discord Link, Mc2Discord, or DCIntegration and link your account in game.");
                return;
            }
            DiscordUser discordUser = provider.getLinkedAccountByUuid(uuid);
            if (discordUser == null || !discordUser.isLinked()) discordUser = provider.getLinkedAccount(mcName);
            if (discordUser == null || !discordUser.isLinked()) {
                sendError(exchange, 404, "no_discord_link", "No Discord account is linked. Link it in game with /discord link.");
                return;
            }
            if (discord.isBlacklisted(discordUser.getDiscordId())) {
                auth.logAuditEvent("LOGIN_FAILED", mcName, ip, "Discord login refused: blacklisted");
                sendError(exchange, 403, "no_access", "Access denied");
                return;
            }
            if (!discord.passesWhitelist(discordUser.getDiscordRoles())) {
                auth.logAuditEvent("LOGIN_FAILED", mcName, ip, "Discord login refused: missing required Discord role");
                sendError(exchange, 403, "no_access", "You do not have the required Discord role to access the dashboard");
                return;
            }
            minimumRole = discord.getHighestRole(discordUser.getDiscordRoles());
            allowCreate = discord.allowsAutoRegistration();
        }

        DashboardAccountResolver.Result resolved = auth.getAccountResolver().resolve(uuid, mcName, allowCreate, minimumRole);
        if (!resolved.ok()) {
            auth.logAuditEvent("LOGIN_FAILED", mcName, ip, howLabel + " login refused: " + resolved.refusal());
            if (resolved.refusal() == DashboardAccountResolver.Refusal.NO_ACCOUNT) {
                sendError(exchange, 403, "no_account", "No dashboard account exists for you and new accounts are turned off.");
            } else {
                sendError(exchange, 403, "no_access", "You do not have access to the dashboard.");
            }
            return;
        }

        User user = resolved.user();
        JsonObject response = new JsonObject();
        response.addProperty("success", true);
        if (statusField != null) response.addProperty("status", statusField);

        if (viaServer) {
            auth.logAuditEvent("LOGIN_SUCCESS", user.getUsername(), ip,
                howLabel + " login (" + method + "), identity returned to the paired dashboard");
            response.add("identity", user.toIdentityJson());
            sendJson(exchange, 200, response);
            return;
        }

        String userAgent = exchange.getRequestHeaders().getFirst("User-Agent");
        Session session = auth.createSession(user.getId(), ip, userAgent, howLabel + " (" + method + ")");
        if (session == null) {
            sendError(exchange, 500, "internal_error", "Could not create a session.");
            return;
        }
        response.addProperty("sessionId", session.getSessionId());
        response.addProperty("authType", "minecraft");
        response.add("user", user.toIdentityJson());
        setSessionCookie(exchange, session.getSessionId());
        sendJson(exchange, 200, response);
    }

    // ── Password set / change / remove ──────────────────────────────────────────

    /**
     * POST /api/auth/password {currentPassword?, newPassword} and
     * DELETE /api/auth/password {currentPassword}.
     *
     * <p>A browser acts on its own account and must send the session as {@code Authorization:
     * Bearer} (the cookie alone is not accepted here, so another website cannot make the browser
     * change the password). The paired server passes exactly one of {@code mcUuid} or
     * {@code username} and acts on that account. Both need a JSON content type. After a change
     * the account's other sessions end.</p>
     */
    private void handlePassword(HttpExchange exchange, boolean remove) throws IOException {
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("application/json")) {
            sendError(exchange, 415, "unsupported_media_type", "Send the request as application/json.");
            return;
        }
        JsonObject request = RequestBodyUtil.readJsonObject(exchange);
        Boolean viaServer = resolveCaller(exchange);
        if (viaServer == null) return;
        AuthenticationManager auth = AuthenticationManager.getInstance();
        String ip = viaServer ? callerIp(exchange, request) : remoteIp(exchange);

        User user;
        String keepSessionId = null;
        if (viaServer) {
            String rawUuid = str(request, "mcUuid");
            String rawName = str(request, "username");
            if ((rawUuid == null) == (rawName == null)) {
                sendError(exchange, 400, "invalid_target", "Send exactly one of mcUuid or username.");
                return;
            }
            if (rawUuid != null) {
                String mcUuid = normalizeUuid(rawUuid);
                user = mcUuid == null ? null : auth.getUserByMcUuid(mcUuid);
            } else {
                user = auth.getUserByUsername(rawName);
            }
            if (user == null) {
                sendError(exchange, 404, "no_account", "No dashboard account matches.");
                return;
            }
        } else {
            keepSessionId = bearerSessionId(exchange);
            Session session = auth.validateSession(keepSessionId);
            user = session == null ? null : auth.getUser(session.getUserId());
            if (user == null) {
                sendError(exchange, 401, "not_authenticated", "Send your session as Authorization: Bearer.");
                return;
            }
        }

        String current = str(request, "currentPassword");
        String error = remove
            ? auth.removeOwnPassword(user, current, ip)
            : auth.changeOwnPassword(user, current, str(request, "newPassword"), ip);

        if (error != null) {
            switch (error) {
                case "password_too_short":
                    sendError(exchange, 400, error, "The new password must be at least 8 characters.");
                    break;
                case "current_required":
                    sendError(exchange, 400, error, "Enter your current password.");
                    break;
                case "no_password":
                    sendError(exchange, 400, error, "This account has no password.");
                    break;
                case "no_other_login":
                    sendError(exchange, 409, error, "This account has no Minecraft login, so its password cannot be removed.");
                    break;
                case "locked":
                    sendError(exchange, 403, error, "Too many wrong passwords. Try again later.");
                    break;
                default:
                    sendError(exchange, 403, "wrong_password", "The current password is not correct.");
            }
            return;
        }

        auth.revokeOtherSessions(user.getId(), keepSessionId);
        JsonObject response = new JsonObject();
        response.addProperty("success", true);
        response.add("identity", user.toIdentityJson());
        sendJson(exchange, 200, response);
    }

    // ── Session endpoints ───────────────────────────────────────────────────────

    /** POST /api/auth/logout */
    private void handleLogout(HttpExchange exchange) throws IOException {
        String sessionId = sessionIdFromRequest(exchange);
        if (sessionId == null) {
            sendError(exchange, 401, "not_authenticated", "Not authenticated");
            return;
        }
        AuthenticationManager.getInstance().logout(sessionId);
        expireSessionCookie(exchange);

        JsonObject response = new JsonObject();
        response.addProperty("success", true);
        response.addProperty("message", "Logged out successfully");
        sendJson(exchange, 200, response);
    }

    /** GET /api/auth/validate. Also returns {@code hasPassword} and {@code mcUsername}. */
    private void handleValidate(HttpExchange exchange) throws IOException {
        String sessionId = sessionIdFromRequest(exchange);
        if (sessionId == null) {
            sendError(exchange, 401, "not_authenticated", "Not authenticated");
            return;
        }

        AuthenticationManager authManager = AuthenticationManager.getInstance();
        Session session = authManager.validateSession(sessionId);
        if (session == null) {
            sendError(exchange, 401, "not_authenticated", "Invalid or expired session");
            return;
        }

        JsonObject response = new JsonObject();
        response.addProperty("success", true);
        response.addProperty("valid", true);
        // Top-level fields for backwards-compatibility with dashboard.js checkAuthentication()
        response.addProperty("username", session.getUsername());
        response.addProperty("isAdmin", session.getRole() == User.Role.ADMIN);
        response.addProperty("authType", "password");
        response.add("session", session.toJson());

        User user = authManager.getUser(session.getUserId());
        if (user != null) {
            response.add("user", user.toJson());
            response.addProperty("hasPassword", user.hasPassword());
            response.addProperty("mcUsername", user.getMcUsername());
            response.addProperty("mcUuid", user.getMcUuid());
            // Only meaningful for User.Role.CUSTOM (see webDashboard.groupPermissions): lets a
            // CUSTOM-role frontend know which tabs to show, using the same per-tab check
            // DashboardAPI.withAuth enforces server-side, so the list cannot drift from it.
            response.add("tabs", buildCustomTabPermissions(user));
        }
        sendJson(exchange, 200, response);
    }

    private JsonArray buildCustomTabPermissions(User user) {
        JsonArray tabsArray = new JsonArray();
        if (user.getRole() != User.Role.CUSTOM) return tabsArray;
        for (String tabId : com.zerog.neoessentials.webdashboard.security.DashboardTab.allTabIds()) {
            boolean canRead = user.hasTabPermission(tabId, false);
            boolean canWrite = user.hasTabPermission(tabId, true);
            if (!canRead && !canWrite) continue;
            JsonObject tabObj = new JsonObject();
            tabObj.addProperty("tab", tabId);
            tabObj.addProperty("canRead", canRead);
            tabObj.addProperty("canWrite", canWrite);
            tabsArray.add(tabObj);
        }
        return tabsArray;
    }

    /** GET /api/auth/options: what the login page may offer. Public, nothing secret. */
    private void handleOptions(HttpExchange exchange) throws IOException {
        boolean discord = false;
        try {
            discord = DiscordAuthConfig.load().isEnabled() && DiscordAuthProvider.getInstance().isAvailable();
        } catch (Exception e) {
            NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "Discord login option check failed: {}", e.getMessage());
        }
        JsonObject response = new JsonObject();
        response.addProperty("success", true);
        response.addProperty("minecraftLogin", true);
        response.addProperty("passwordLogin", true);
        response.addProperty("discordLogin", discord);
        sendJson(exchange, 200, response);
    }

    /**
     * GET /api/auth/discord-status: is the account's Minecraft account also linked to Discord via
     * whichever companion bot is installed? Informational only. A browser asks about its own
     * account; the paired server passes {@code mcUuid} or {@code username}.
     */
    private void handleAccountDiscordStatus(HttpExchange exchange) throws IOException {
        AuthenticationManager auth = AuthenticationManager.getInstance();
        Boolean viaServer = resolveCaller(exchange);
        if (viaServer == null) return;
        User user;
        if (viaServer) {
            String mcUuid = normalizeUuid(queryParam(exchange, "mcUuid"));
            String username = queryParam(exchange, "username");
            user = mcUuid != null ? auth.getUserByMcUuid(mcUuid) : (username == null ? null : auth.getUserByLoginName(username));
        } else {
            Session session = auth.validateSession(sessionIdFromRequest(exchange));
            user = session == null ? null : auth.getUser(session.getUserId());
            if (user == null) {
                sendError(exchange, 401, "not_authenticated", "No active session");
                return;
            }
        }

        JsonObject response = new JsonObject();
        response.addProperty("success", true);
        String mcUuid = user == null ? null : normalizeUuid(user.getMcUuid());
        if (mcUuid == null) {
            response.addProperty("linked", false);
            sendJson(exchange, 200, response);
            return;
        }
        DiscordUser discordUser = DiscordAuthProvider.getInstance().getLinkedAccountByUuid(UUID.fromString(mcUuid));
        boolean linked = discordUser != null && discordUser.isLinked();
        response.addProperty("linked", linked);
        if (linked) {
            response.addProperty("discordUsername", discordUser.getDiscordUsername());
        }
        sendJson(exchange, 200, response);
    }

    // ── Helpers ─────────────────────────────────────────────────────────────────

    /**
     * Who is calling. Returns TRUE for the paired external dashboard (Bearer API key of the
     * paired key), FALSE for a browser, and null after writing a 403 when the Bearer is a valid
     * API key that is not the paired one (only the paired key may receive identities).
     */
    private Boolean resolveCaller(HttpExchange exchange) throws IOException {
        ApiKeyManager.ApiKeyRecord key = bearerApiKey(exchange);
        if (key == null) return Boolean.FALSE;
        String pairedKeyId = ConfigManager.getExternalDashboardKeyId();
        if (pairedKeyId != null && !pairedKeyId.isBlank() && pairedKeyId.equals(key.id)) return Boolean.TRUE;
        sendError(exchange, 403, "forbidden", "This API key is not the paired dashboard's key.");
        return null;
    }

    /** The API key record if the Authorization Bearer is a valid API key, else null (a session id is not one). */
    private ApiKeyManager.ApiKeyRecord bearerApiKey(HttpExchange exchange) {
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        if (header == null || !header.startsWith("Bearer ")) return null;
        return ApiKeyManager.getInstance().validate(header.substring(7));
    }

    /** Session id from the Bearer header, else the sessionId cookie. */
    private String sessionIdFromRequest(HttpExchange exchange) {
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        if (header != null && header.startsWith("Bearer ") && !header.startsWith("Bearer neo_")) {
            return header.substring(7);
        }
        String cookieHeader = exchange.getRequestHeaders().getFirst("Cookie");
        if (cookieHeader == null) return null;
        for (String cookie : cookieHeader.split(";")) {
            String[] parts = cookie.trim().split("=", 2);
            if (parts.length == 2 && "sessionId".equals(parts[0])) return parts[1];
        }
        return null;
    }

    private void setSessionCookie(HttpExchange exchange, String sessionId) {
        exchange.getResponseHeaders().add("Set-Cookie",
            "sessionId=" + sessionId + "; Path=/; HttpOnly; SameSite=Lax; Max-Age=" + SESSION_COOKIE_MAX_AGE
                + (cookiesAreSecure(exchange) ? "; Secure" : ""));
    }

    private void expireSessionCookie(HttpExchange exchange) {
        exchange.getResponseHeaders().add("Set-Cookie",
            "sessionId=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0" + (cookiesAreSecure(exchange) ? "; Secure" : ""));
    }

    /** True when the dashboard is reached over HTTPS: a https publicUrl, or a proxy saying so. */
    private boolean cookiesAreSecure(HttpExchange exchange) {
        String publicUrl = ConfigManager.getWebDashboardPublicUrl();
        if (publicUrl != null && publicUrl.toLowerCase(Locale.ROOT).startsWith("https://")) return true;
        return "https".equalsIgnoreCase(exchange.getRequestHeaders().getFirst("X-Forwarded-Proto"));
    }

    /** Session id from the Authorization Bearer header only (never the cookie), or null. */
    private String bearerSessionId(HttpExchange exchange) {
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        if (header != null && header.startsWith("Bearer ") && !header.startsWith("Bearer neo_")) {
            return header.substring(7);
        }
        return null;
    }

    private String remoteIp(HttpExchange exchange) {
        return exchange.getRemoteAddress().getAddress().getHostAddress();
    }

    /** The end user's address for a server caller: {@code clientIp} from the body, else the caller's own. */
    private String callerIp(HttpExchange exchange, JsonObject body) {
        String claimed = str(body, "clientIp");
        if (claimed != null && claimed.length() <= 45 && claimed.matches("[0-9a-fA-F.:]+")) return claimed;
        return remoteIp(exchange);
    }

    private static String normalizeUuid(String text) {
        if (text == null) return null;
        try {
            return UUID.fromString(text.trim()).toString();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String str(JsonObject json, String key) {
        if (json == null || !json.has(key)) return null;
        JsonElement element = json.get(key);
        return element.isJsonPrimitive() ? element.getAsString() : null;
    }

    private String queryParam(HttpExchange exchange, String name) {
        String query = exchange.getRequestURI().getRawQuery();
        if (query == null) return null;
        for (String param : query.split("&")) {
            if (param.startsWith(name + "=")) {
                return java.net.URLDecoder.decode(param.substring(name.length() + 1), StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private void sendJson(HttpExchange exchange, int statusCode, JsonObject json) throws IOException {
        byte[] response = GSON.toJson(json).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(statusCode, response.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(response);
        }
    }

    /** {@code {success:false, error:<code>, message:<text>}}; the code is stable, the text is for people. */
    private void sendError(HttpExchange exchange, int statusCode, String code, String message) throws IOException {
        JsonObject error = new JsonObject();
        error.addProperty("success", false);
        error.addProperty("error", code);
        error.addProperty("message", message);
        error.addProperty("timestamp", System.currentTimeMillis());
        sendJson(exchange, statusCode, error);
    }
}
