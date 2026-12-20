package com.zerog.neoessentials.webdashboard.security;

import java.util.*;

/**
 * Represents a dashboard user with authentication and permission data
 */
public class User {
    private final String id;
    private final String username;
    private String passwordHash;
    private String email;
    private Role role;
    private boolean enabled;
    private final long createdAt;
    private long lastLoginAt;
    private String lastLoginIp;
    private int failedLoginAttempts;
    private long lockoutUntil;
    /** True when the account has a usable password. Accounts made by the Minecraft login start
     *  without one; the owner may set one in Settings (see POST /api/auth/password). */
    private boolean hasPassword;
    /** Where {@link #role} comes from: {@link #ROLE_SOURCE_PERMISSIONS} (recomputed from in-game
     *  permissions at every login, the default) or {@link #ROLE_SOURCE_MANUAL} (pinned by an
     *  admin in the Users page; never recomputed). */
    private String roleSource = ROLE_SOURCE_PERMISSIONS;
    /** True if {@link #role} was last set by the permission-driven role-sync task rather than a
     *  manual admin action — lets that task tell "should I downgrade this" apart from "an admin
     *  deliberately chose this role, leave it alone" without a separate lookup table. */
    private boolean roleSyncManaged;
    /** The Minecraft account this dashboard user belongs to (set at the first Minecraft login), or
     *  null for accounts that never logged in with Minecraft (e.g. the default admin). */
    private String mcUuid;
    private String mcUsername;
    private final Set<String> permissions;

    public static final String ROLE_SOURCE_PERMISSIONS = "permissions";
    public static final String ROLE_SOURCE_MANUAL = "manual";

    public enum Role {
        ADMIN,
        OPERATOR,
        MODERATOR,
        VIEWER,
        /** Access is defined entirely by this user's {@link #permissions} set (see
         *  {@link DashboardPermission}), not by one of the 4 fixed tiers above — granted by
         *  {@link PermissionRoleSyncTask} when a player's in-game group matches a
         *  {@code webDashboard.groupPermissions} entry rather than the single admin group/node.
         *  Added last (not inserted among the existing 4) so any code that happened to rely on
         *  those enum constants' ordinals stays unaffected. */
        CUSTOM
    }

    /**
     * The more powerful of two roles. The enum is declared strongest-first (ADMIN = 0), so the
     * lower ordinal wins; CUSTOM is a tab-grant role, not a tier, and ranks below VIEWER here.
     */
    public static Role higher(Role a, Role b) {
        if (a == null) return b;
        if (b == null) return a;
        return rank(a) >= rank(b) ? a : b;
    }

    private static int rank(Role role) {
        return role == Role.CUSTOM ? -1 : Role.CUSTOM.ordinal() - role.ordinal();
    }

    // Constructor for new user
    public User(String username, String passwordHash) {
        this.id = UUID.randomUUID().toString();
        this.username = username;
        this.passwordHash = passwordHash;
        this.role = Role.VIEWER;
        this.enabled = true;
        this.createdAt = System.currentTimeMillis();
        this.permissions = new HashSet<>();
        this.failedLoginAttempts = 0;
        this.lockoutUntil = 0;
        this.hasPassword = passwordHash != null && !passwordHash.isEmpty();
    }

    // Constructor for loaded user
    public User(String id, String username, String passwordHash, String email, Role role,
                boolean enabled, long createdAt, Set<String> permissions) {
        this.id = id;
        this.username = username;
        this.passwordHash = passwordHash;
        this.email = email;
        this.role = role;
        this.enabled = enabled;
        this.createdAt = createdAt;
        this.permissions = permissions != null ? new HashSet<>(permissions) : new HashSet<>();
        this.failedLoginAttempts = 0;
        this.lockoutUntil = 0;
        this.hasPassword = passwordHash != null && !passwordHash.isEmpty();
    }

    public boolean isLockedOut() {
        return System.currentTimeMillis() < lockoutUntil;
    }

    public boolean hasPermission(String permission) {
        if (role == Role.ADMIN) {
            return true;
        }
        return permissions.contains(permission) || permissions.contains("*");
    }

