package com.zerog.neoessentials.webdashboard.security;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.zerog.neoessentials.logging.LogCategory;
import com.zerog.neoessentials.logging.NeoLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Manages user authentication, sessions, and permissions
 */
public class AuthenticationManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(AuthenticationManager.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static AuthenticationManager INSTANCE;

    // Storage paths
    // NOTE: only dashboard_audit.log still lives on disk as a bespoke file — the user
    // account map (dashboard_users.json) now lives in the DataStore (see COLLECTION below).
    private static final Path AUDIT_LOG = Paths.get("neoessentials", "dashboard_audit.log");

    private static final String COLLECTION = "dashboard_users";
    private final com.zerog.neoessentials.storage.DataStore store;

    // In-memory stores
    private final Map<String, User> users = new ConcurrentHashMap<>();
    // Sessions are deliberately NOT persisted — they're short-lived and re-created on
    // login, exactly as before this class was migrated onto DataStore.
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final Map<String, String> userIdByUsername = new ConcurrentHashMap<>();

    // Security settings
    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final long LOCKOUT_DURATION_MS = 15 * 60 * 1000; // 15 minutes
    private static final int MIN_PASSWORD_LENGTH = 8;
    /** How often a logged-in player's dashboard access is checked again (not on every request). */
    private static final long ACCESS_RECHECK_MS = 30_000L;

    private DashboardAccountResolver resolver;

    private AuthenticationManager() {
        this.store = com.zerog.neoessentials.storage.StorageManager.getInstance().getStore();
        migrateLegacyFileIfNeeded();
        loadUsers();
        startSessionCleanupTask();
    }

    public static AuthenticationManager getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new AuthenticationManager();
        }
        return INSTANCE;
    }
    
    /** Outcome of a password login: a session, or an error code (never both). */
    public record AuthResult(Session session, String error) {
        static AuthResult ok(Session session) { return new AuthResult(session, null); }

        static AuthResult fail(String error) { return new AuthResult(null, error); }
    }

    /**
     * Authenticate user with username and password. Returns null on any failure; use
     * {@link #authenticateDetailed} to learn why.
     */
    public Session authenticate(String username, String password, String ipAddress, String userAgent) {
        return authenticateDetailed(username, password, ipAddress, userAgent).session();
    }

    /**
     * Password login. {@code username} may also be the account's Minecraft name. Refused for
     * accounts that have no password ({@code no_password}), and for linked accounts whose player
     * no longer has dashboard access ({@code no_access}).
     *
     * <p>Error codes: invalid_credentials (also used for locked-out accounts, so the answer does
     * not reveal the lockout), disabled, no_password, no_access.</p>
     */
    public AuthResult authenticateDetailed(String username, String password, String ipAddress, String userAgent) {
        if (username == null || password == null) return AuthResult.fail("invalid_credentials");

        User user = getUserByLoginName(username);
        if (user == null) {
            NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "Authentication failed for '{}': user not found", username);
            logAuditEvent("LOGIN_FAILED", username, ipAddress, "User not found");
            return AuthResult.fail("invalid_credentials");
        }

        // Everything below reads-then-writes user.failedLoginAttempts/lockoutUntil — the
        // dashboard's HttpServer dispatches concurrent requests, and every request for this
        // username shares the same User instance (from the ConcurrentHashMap), so this whole
        // check-then-act sequence must be serialized per-user or parallel login attempts can
        // lose increments and never trip the lockout (classic lost-update TOCTOU race).
        synchronized (user) {
            if (user.isLockedOut()) {
                NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "Authentication blocked for '{}': account locked", username);
                logAuditEvent("LOGIN_BLOCKED", username, ipAddress, "Account locked due to failed attempts");
                return AuthResult.fail("invalid_credentials");
            }

            if (!user.isEnabled()) {
                NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "Authentication blocked for '{}': account disabled", username);
                logAuditEvent("LOGIN_BLOCKED", username, ipAddress, "Account disabled");
                return AuthResult.fail("disabled");
            }

            if (!user.hasPassword()) {
                logAuditEvent("LOGIN_FAILED", username, ipAddress, "Account has no password (Minecraft login only)");
                return AuthResult.fail("no_password");
            }

            if (!checkPasswordCounting(user, password, ipAddress)) {
                return AuthResult.fail("invalid_credentials");
            }

            // Accounts tied to a player need dashboard access right now; the role follows permissions.
            DashboardAccountResolver.Result access = getAccountResolver().recheck(user);
            if (!access.ok()) {
                logAuditEvent("LOGIN_FAILED", username, ipAddress, "Password login refused: " + access.refusal());
                return AuthResult.fail(access.refusal() == DashboardAccountResolver.Refusal.DISABLED ? "disabled" : "no_access");
            }

            user.setLastLoginAt(System.currentTimeMillis());
            user.setLastLoginIp(ipAddress);
            saveUsers();
        }

        Session session = new Session(user.getId(), user.getUsername(), user.getRole(), ipAddress, userAgent);
        sessions.put(session.getSessionId(), session);
        logAuditEvent("LOGIN_SUCCESS", username, ipAddress, "Password login, session created: " + session.getSessionRef());
        NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "Authentication succeeded for '{}', session created", username);
        return AuthResult.ok(session);
    }

    /**
     * Checks a password and keeps the failed-attempt counter and lockout up to date. Caller must
     * hold the lock on {@code user}. On success the counters are reset.
     */
    private boolean checkPasswordCounting(User user, String password, String ipAddress) {
        if (verifyPassword(password, user.getPasswordHash())) {
            user.setFailedLoginAttempts(0);
            user.setLockoutUntil(0);
            return true;
        }
        user.setFailedLoginAttempts(user.getFailedLoginAttempts() + 1);
        if (user.getFailedLoginAttempts() >= MAX_FAILED_ATTEMPTS) {
            user.setLockoutUntil(System.currentTimeMillis() + LOCKOUT_DURATION_MS);
            logAuditEvent("ACCOUNT_LOCKED", user.getUsername(), ipAddress,
                "Account locked due to " + MAX_FAILED_ATTEMPTS + " failed attempts");
        }
        saveUsers();
        NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "Authentication failed for '{}': invalid password (attempt {}/{})",
            user.getUsername(), user.getFailedLoginAttempts(), MAX_FAILED_ATTEMPTS);
        logAuditEvent("LOGIN_FAILED", user.getUsername(), ipAddress, "Invalid password");
        return false;
    }

    /**
     * Create a session for a user (for external authentication like Discord)
     */
    public Session createSession(String userId, String ipAddress, String userAgent) {
        return createSession(userId, ipAddress, userAgent, "External auth");
    }

    /** Same as above; {@code method} (link, confirm, discord...) is only written to the audit log. */
    public Session createSession(String userId, String ipAddress, String userAgent, String method) {
        User user = users.get(userId);
        if (user == null) {
            NeoLog.error(LOGGER, LogCategory.WEB_DASHBOARD, "Cannot create session: user not found with ID {}", userId);
            return null;
        }

        // Update user login info
        user.setLastLoginAt(System.currentTimeMillis());
        user.setLastLoginIp(ipAddress);
        saveUsers();

        // Create session
        Session session = new Session(user.getId(), user.getUsername(), user.getRole(), ipAddress, userAgent);
        sessions.put(session.getSessionId(), session);

        NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "External auth session created for '{}'", user.getUsername());
        logAuditEvent("LOGIN_SUCCESS", user.getUsername(), ipAddress, method + " login, session created: " + session.getSessionRef());

        return session;
    }
    
    /**
     * Validate session token
     */
    public Session validateSession(String sessionId) {
        if (sessionId == null || sessionId.isEmpty()) {
            NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "validateSession: sessionId is null or empty");
            return null;
        }
        Session session = sessions.get(sessionId);
        if (session == null) {
            NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "validateSession: session not found or already expired");
            return null;
        }
        if (!session.isValid()) {
            NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "validateSession: session found for '{}' but is no longer valid", session.getUsername());
            return null;
        }
        // Authorization follows the account as it is NOW, not as it was at login: a disabled or
        // deleted account ends its session at once, and a changed role applies immediately.
        User current = users.get(session.getUserId());
        if (current == null || !current.isEnabled()) {
            logAuditEvent("SESSION_ENDED", session.getUsername(), session.getIpAddress(),
                current == null ? "Account no longer exists" : "Account disabled");
            logout(sessionId);
            return null;
        }
        session.setRole(current.getRole());

        // Accounts tied to a player end their session when the player loses dashboard access.
        if (session.accessCheckDue(ACCESS_RECHECK_MS)) {
            DashboardAccountResolver.Result access = getAccountResolver().recheck(current);
            session.setRole(current.getRole());
            if (!access.ok()) {
                NeoLog.info(LOGGER, LogCategory.WEB_DASHBOARD, "Ending session for '{}': {}", session.getUsername(), access.refusal());
                logAuditEvent("SESSION_ENDED", session.getUsername(), session.getIpAddress(), "Access lost: " + access.refusal());
                logout(sessionId);
                return null;
            }
        }
        // Update access time
        session.updateAccessTime();
        NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "validateSession: session valid for user '{}'", session.getUsername());
        return session;
    }
    
    /**
     * Logout user and invalidate session
     */
    public void logout(String sessionId) {
        Session session = sessions.get(sessionId);
        if (session != null) {
            session.invalidate();
            sessions.remove(sessionId);
            NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "Session invalidated for user '{}'", session.getUsername());
            logAuditEvent("LOGOUT", session.getUsername(), session.getIpAddress(),
                "Session invalidated: " + sessionId);
        }
    }

    /**
     * Ends every session of an account except {@code keepSessionId} (null keeps none). Used when
     * the password changes, so a stolen session does not outlive it.
     */
    public void revokeOtherSessions(String userId, String keepSessionId) {
        for (Session session : new ArrayList<>(sessions.values())) {
            if (session.getUserId().equals(userId) && !session.getSessionId().equals(keepSessionId)) {
                logout(session.getSessionId());
            }
        }
    }

    /**
     * Revoke a session by its {@link Session#getSessionRef()} rather than the raw bearer
     * sessionId — used by the admin-facing sessions listing, which must never echo back the
     * real session id (that IS the live credential) but still needs a way to revoke a session
     * a listing row refers to.
     */
    public void logoutByRef(String sessionRef) {
        for (Session session : sessions.values()) {
            if (session.getSessionRef().equals(sessionRef)) {
                logout(session.getSessionId());
                return;
            }
        }
    }
    
    /**
     * Create new user account
     */
    public User createUser(String username, String password, String email, User.Role role) {
        if (username == null || username.isEmpty()) {
            throw new IllegalArgumentException("Username cannot be empty");
        }
        
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("Password must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }
        
        // Check if username already exists
        if (userIdByUsername.containsKey(username.toLowerCase())) {
            throw new IllegalArgumentException("Username already exists");
        }
        
        String passwordHash = hashPassword(password);
        User user = new User(username, passwordHash);
        user.setEmail(email);
        user.setRole(role != null ? role : User.Role.VIEWER);
        
        users.put(user.getId(), user);
        userIdByUsername.put(username.toLowerCase(), user.getId());
        saveUsers();

        NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "Dashboard user '{}' created with role {}", username, user.getRole());
        logAuditEvent("USER_CREATED", username, "system", "Role: " + user.getRole());
        DashboardUserSyncWebhook.notify("user_created", user);

        return user;
    }
    
    /**
     * Creates an account that has no password: it can only be logged into with Minecraft (or
     * Discord) until its owner sets one in Settings.
     */
    public User createPasswordlessUser(String username, String email, User.Role role, String mcUuid) {
        if (username == null || username.isEmpty()) {
            throw new IllegalArgumentException("Username cannot be empty");
        }
        if (userIdByUsername.containsKey(username.toLowerCase())) {
            throw new IllegalArgumentException("Username already exists");
        }

        User user = new User(username, "");
        user.setEmail(email);
        user.setRole(role != null ? role : User.Role.VIEWER);
        user.setMcUuid(mcUuid);

        users.put(user.getId(), user);
        userIdByUsername.put(username.toLowerCase(), user.getId());
        saveUsers();

        logAuditEvent("USER_CREATED", username, "system", "Role: " + user.getRole() + ", no password");
        DashboardUserSyncWebhook.notify("user_created", user);
        return user;
    }

    /**
     * Update user password
     */
    public void updatePassword(String userId, String newPassword) {
        User user = users.get(userId);
        if (user == null) {
            throw new IllegalArgumentException("User not found");
        }

        if (newPassword == null || newPassword.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("Password must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }

        user.setPasswordHash(hashPassword(newPassword));
        user.setHasPassword(true);
        user.setFailedLoginAttempts(0);
        user.setLockoutUntil(0);
        saveUsers();

        NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "Password updated for user '{}'", user.getUsername());
        logAuditEvent("PASSWORD_CHANGED", user.getUsername(), "system", "Password updated");
    }

    /**
     * Self-service password set/change. {@code currentPassword} is only needed (and checked)
     * when the account already has a password; a wrong one counts toward the lockout.
     *
     * @return null on success, else an error code: current_required, wrong_password, locked,
     *         password_too_short
     */
    public String changeOwnPassword(User user, String currentPassword, String newPassword, String ipAddress) {
        if (newPassword == null || newPassword.length() < MIN_PASSWORD_LENGTH) return "password_too_short";
        synchronized (user) {
            if (user.hasPassword()) {
                if (user.isLockedOut()) return "locked";
                if (currentPassword == null || currentPassword.isEmpty()) return "current_required";
                if (!checkPasswordCounting(user, currentPassword, ipAddress)) return "wrong_password";
            }
            boolean had = user.hasPassword();
            user.setPasswordHash(hashPassword(newPassword));
            user.setHasPassword(true);
            saveUsers();
            logAuditEvent(had ? "PASSWORD_CHANGED" : "PASSWORD_SET", user.getUsername(), ipAddress, "Own password " + (had ? "changed" : "set"));
        }
        DashboardUserSyncWebhook.notify("user_updated", user);
        return null;
    }

    /**
     * Self-service password removal (back to Minecraft-only login). Needs the current password.
     *
     * @return null on success, else an error code: no_password, current_required, wrong_password, locked
     */
    public String removeOwnPassword(User user, String currentPassword, String ipAddress) {
        synchronized (user) {
            if (!user.hasPassword()) return "no_password";
            if (!hasOtherLogin(user)) return "no_other_login";
            if (user.isLockedOut()) return "locked";
            if (currentPassword == null || currentPassword.isEmpty()) return "current_required";
            if (!checkPasswordCounting(user, currentPassword, ipAddress)) return "wrong_password";
            clearPassword(user);
            logAuditEvent("PASSWORD_REMOVED", user.getUsername(), ipAddress, "Own password removed");
        }
        DashboardUserSyncWebhook.notify("user_updated", user);
        return null;
    }

    /**
     * An account can drop its password only if it can still log in another way, i.e. it belongs
     * to a Minecraft player. Otherwise (the default admin) removing it would lock the account out.
     */
    public static boolean hasOtherLogin(User user) {
        return user.getMcUuid() != null && !user.getMcUuid().isBlank();
    }

    /**
     * Admin action from the Users page: removes the account's password (Minecraft login only).
     *
     * @return null on success, else no_other_login
     */
    public String removePasswordAsAdmin(String userId) {
        User user = users.get(userId);
        if (user == null) {
            throw new IllegalArgumentException("User not found");
        }
        synchronized (user) {
            if (!hasOtherLogin(user)) return "no_other_login";
            clearPassword(user);
        }
        revokeOtherSessions(user.getId(), null);
        logAuditEvent("PASSWORD_REMOVED", user.getUsername(), "system", "Password removed by an admin");
        DashboardUserSyncWebhook.notify("user_updated", user);
        return null;
    }

    private void clearPassword(User user) {
        user.setPasswordHash("");
        user.setHasPassword(false);
        user.setFailedLoginAttempts(0);
        user.setLockoutUntil(0);
        saveUsers();
    }
    
    /**
     * Role chosen by an admin in the Users page: sets the role and pins it
     * ({@code roleSource: manual}) so logins never recompute it from permissions.
     */
    public void setManualRole(String userId, User.Role newRole) {
        User user = users.get(userId);
        if (user == null) {
            throw new IllegalArgumentException("User not found");
        }
        User.Role oldRole = user.getRole();
        user.setRole(newRole);
        user.setRoleSyncManaged(false);
        user.setRoleSource(User.ROLE_SOURCE_MANUAL);
        saveUsers();

        logAuditEvent("ROLE_CHANGED", user.getUsername(), "system", "Role pinned by an admin: " + oldRole + " to " + newRole);
        DashboardUserSyncWebhook.notify("user_updated", user);
    }

    /** Hands the role back to permissions: the next login recomputes it. */
    public void unpinRole(String userId) {
        User user = users.get(userId);
        if (user == null) {
            throw new IllegalArgumentException("User not found");
        }
        user.setRoleSource(User.ROLE_SOURCE_PERMISSIONS);
        saveUsers();
        logAuditEvent("ROLE_UNPINNED", user.getUsername(), "system", "Role now follows permissions");
        DashboardUserSyncWebhook.notify("user_updated", user);
    }

    /**
     * Update user role. Clears {@code roleSyncManaged} so the
     * permission-driven role-sync task ({@link PermissionRoleSyncTask}) never overwrites a role
     * an admin deliberately chose.
     */
    public void updateUserRole(String userId, User.Role newRole) {
        updateUserRole(userId, newRole, false);
    }

    /**
     * @param syncManaged true if this change comes from {@link PermissionRoleSyncTask} rather
     *                    than a manual admin action — marks the row so the task knows it's safe
     *                    to later downgrade without clobbering a deliberate manual override.
     */
    public void updateUserRole(String userId, User.Role newRole, boolean syncManaged) {
        User user = users.get(userId);
        if (user == null) {
            throw new IllegalArgumentException("User not found");
        }

        User.Role oldRole = user.getRole();
        user.setRole(newRole);
        user.setRoleSyncManaged(syncManaged);
        saveUsers();

        logAuditEvent("ROLE_CHANGED", user.getUsername(), syncManaged ? "permission-sync" : "system",
            "Role changed from " + oldRole + " to " + newRole);
        DashboardUserSyncWebhook.notify("user_updated", user);
    }

    /**
     * Sets a user to {@link User.Role#CUSTOM} with an explicit tab-permission set, atomically —
     * used by {@link PermissionRoleSyncTask} when a player's in-game group matches a
     * {@code webDashboard.groupPermissions} entry (rather than the single admin group, which
     * still goes through the plain {@link #updateUserRole} above). Replaces the user's entire
     * {@code permissions} set with exactly {@code tabPermissions} — this method is CUSTOM-role's
     * only writer, so stale entries from a previous, different group match never linger.
     */
    public void updateUserRoleAndPermissions(String userId, java.util.Set<String> tabPermissions, boolean syncManaged) {
        User user = users.get(userId);
        if (user == null) {
            throw new IllegalArgumentException("User not found");
        }

        User.Role oldRole = user.getRole();
        user.setRole(User.Role.CUSTOM);
        user.setRoleSyncManaged(syncManaged);
        for (String existing : user.getPermissions()) {
            user.removePermission(existing);
        }
        for (String granted : tabPermissions) {
            user.addPermission(granted);
        }
        saveUsers();

        logAuditEvent("ROLE_CHANGED", user.getUsername(), syncManaged ? "permission-sync" : "system",
            "Role changed from " + oldRole + " to CUSTOM (" + tabPermissions.size() + " tab permission(s))");
        DashboardUserSyncWebhook.notify("user_updated", user);
    }

    /** Finds the dashboard user (if any) already linked to a given Minecraft UUID. */
    public User getUserByMcUuid(String mcUuid) {
        if (mcUuid == null) return null;
        return users.values().stream()
            .filter(u -> mcUuid.equalsIgnoreCase(u.getMcUuid()))
            .findFirst()
            .orElse(null);
    }

    /** Login name lookup: the dashboard username first, else the Minecraft name of a linked account. */
    public User getUserByLoginName(String name) {
        if (name == null || name.isBlank()) return null;
        User byUsername = getUserByUsername(name);
        if (byUsername != null) return byUsername;
        // Only when exactly one account has that Minecraft name; two would be a guess.
        List<User> matches = users.values().stream()
            .filter(u -> name.equalsIgnoreCase(u.getMcUsername()))
            .limit(2)
            .collect(Collectors.toList());
        return matches.size() == 1 ? matches.get(0) : null;
    }

    /**
     * The shared account rules (access, role, account order) wired to this manager's storage,
     * the real permission system and the old registration records.
     */
    public synchronized DashboardAccountResolver getAccountResolver() {
        if (resolver == null) {
            resolver = new DashboardAccountResolver(
                new DashboardAccountResolver.AccountStore() {
                    @Override public User findByMcUuid(String mcUuid) { return getUserByMcUuid(mcUuid); }
                    @Override public User findByUsername(String username) { return getUserByUsername(username); }
                    @Override public User createPasswordless(String username, User.Role role, String mcUuid) {
                        return AuthenticationManager.this.createPasswordlessUser(username, null, role, mcUuid);
                    }
                    @Override public void save() { saveUsers(); }
                },
                (uuid, node) -> com.zerog.neoessentials.api.permissions.PermissionAPI.hasPermission(uuid, node),
                uuid -> {
                    DashboardAccountRegistration registration = DashboardRegistrationManager.getInstance().getRegistration(uuid);
                    return registration == null ? null : registration.getDashboardUsername();
                },
                uuid -> {
                    DiscordUser linked = DiscordAuthProvider.getInstance().getLinkedAccountByUuid(uuid);
                    return linked != null && linked.isLinked() ? linked.getDiscordId() : null;
                },
                com.zerog.neoessentials.config.ConfigManager::isRoleSyncEnabled);
        }
        return resolver;
    }

    /**
     * Enable/disable user account
     */
    public void setUserEnabled(String userId, boolean enabled) {
        User user = users.get(userId);
        if (user == null) {
            throw new IllegalArgumentException("User not found");
        }
        
        user.setEnabled(enabled);
        saveUsers();

        logAuditEvent(enabled ? "USER_ENABLED" : "USER_DISABLED",
            user.getUsername(), "system", "Account " + (enabled ? "enabled" : "disabled"));
        DashboardUserSyncWebhook.notify("user_updated", user);
    }
    
    /**
     * Delete user account
     */
    public void deleteUser(String userId) {
        User user = users.get(userId);
        if (user == null) {
            throw new IllegalArgumentException("User not found");
        }
        
        users.remove(userId);
        userIdByUsername.remove(user.getUsername().toLowerCase());
        saveUsers();
        
        // Invalidate all sessions for this user
        sessions.values().stream()
            .filter(s -> s.getUserId().equals(userId))
            .forEach(Session::invalidate);
        
        logAuditEvent("USER_DELETED", user.getUsername(), "system", "Account deleted");
        DashboardUserSyncWebhook.notify("user_deleted", user);
    }
    
    /**
     * Get user by ID
     */
    public User getUser(String userId) {
        return users.get(userId);
    }
    
    /**
     * Get user by username
     */
    public User getUserByUsername(String username) {
        String userId = userIdByUsername.get(username.toLowerCase());
        return userId != null ? users.get(userId) : null;
    }
    
    /**
     * Get all users
     */
    public Collection<User> getAllUsers() {
        return new ArrayList<>(users.values());
    }
    
    /**
     * Get all active sessions
     */
    public Collection<Session> getActiveSessions() {
        return sessions.values().stream()
            .filter(Session::isValid)
            .collect(Collectors.toList());
    }
    
    /**
     * Generate random password with letters, numbers, and special characters
     */
    private String generateRandomPassword(int length) {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!@#$%^&*";
        SecureRandom random = new SecureRandom();
        StringBuilder password = new StringBuilder();
        
        for (int i = 0; i < length; i++) {
            password.append(chars.charAt(random.nextInt(chars.length())));
        }
        
        return password.toString();
    }
    
    /**
     * Check if user has permission
     */
    public boolean hasPermission(String sessionId, String permission) {
        Session session = validateSession(sessionId);
        if (session == null) {
            return false;
        }

        User user = users.get(session.getUserId());
        if (user == null) {
            return false;
        }

        return user.hasPermission(permission);
    }
    
    // PBKDF2 parameters for password hashing — 120k iterations is a reasonable modern default
    // (OWASP recommends 600k for PBKDF2-SHA256 as of 2023, but this runs on the same thread
    // as game-server request handling, so a lower cost factor avoids adding a noticeable
    // per-login stall; still ~1000x more expensive to brute-force than the old unsalted SHA-256).
    private static final int PBKDF2_ITERATIONS = 120_000;
    private static final int PBKDF2_KEY_LENGTH_BITS = 256;
    private static final int SALT_LENGTH_BYTES = 16;

    /**
     * Hash a password with a fresh random salt using PBKDF2WithHmacSHA256.
     * Stored format: {@code <hex salt>:<hex hash>}.
     *
     * <p>Previously this was a single unsalted SHA-256 digest of the password — trivially
     * crackable via rainbow tables/GPU brute force if {@code dashboard_users.json} ever leaked.
     * See {@link #verifyPassword(String, String)} for the backward-compatible check against
     * accounts hashed before this fix.</p>
     */
    public String hashPassword(String password) {
        byte[] salt = new byte[SALT_LENGTH_BYTES];
        new java.security.SecureRandom().nextBytes(salt);
        byte[] hash = pbkdf2(password, salt);
        return bytesToHex(salt) + ":" + bytesToHex(hash);
    }

    /**
     * Verifies {@code password} against a stored hash, supporting both the current salted
     * PBKDF2 format ({@code salt:hash}) and the legacy unsalted-SHA-256 format (a bare 64-char
     * hex digest, from accounts created before this fix). Legacy accounts keep working but
     * should be migrated by changing their password, which re-hashes with the new scheme.
     */
    public boolean verifyPassword(String password, String storedHash) {
        if (storedHash == null || storedHash.isEmpty() || password == null) return false;
        int sep = storedHash.indexOf(':');
        if (sep < 0) {
            // Legacy unsalted SHA-256 — constant-time compare to avoid a timing side-channel.
            return java.security.MessageDigest.isEqual(
                legacySha256(password).getBytes(StandardCharsets.UTF_8),
                storedHash.getBytes(StandardCharsets.UTF_8));
        }
        try {
            byte[] salt = hexToBytes(storedHash.substring(0, sep));
            byte[] expected = hexToBytes(storedHash.substring(sep + 1));
            byte[] actual = pbkdf2(password, salt);
            return java.security.MessageDigest.isEqual(actual, expected);
        } catch (Exception e) {
            NeoLog.warn(LOGGER, LogCategory.WEB_DASHBOARD, "Failed to verify password hash: {}", e.getMessage());
            return false;
        }
    }

    private byte[] pbkdf2(String password, byte[] salt) {
        try {
            var spec = new javax.crypto.spec.PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_LENGTH_BITS);
            var factory = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return factory.generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new RuntimeException("Failed to hash password", e);
        }
    }

    private String legacySha256(String password) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(password.getBytes(StandardCharsets.UTF_8));
            return bytesToHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 algorithm not found", e);
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder hexString = new StringBuilder();
        for (byte b : bytes) {
            String hex = Integer.toHexString(0xff & b);
            if (hex.length() == 1) hexString.append('0');
            hexString.append(hex);
        }
        return hexString.toString();
    }

    private static byte[] hexToBytes(String hex) {
        int len = hex.length();
        byte[] data = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            data[i / 2] = (byte) ((Character.digit(hex.charAt(i), 16) << 4) + Character.digit(hex.charAt(i + 1), 16));
        }
        return data;
    }
    
    /**
     * Load users from the active {@link com.zerog.neoessentials.storage.DataStore}.
     */
    private void loadUsers() {
        if (!store.hasAnyData(COLLECTION)) {
            // A fixed default password ("admin123") would let anyone who can reach the
            // dashboard HTTP port log in as admin immediately, before the operator ever gets
            // a chance to change it. Generate a random one instead and print it once. Admins
            // normally log in with Minecraft (/dashboard); this account is the fallback.
            String tempPassword = generateRandomPassword(12);
            createUser("admin", tempPassword, "admin@localhost", User.Role.ADMIN);
            NeoLog.warn(LOGGER, LogCategory.WEB_DASHBOARD, "=================================================================");
            NeoLog.warn(LOGGER, LogCategory.WEB_DASHBOARD, "Created default dashboard admin account, username: admin");
            NeoLog.warn(LOGGER, LogCategory.WEB_DASHBOARD, "Password (shown once): {}", tempPassword);
            NeoLog.warn(LOGGER, LogCategory.WEB_DASHBOARD, "Players with the neoessentials.dashboard.access permission can log in with /dashboard instead.");
            NeoLog.warn(LOGGER, LogCategory.WEB_DASHBOARD, "=================================================================");
            return;
        }

        boolean migrated = false;
        Set<String> legacyMinecraftIds = new HashSet<>();
        for (JsonObject userJson : store.getAll(COLLECTION).values()) {
            String id = userJson.get("id").getAsString();
            String username = userJson.get("username").getAsString();
            String passwordHash = userJson.has("passwordHash") && !userJson.get("passwordHash").isJsonNull()
                ? userJson.get("passwordHash").getAsString() : "";
            String email = userJson.has("email") && !userJson.get("email").isJsonNull() ? userJson.get("email").getAsString() : null;
            User.Role role = User.Role.valueOf(userJson.get("role").getAsString());
            boolean enabled = userJson.get("enabled").getAsBoolean();
            long createdAt = userJson.get("createdAt").getAsLong();

            Set<String> permissions = new HashSet<>();
            if (userJson.has("permissions")) {
                JsonArray permsArray = userJson.getAsJsonArray("permissions");
                permsArray.forEach(p -> permissions.add(p.getAsString()));
            }

            User user = new User(id, username, passwordHash, email, role, enabled, createdAt, permissions);

            // Old requiresPasswordChange / isTempPassword flags are no longer used: such accounts
            // simply log in normally. hasPassword is new; accounts saved before it existed count
            // as having a password, except the ones the old auto-login/Discord code made with a
            // random password nobody knew (recognisable by their placeholder email). Nobody could
            // have changed such a password themselves (the old change-password needed the old,
            // unknown one), so the exception holds unless an admin issued a temporary password
            // for it (flags still set): that one is known to the admin and keeps working.
            boolean adminIssuedPassword =
                (userJson.has("isTempPassword") && userJson.get("isTempPassword").getAsBoolean())
                || (userJson.has("requiresPasswordChange") && userJson.get("requiresPasswordChange").getAsBoolean());
            if (userJson.has("hasPassword") && !userJson.get("hasPassword").isJsonNull()) {
                user.setHasPassword(userJson.get("hasPassword").getAsBoolean());
            } else if (isAutoCreatedPlaceholderEmail(email) && !adminIssuedPassword) {
                user.setHasPassword(false);
                migrated = true;
            }
            if (userJson.has("roleSource") && !userJson.get("roleSource").isJsonNull()) {
                user.setRoleSource(userJson.get("roleSource").getAsString());
            } else {
                // Accounts from before roleSource existed had their role chosen by an admin (or
                // by the old code): keep it. Only accounts the Minecraft login makes from now on
                // follow permissions. Saved once below.
                user.setRoleSource(User.ROLE_SOURCE_MANUAL);
                migrated = true;
            }
            if (userJson.has("roleSyncManaged")) {
                user.setRoleSyncManaged(userJson.get("roleSyncManaged").getAsBoolean());
            }
            if (userJson.has("mcUuid") && !userJson.get("mcUuid").isJsonNull()) {
                user.setMcUuid(userJson.get("mcUuid").getAsString());
            }
            if (userJson.has("mcUsername") && !userJson.get("mcUsername").isJsonNull()) {
                user.setMcUsername(userJson.get("mcUsername").getAsString());
            }
            // Accounts the old Minecraft auto-login made have the player's UUID in their email
            // (<uuid>@minecraft) but no mcUuid. Set it, so the new login finds the account instead
            // of making "Name_2". Those accounts always followed permissions, so they keep doing so.
            if ((user.getMcUuid() == null || user.getMcUuid().isBlank()) && email != null
                && email.toLowerCase(Locale.ROOT).endsWith("@minecraft")) {
                try {
                    String uuidText = UUID.fromString(email.substring(0, email.length() - "@minecraft".length())).toString();
                    user.setMcUuid(uuidText);
                    legacyMinecraftIds.add(id);
                    migrated = true;
                } catch (IllegalArgumentException notAUuid) {
                    // not one of ours: leave it alone
                }
            }
            // Login history / lockout state — previously never persisted, so it
            // silently reset to "never logged in" / "not locked out" on every
            // server restart instead of surviving across reboots.
            if (userJson.has("lastLoginAt")) {
                user.setLastLoginAt(userJson.get("lastLoginAt").getAsLong());
            }
            if (userJson.has("lastLoginIp") && !userJson.get("lastLoginIp").isJsonNull()) {
                user.setLastLoginIp(userJson.get("lastLoginIp").getAsString());
            }
            if (userJson.has("failedLoginAttempts")) {
                user.setFailedLoginAttempts(userJson.get("failedLoginAttempts").getAsInt());
            }
            if (userJson.has("lockoutUntil")) {
                user.setLockoutUntil(userJson.get("lockoutUntil").getAsLong());
            }

            if (legacyMinecraftIds.remove(id) && !userJson.has("roleSource")) {
                user.setRoleSource(User.ROLE_SOURCE_PERMISSIONS);
            }

            users.put(id, user);
            userIdByUsername.put(username.toLowerCase(), id);
        }

        if (migrated) {
            saveUsers(); // persist the one-time upgrade (roleSource, hasPassword, mcUuid)
        }

        NeoLog.info(LOGGER, LogCategory.WEB_DASHBOARD, "Loaded {} users from storage", users.size());
    }

    private static boolean isAutoCreatedPlaceholderEmail(String email) {
        if (email == null) return false;
        String lower = email.toLowerCase(Locale.ROOT);
        return lower.endsWith("@minecraft") || lower.endsWith("@discord.link") || lower.endsWith("@discord.oauth");
    }

    /**
     * Persist the full user-account map into the DataStore, one record per user (id ->
     * JsonObject). Called after every mutation, same as the old bulk file rewrite — just
     * routed through {@code store.put(...)} per user instead of one big JSON file write.
     */
    public void saveUsers() {
        for (User user : users.values()) {
            if (!store.put(COLLECTION, user.getId(), userToJson(user))) {
                NeoLog.error(LOGGER, LogCategory.WEB_DASHBOARD, "Failed to persist {}/{} to storage - this change may be lost on restart.", COLLECTION, user.getId());
            }
        }
    }

    /** Manual field-by-field JsonObject build — mirrors the pre-migration file format exactly. */
    private JsonObject userToJson(User user) {
        JsonObject userJson = new JsonObject();
        userJson.addProperty("id", user.getId());
        userJson.addProperty("username", user.getUsername());
        userJson.addProperty("passwordHash", user.getPasswordHash() == null ? "" : user.getPasswordHash());
        userJson.addProperty("email", user.getEmail());
        userJson.addProperty("role", user.getRole().name());
        userJson.addProperty("enabled", user.isEnabled());
        userJson.addProperty("createdAt", user.getCreatedAt());
        userJson.addProperty("hasPassword", user.hasPassword());
        userJson.addProperty("roleSource", user.getRoleSource());
        userJson.addProperty("roleSyncManaged", user.isRoleSyncManaged());
        userJson.addProperty("mcUuid", user.getMcUuid());
        userJson.addProperty("mcUsername", user.getMcUsername());
        userJson.addProperty("lastLoginAt", user.getLastLoginAt());
        userJson.addProperty("lastLoginIp", user.getLastLoginIp());
        userJson.addProperty("failedLoginAttempts", user.getFailedLoginAttempts());
        userJson.addProperty("lockoutUntil", user.getLockoutUntil());

        JsonArray permsArray = new JsonArray();
        user.getPermissions().forEach(permsArray::add);
        userJson.add("permissions", permsArray);

        return userJson;
    }

    /**
     * One-time import of the legacy dashboard_users.json into the active DataStore, if
     * it's still empty and storage.autoMigrate is enabled. Every field — including
     * passwordHash, the salt embedded within it ("salt:hash"), lockout state, and login
     * history (lastLoginAt/lastLoginIp) — is copied verbatim; the legacy file is already
     * the same shape produced by {@link #userToJson(User)}, so records pass through
     * untouched rather than being re-parsed/re-serialized field by field.
     */
    private void migrateLegacyFileIfNeeded() {
        if (store.hasAnyData(COLLECTION)) return;
        if (!com.zerog.neoessentials.config.ConfigManager.getInstance().isStorageAutoMigrateEnabled()) return;

        File file = new File(com.zerog.neoessentials.util.ResourceUtil.DATA_DIR, "dashboard_users.json");
        if (!file.exists()) return;

        int migrated = 0;
        try (FileReader reader = new FileReader(file, StandardCharsets.UTF_8)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            if (root != null && root.has("users")) {
                for (JsonElement element : root.getAsJsonArray("users")) {
                    JsonObject userJson = element.getAsJsonObject().deepCopy();
                    if (!userJson.has("id")) continue;
                    if (!store.put(COLLECTION, userJson.get("id").getAsString(), userJson)) {
                        NeoLog.error(LOGGER, LogCategory.WEB_DASHBOARD, "Failed to persist {}/{} to storage - this change may be lost on restart.", COLLECTION, userJson.get("id").getAsString());
                    }
                    migrated++;
                }
            }
        } catch (IOException e) {
            NeoLog.error(LOGGER, LogCategory.WEB_DASHBOARD, "Failed to migrate legacy dashboard_users.json", e);
        }

        if (migrated > 0) {
            NeoLog.info(LOGGER, LogCategory.WEB_DASHBOARD, "AuthenticationManager: migrated {} user account(s) from legacy file into the '{}' storage backend.",
                migrated, com.zerog.neoessentials.storage.StorageManager.getInstance().getActiveType());
        }
    }
    
    /**
     * Log audit event
     */
    public void logAuditEvent(String eventType, String username, String ipAddress, String details) {
        try {
            username = cleanForLog(username);
            ipAddress = cleanForLog(ipAddress);
            details = cleanForLog(details);
            Path parent = AUDIT_LOG.getParent();
            if (parent != null && !Files.exists(parent)) {
                Files.createDirectories(parent);
            }
            
            String timestamp = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
            String logEntry = String.format("[%s] %s | User: %s | IP: %s | %s%n", 
                timestamp, eventType, username, ipAddress, details);
            
            Files.writeString(AUDIT_LOG, logEntry, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            
            NeoLog.info(LOGGER, LogCategory.WEB_DASHBOARD, "AUDIT: {}", logEntry.trim());
        } catch (IOException e) {
            NeoLog.error(LOGGER, LogCategory.WEB_DASHBOARD, "Failed to write audit log", e);
        }
    }
    
    /** Keeps one audit entry on one line, whatever a client sent. */
    private static String cleanForLog(String text) {
        return text == null ? "" : text.replace('\r', ' ').replace('\n', ' ');
    }

    /**
     * Start background task to clean up expired sessions
     */
    private void startSessionCleanupTask() {
        Timer timer = new Timer("SessionCleanup", true);
        timer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                int removed = 0;
                Iterator<Map.Entry<String, Session>> iterator = sessions.entrySet().iterator();
                while (iterator.hasNext()) {
                    Map.Entry<String, Session> entry = iterator.next();
                    if (!entry.getValue().isValid()) {
                        iterator.remove();
                        removed++;
                    }
                }
                if (removed > 0) {
                    NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "Cleaned up {} expired sessions", removed);
                }
            }
        }, 60000, 60000); // Run every minute
    }
}
