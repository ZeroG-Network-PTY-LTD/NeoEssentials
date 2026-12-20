package com.zerog.neoessentials.webdashboard.security;

import java.util.Locale;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Decides which dashboard account a verified Minecraft player gets, and whether they may log in
 * at all. Pure logic with no server or storage dependencies, so it can be unit tested; the real
 * wiring lives in {@link AuthenticationManager#getAccountResolver()}.
 *
 * <p>Rules (see docs/dashboard-login.md):
 * <ol>
 *   <li>Access: every login needs {@value #NODE_ACCESS} for the player's UUID at that moment.</li>
 *   <li>Account: the account with this {@code mcUuid}; else the account of an old
 *       {@code dashboard_registrations} record (its {@code mcUuid} is set, one time); else a new
 *       account named after the Minecraft name, with {@code _2}, {@code _3}... on a name clash.</li>
 *   <li>Role: from permissions at every login (admin, moderator, manage, else viewer) unless an
 *       admin pinned it ({@code roleSource: manual}).</li>
 * </ol>
 */
public final class DashboardAccountResolver {

    public static final String NODE_ACCESS = "neoessentials.dashboard.access";
    public static final String NODE_ADMIN = "neoessentials.dashboard.admin";
    public static final String NODE_MODERATOR = "neoessentials.dashboard.moderator";
    public static final String NODE_MANAGE = "neoessentials.dashboard.manage";

    /** Account storage the resolver works against. */
    public interface AccountStore {
        User findByMcUuid(String mcUuid);
        User findByUsername(String username);
        /** Creates and stores a new account that has no password, already tied to {@code mcUuid}. */
        User createPasswordless(String username, User.Role role, String mcUuid);
        /** Persists changes made to accounts returned by this store. */
        void save();
    }

    /** Permission lookup (works for offline UUIDs too). */
    public interface Permissions {
        boolean has(UUID uuid, String node);
    }

    /** The old {@code dashboard_registrations} record for a UUID, read only to migrate. */
    public interface LegacyRegistrations {
        /** The dashboard username the old registration pointed at, or null. */
        String dashboardUsernameFor(UUID uuid);
    }

    /** The Discord id a player's Minecraft account is linked to (via the companion bot), or null. */
    public interface DiscordLinks {
        String discordIdFor(UUID uuid);
    }

    public enum Refusal { NO_ACCESS, DISABLED, NO_ACCOUNT }

    /** Either an account (and whether it was just created) or the reason it was refused. */
    public record Result(User user, boolean created, Refusal refusal) {
        public boolean ok() { return user != null; }

        static Result ok(User user, boolean created) { return new Result(user, created, null); }

        static Result refused(Refusal refusal) { return new Result(null, false, refusal); }
    }

    private final AccountStore store;
    private final Permissions permissions;
    private final LegacyRegistrations legacy;
    private final DiscordLinks discordLinks;
    private final BooleanSupplier roleSyncEnabled;

    /**
     * @param discordLinks    used once to take over accounts the old Discord login made (nullable)
     * @param roleSyncEnabled whether the optional role-sync task runs; only then do the roles it
     *                        granted (ADMIN, CUSTOM) stay out of the permission recompute
     */
    public DashboardAccountResolver(AccountStore store, Permissions permissions, LegacyRegistrations legacy,
                                    DiscordLinks discordLinks, BooleanSupplier roleSyncEnabled) {
        this.store = store;
        this.permissions = permissions;
        this.legacy = legacy;
        this.discordLinks = discordLinks;
        this.roleSyncEnabled = roleSyncEnabled == null ? () -> false : roleSyncEnabled;
    }

    /** Role a player's permissions give them. */
    public User.Role roleFromPermissions(UUID uuid) {
        // Strongest first, so a player with several nodes gets the highest role.
        if (permissions.has(uuid, NODE_ADMIN)) return User.Role.ADMIN;
        if (permissions.has(uuid, NODE_MANAGE)) return User.Role.OPERATOR;
        if (permissions.has(uuid, NODE_MODERATOR)) return User.Role.MODERATOR;
        return User.Role.VIEWER;
    }

    public boolean hasAccess(UUID uuid) {
        return uuid != null && permissions.has(uuid, NODE_ACCESS);
    }

    /**
     * Finds or creates the account for a player who just proved who they are in game.
     *
     * @param allowCreate false to refuse instead of creating a new account (Discord login with
     *                    auto-registration turned off)
     * @param minimumRole optional floor for the role (Discord role mapping); ignored for pinned roles
     */
    public synchronized Result resolve(UUID uuid, String mcName, boolean allowCreate, User.Role minimumRole) {
        if (uuid == null || mcName == null || mcName.isBlank()) return Result.refused(Refusal.NO_ACCOUNT);
        if (!hasAccess(uuid)) return Result.refused(Refusal.NO_ACCESS);

        String uuidText = uuid.toString();
        boolean created = false;
        User user = store.findByMcUuid(uuidText);

        if (user == null) {
            user = migrateLegacy(uuid, uuidText);
        }
        if (user == null) {
            user = migrateDiscordAccount(uuid, uuidText, mcName);
        }
        if (user == null) {
            if (!allowCreate) return Result.refused(Refusal.NO_ACCOUNT);
            user = store.createPasswordless(freeUsername(mcName),
                User.higher(roleFromPermissions(uuid), minimumRole), uuidText);
            created = true;
        }
        if (!user.isEnabled()) return Result.refused(Refusal.DISABLED);

        user.setMcUsername(mcName);
        applyRole(user, uuid, minimumRole);
        store.save();
        return Result.ok(user, created);
    }

    /**
     * Access and role check for an account that logs in another way (password) or is already
     * logged in. Accounts without a Minecraft UUID (the default admin) are not tied to a player
     * and always pass.
     */
    public synchronized Result recheck(User user) {
        if (user == null) return Result.refused(Refusal.NO_ACCOUNT);
        if (!user.isEnabled()) return Result.refused(Refusal.DISABLED);
        String mcUuid = user.getMcUuid();
        if (mcUuid == null || mcUuid.isBlank()) return Result.ok(user, false);

        UUID uuid;
        try {
            uuid = UUID.fromString(mcUuid);
        } catch (IllegalArgumentException malformed) {
            return Result.refused(Refusal.NO_ACCESS);
        }
        if (!hasAccess(uuid)) return Result.refused(Refusal.NO_ACCESS);

        User.Role before = user.getRole();
        applyRole(user, uuid, null);
        if (user.getRole() != before) store.save();
        return Result.ok(user, false);
    }

    /** Step 2 of the account order: take over the account of an old registration record. */
    private User migrateLegacy(UUID uuid, String uuidText) {
        String legacyName = legacy == null ? null : legacy.dashboardUsernameFor(uuid);
        if (legacyName == null || legacyName.isBlank()) return null;
        User candidate = store.findByUsername(legacyName);
        if (candidate == null) return null;
        String existing = candidate.getMcUuid();
        if (existing != null && !existing.isBlank() && !existing.equalsIgnoreCase(uuidText)) {
            return null; // belongs to someone else; do not take it over
        }
        candidate.setMcUuid(uuidText);
        return candidate;
    }

    /**
     * Accounts the old Discord login made are named after the Minecraft name, have no mcUuid and
     * the placeholder email {@code <discordId>@discord.link}. Take one over only when the player's
     * Minecraft account is linked to exactly that Discord id, so nobody inherits it by name alone.
     */
    private User migrateDiscordAccount(UUID uuid, String uuidText, String mcName) {
        if (discordLinks == null) return null;
        User candidate = store.findByUsername(mcName);
        if (candidate == null) return null;
        String existing = candidate.getMcUuid();
        if (existing != null && !existing.isBlank()) return null;
        String email = candidate.getEmail();
        String suffix = "@discord.link";
        if (email == null || !email.toLowerCase(Locale.ROOT).endsWith(suffix)) return null;
        String discordId = discordLinks.discordIdFor(uuid);
        if (discordId == null || !discordId.equals(email.substring(0, email.length() - suffix.length()))) return null;
        candidate.setMcUuid(uuidText);
        return candidate;
    }

    /** name, then name_2, name_3 ... until the username is free (case-insensitive). */
    private String freeUsername(String mcName) {
        String candidate = mcName;
        int suffix = 2;
        while (store.findByUsername(candidate.toLowerCase(Locale.ROOT)) != null) {
            candidate = mcName + "_" + suffix++;
        }
        return candidate;
    }

    private void applyRole(User user, UUID uuid, User.Role minimumRole) {
        if (user.isRoleManual()) return;
        // While the optional role-sync task runs, it owns ADMIN/CUSTOM roles it granted itself.
        if (roleSyncEnabled.getAsBoolean() && user.isRoleSyncManaged() && (user.getRole() == User.Role.ADMIN || user.getRole() == User.Role.CUSTOM)) return;
        user.setRole(User.higher(roleFromPermissions(uuid), minimumRole));
    }
}