    /**
     * CUSTOM-role tab/action check — see {@link DashboardPermission}. ADMIN always passes (same
     * as {@link #hasPermission(String)}); a non-CUSTOM, non-ADMIN role (OPERATOR/MODERATOR/VIEWER)
     * never has tab-string permissions stored, so this correctly returns false for them — those
     * 3 roles are gated by each endpoint's own existing role checks instead, not by this method.
     */
    public boolean hasTabPermission(String tabId, boolean requireWrite) {
        if (role == Role.ADMIN) return true;
        if (role != Role.CUSTOM) return false;
        for (String granted : permissions) {
            if (DashboardPermission.satisfies(granted, tabId, requireWrite)) return true;
        }
        return false;
    }

    public void addPermission(String permission) {
        permissions.add(permission);
    }

    public void removePermission(String permission) {
        permissions.remove(permission);
    }
    
    public com.google.gson.JsonObject toJson() {
        com.google.gson.JsonObject json = new com.google.gson.JsonObject();
        json.addProperty("id", id);
        json.addProperty("username", username);
        json.addProperty("email", email);
        json.addProperty("role", role.name());
        json.addProperty("enabled", enabled);
        json.addProperty("createdAt", createdAt);
        json.addProperty("lastLoginAt", lastLoginAt);
        json.addProperty("lastLoginIp", lastLoginIp);
        json.addProperty("failedLoginAttempts", failedLoginAttempts);
        json.addProperty("lockoutUntil", lockoutUntil);
        json.addProperty("hasPassword", hasPassword());
        json.addProperty("roleSource", roleSource);
        json.addProperty("mcUuid", mcUuid);
        json.addProperty("mcUsername", mcUsername);

        com.google.gson.JsonArray permsArray = new com.google.gson.JsonArray();
        for (String perm : permissions) {
            permsArray.add(perm);
        }
        json.add("permissions", permsArray);
        
        return json;
    }

    /** The small public description of this account used by the login endpoints. */
    public com.google.gson.JsonObject toIdentityJson() {
        com.google.gson.JsonObject json = new com.google.gson.JsonObject();
        json.addProperty("username", username);
        json.addProperty("mcUuid", mcUuid);
        json.addProperty("mcUsername", mcUsername);
        json.addProperty("role", role.name());
        json.addProperty("hasPassword", hasPassword());
        return json;
    }

    /** Usable password present (flag set and a hash stored). */
    public boolean hasPassword() { return hasPassword && passwordHash != null && !passwordHash.isEmpty(); }

    // Getters
    public String getId() { return id; }
    public String getUsername() { return username; }
    public String getPasswordHash() { return passwordHash; }
    public String getEmail() { return email; }
    public Role getRole() { return role; }
    public boolean isEnabled() { return enabled; }
    public long getCreatedAt() { return createdAt; }
    public long getLastLoginAt() { return lastLoginAt; }
    public String getLastLoginIp() { return lastLoginIp; }
    public int getFailedLoginAttempts() { return failedLoginAttempts; }
    public long getLockoutUntil() { return lockoutUntil; }
    public String getRoleSource() { return roleSource; }
    public boolean isRoleManual() { return ROLE_SOURCE_MANUAL.equals(roleSource); }
    public boolean isRoleSyncManaged() { return roleSyncManaged; }
    public String getMcUuid() { return mcUuid; }
    public String getMcUsername() { return mcUsername; }
    public Set<String> getPermissions() { return new HashSet<>(permissions); }

    // Setters
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public void setEmail(String email) { this.email = email; }
    public void setRole(Role role) { this.role = role; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public void setLastLoginAt(long lastLoginAt) { this.lastLoginAt = lastLoginAt; }
    public void setLastLoginIp(String lastLoginIp) { this.lastLoginIp = lastLoginIp; }
    public void setFailedLoginAttempts(int failedLoginAttempts) { this.failedLoginAttempts = failedLoginAttempts; }
    public void setLockoutUntil(long lockoutUntil) { this.lockoutUntil = lockoutUntil; }
    public void setHasPassword(boolean hasPassword) { this.hasPassword = hasPassword; }
    public void setRoleSource(String roleSource) {
        this.roleSource = ROLE_SOURCE_MANUAL.equalsIgnoreCase(roleSource) ? ROLE_SOURCE_MANUAL : ROLE_SOURCE_PERMISSIONS;
    }
    public void setRoleSyncManaged(boolean roleSyncManaged) { this.roleSyncManaged = roleSyncManaged; }
    public void setMcUuid(String mcUuid) { this.mcUuid = mcUuid; }
    public void setMcUsername(String mcUsername) { this.mcUsername = mcUsername; }
}
