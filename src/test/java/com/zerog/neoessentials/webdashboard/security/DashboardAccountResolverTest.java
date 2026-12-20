package com.zerog.neoessentials.webdashboard.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Which dashboard account a verified player gets, and whether they may log in at all. */
class DashboardAccountResolverTest {
    static final UUID ALICE = UUID.fromString("165050d9-86e2-3846-9415-a9ba682ff149");
    static final UUID BOB = UUID.fromString("ec9241e2-5d64-3e78-a7a8-7cf43ac66ce9");

    /** Accounts kept in a list, found the way the real store finds them. */
    static class MemoryStore implements DashboardAccountResolver.AccountStore {
        final List<User> users = new ArrayList<>();
        int saves;

        @Override public User findByMcUuid(String mcUuid) {
            return users.stream().filter(u -> mcUuid.equalsIgnoreCase(u.getMcUuid())).findFirst().orElse(null);
        }

        @Override public User findByUsername(String username) {
            return users.stream().filter(u -> u.getUsername().equalsIgnoreCase(username)).findFirst().orElse(null);
        }

        @Override public User createPasswordless(String username, User.Role role, String mcUuid) {
            User user = new User(username, "");
            user.setRole(role);
            user.setMcUuid(mcUuid);
            users.add(user);
            return user;
        }

        @Override public void save() { saves++; }
    }

    MemoryStore store;
    /** Permission nodes each player has. */
    Map<UUID, Set<String>> granted;
    /** Old dashboard_registrations: Minecraft UUID to dashboard username. */
    Map<UUID, String> legacy;
    /** Discord ids the Minecraft accounts are linked to. */
    Map<UUID, String> discordIds;
    boolean roleSyncOn;
    DashboardAccountResolver resolver;

    @BeforeEach
    void setUp() {
        store = new MemoryStore();
        granted = new HashMap<>();
        legacy = new HashMap<>();
        discordIds = new HashMap<>();
        roleSyncOn = false;
        resolver = new DashboardAccountResolver(store,
            (uuid, node) -> granted.getOrDefault(uuid, Set.of()).contains(node),
            legacy::get,
            discordIds::get,
            () -> roleSyncOn);
    }

    void grant(UUID who, String... nodes) {
        granted.computeIfAbsent(who, k -> new HashSet<>()).addAll(List.of(nodes));
    }

    @Test
    void aPlayerWithAccessGetsAPasswordlessAccountNamedAfterThem() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);

        DashboardAccountResolver.Result result = resolver.resolve(ALICE, "Alice", true, null);

        assertTrue(result.ok());
        assertTrue(result.created());
        User user = result.user();
        assertEquals("Alice", user.getUsername());
        assertEquals(ALICE.toString(), user.getMcUuid());
        assertEquals("Alice", user.getMcUsername());
        assertFalse(user.hasPassword());
        assertEquals(User.Role.VIEWER, user.getRole());
        assertEquals(User.ROLE_SOURCE_PERMISSIONS, user.getRoleSource());
        assertTrue(store.saves > 0);
    }

    @Test
    void aPlayerWithoutAccessIsRefusedAndNothingIsCreated() {
        DashboardAccountResolver.Result result = resolver.resolve(ALICE, "Alice", true, null);

        assertFalse(result.ok());
        assertEquals(DashboardAccountResolver.Refusal.NO_ACCESS, result.refusal());
        assertTrue(store.users.isEmpty());
    }

    @Test
    void anExistingAccountIsFoundByUuidEvenAfterANameChange() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);
        User first = resolver.resolve(ALICE, "Alice", true, null).user();

        DashboardAccountResolver.Result again = resolver.resolve(ALICE, "AliceNew", true, null);

        assertTrue(again.ok());
        assertFalse(again.created());
        assertSame(first, again.user());
        assertEquals("Alice", again.user().getUsername(), "the account name does not change");
        assertEquals("AliceNew", again.user().getMcUsername(), "the Minecraft name is updated at every login");
        assertEquals(1, store.users.size());
    }

    @Test
    void losingTheAccessPermissionEndsTheAbilityToLogIn() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);
        resolver.resolve(ALICE, "Alice", true, null);
        granted.clear();

        DashboardAccountResolver.Result result = resolver.resolve(ALICE, "Alice", true, null);

        assertEquals(DashboardAccountResolver.Refusal.NO_ACCESS, result.refusal());
        assertEquals(1, store.users.size(), "the account itself stays");
    }

    @Test
    void theRoleFollowsPermissionsAtEveryLogin() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS, DashboardAccountResolver.NODE_MODERATOR);
        assertEquals(User.Role.MODERATOR, resolver.resolve(ALICE, "Alice", true, null).user().getRole());

        grant(ALICE, DashboardAccountResolver.NODE_MANAGE);
        assertEquals(User.Role.OPERATOR, resolver.resolve(ALICE, "Alice", true, null).user().getRole(),
            "with several nodes the higher role wins");

        grant(ALICE, DashboardAccountResolver.NODE_ADMIN);
        assertEquals(User.Role.ADMIN, resolver.resolve(ALICE, "Alice", true, null).user().getRole());

        granted.put(ALICE, new HashSet<>(Set.of(DashboardAccountResolver.NODE_ACCESS)));
        assertEquals(User.Role.VIEWER, resolver.resolve(ALICE, "Alice", true, null).user().getRole(),
            "a lost permission lowers the role");
    }

    @Test
    void aRolePinnedByAnAdminIsKept() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS, DashboardAccountResolver.NODE_ADMIN);
        User user = resolver.resolve(ALICE, "Alice", true, null).user();
        user.setRole(User.Role.MODERATOR);
        user.setRoleSource(User.ROLE_SOURCE_MANUAL);

        User again = resolver.resolve(ALICE, "Alice", true, null).user();

        assertEquals(User.Role.MODERATOR, again.getRole(), "manual wins over the admin permission");
    }

    @Test
    void aPinnedRoleIsAlsoKeptAgainstTheDiscordFloor() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);
        User user = resolver.resolve(ALICE, "Alice", true, null).user();
        user.setRoleSource(User.ROLE_SOURCE_MANUAL);

        assertEquals(User.Role.VIEWER, resolver.resolve(ALICE, "Alice", true, User.Role.ADMIN).user().getRole());
    }

    @Test
    void theDiscordRoleCanRaiseButNeverLowerTheRole() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS, DashboardAccountResolver.NODE_MODERATOR);

        assertEquals(User.Role.OPERATOR, resolver.resolve(ALICE, "Alice", true, User.Role.OPERATOR).user().getRole());
        assertEquals(User.Role.MODERATOR, resolver.resolve(ALICE, "Alice", true, User.Role.VIEWER).user().getRole());
    }

    @Test
    void anOldRegistrationIsTakenOverAndItsUuidSet() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);
        User old = new User("alice_dashboard", "salt:hash");
        old.setRole(User.Role.OPERATOR);
        store.users.add(old);
        legacy.put(ALICE, "alice_dashboard");

        DashboardAccountResolver.Result result = resolver.resolve(ALICE, "Alice", true, null);

        assertSame(old, result.user());
        assertFalse(result.created());
        assertEquals(ALICE.toString(), old.getMcUuid());
        assertTrue(old.hasPassword(), "an old account keeps its password");
        assertEquals(1, store.users.size());
    }

    @Test
    void anOldRegistrationThatBelongsToSomeoneElseIsNotTakenOver() {
        grant(BOB, DashboardAccountResolver.NODE_ACCESS);
        User stranger = new User("shared", "salt:hash");
        stranger.setMcUuid(ALICE.toString());
        store.users.add(stranger);
        legacy.put(BOB, "shared");

        DashboardAccountResolver.Result result = resolver.resolve(BOB, "Bob", true, null);

        assertNotSame(stranger, result.user());
        assertEquals("Bob", result.user().getUsername());
        assertEquals(ALICE.toString(), stranger.getMcUuid());
    }

    @Test
    void aMissingOldAccountFallsThroughToANewOne() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);
        legacy.put(ALICE, "deleted_account");

        DashboardAccountResolver.Result result = resolver.resolve(ALICE, "Alice", true, null);

        assertTrue(result.created());
        assertEquals("Alice", result.user().getUsername());
    }

    @Test
    void aNameTakenByAnotherAccountGetsASuffix() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);
        grant(BOB, DashboardAccountResolver.NODE_ACCESS);
        // "Bob" is the default-admin style account without a uuid; "Bob_2" belongs to someone else.
        store.users.add(new User("bob", "salt:hash"));
        User other = new User("Bob_2", "");
        other.setMcUuid(ALICE.toString());
        store.users.add(other);

        DashboardAccountResolver.Result result = resolver.resolve(BOB, "Bob", true, null);

        assertTrue(result.created());
        assertEquals("Bob_3", result.user().getUsername());
    }

    @Test
    void theFirstCollisionIsNumberedTwo() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);
        store.users.add(new User("admin", "salt:hash"));

        // A player literally named admin must not become the default admin.
        DashboardAccountResolver.Result result = resolver.resolve(ALICE, "Admin", true, null);

        assertEquals("Admin_2", result.user().getUsername());
        assertEquals(User.Role.VIEWER, result.user().getRole());
    }

    @Test
    void withoutAutoRegistrationNoNewAccountIsMadeButExistingOnesStillWork() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);
        grant(BOB, DashboardAccountResolver.NODE_ACCESS);
        resolver.resolve(ALICE, "Alice", true, null);

        assertTrue(resolver.resolve(ALICE, "Alice", false, null).ok());
        DashboardAccountResolver.Result refused = resolver.resolve(BOB, "Bob", false, null);
        assertEquals(DashboardAccountResolver.Refusal.NO_ACCOUNT, refused.refusal());
        assertEquals(1, store.users.size());
    }

    @Test
    void aDisabledAccountIsRefused() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);
        resolver.resolve(ALICE, "Alice", true, null).user().setEnabled(false);

        assertEquals(DashboardAccountResolver.Refusal.DISABLED, resolver.resolve(ALICE, "Alice", true, null).refusal());
    }

    @Test
    void theRoleSyncTaskKeepsRolesItGrantedItselfWhileItRuns() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);
        User user = resolver.resolve(ALICE, "Alice", true, null).user();
        user.setRole(User.Role.ADMIN);
        user.setRoleSyncManaged(true);

        roleSyncOn = true;
        assertEquals(User.Role.ADMIN, resolver.resolve(ALICE, "Alice", true, null).user().getRole());
    }

    @Test
    void withRoleSyncOffARoleItOnceGrantedIsRecomputed() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);
        User user = resolver.resolve(ALICE, "Alice", true, null).user();
        user.setRole(User.Role.ADMIN);
        user.setRoleSyncManaged(true);

        roleSyncOn = false;
        assertEquals(User.Role.VIEWER, resolver.resolve(ALICE, "Alice", true, null).user().getRole());
    }

    @Test
    void anOldDiscordAccountIsTakenOverOnlyByThePlayerLinkedToThatDiscordId() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);
        User old = new User("Alice", "");
        old.setEmail("123456789@discord.link");
        old.setHasPassword(false);
        store.users.add(old);
        discordIds.put(ALICE, "123456789");

        DashboardAccountResolver.Result result = resolver.resolve(ALICE, "Alice", true, null);

        assertSame(old, result.user());
        assertEquals(ALICE.toString(), old.getMcUuid());
        assertFalse(result.created());
    }

    @Test
    void anOldDiscordAccountIsNotTakenByNameAloneOrByAnotherDiscordId() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);
        User old = new User("Alice", "");
        old.setEmail("123456789@discord.link");
        store.users.add(old);

        // No Discord link known for this player: the name alone is not enough.
        User first = resolver.resolve(ALICE, "Alice", true, null).user();
        assertNotSame(old, first);
        assertEquals("Alice_2", first.getUsername());
        assertNull(old.getMcUuid());

        // Linked to a different Discord account: also refused.
        grant(BOB, DashboardAccountResolver.NODE_ACCESS);
        discordIds.put(BOB, "999");
        User other = new User("Bob", "");
        other.setEmail("123@discord.link");
        store.users.add(other);
        assertNotSame(other, resolver.resolve(BOB, "Bob", true, null).user());
        assertNull(other.getMcUuid());
    }

    @Test
    void badInputIsRefusedWithoutCreatingAnything() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);
        assertFalse(resolver.resolve(null, "Alice", true, null).ok());
        assertFalse(resolver.resolve(ALICE, "  ", true, null).ok());
        assertFalse(resolver.resolve(ALICE, null, true, null).ok());
        assertTrue(store.users.isEmpty());
    }

    // ── Password login and sessions ─────────────────────────────────────────────

    @Test
    void anAccountWithoutAPlayerAlwaysPassesTheRecheck() {
        User admin = new User("admin", "salt:hash");
        store.users.add(admin);

        assertTrue(resolver.recheck(admin).ok());
    }

    @Test
    void aLinkedAccountNeedsAccessAtPasswordLoginToo() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);
        User user = resolver.resolve(ALICE, "Alice", true, null).user();
        assertTrue(resolver.recheck(user).ok());

        granted.clear();
        assertEquals(DashboardAccountResolver.Refusal.NO_ACCESS, resolver.recheck(user).refusal());
    }

    @Test
    void thePasswordLoginRefreshesTheRoleFromPermissions() {
        grant(ALICE, DashboardAccountResolver.NODE_ACCESS);
        User user = resolver.resolve(ALICE, "Alice", true, null).user();
        grant(ALICE, DashboardAccountResolver.NODE_ADMIN);

        assertEquals(User.Role.ADMIN, resolver.recheck(user).user().getRole());
    }

    @Test
    void aDisabledAccountFailsTheRecheck() {
        User user = new User("admin", "salt:hash");
        user.setEnabled(false);
        assertEquals(DashboardAccountResolver.Refusal.DISABLED, resolver.recheck(user).refusal());
        assertEquals(DashboardAccountResolver.Refusal.NO_ACCOUNT, resolver.recheck(null).refusal());
    }

    @Test
    void aBrokenUuidOnAnAccountMeansNoAccess() {
        User user = new User("odd", "salt:hash");
        user.setMcUuid("not-a-uuid");
        assertEquals(DashboardAccountResolver.Refusal.NO_ACCESS, resolver.recheck(user).refusal());
    }

    // ── Roles ───────────────────────────────────────────────────────────────────

    @Test
    void theStrongestRoleWins() {
        assertEquals(User.Role.ADMIN, User.higher(User.Role.VIEWER, User.Role.ADMIN));
        assertEquals(User.Role.ADMIN, User.higher(User.Role.ADMIN, User.Role.MODERATOR));
        assertEquals(User.Role.OPERATOR, User.higher(User.Role.MODERATOR, User.Role.OPERATOR));
        assertEquals(User.Role.VIEWER, User.higher(User.Role.CUSTOM, User.Role.VIEWER));
        assertEquals(User.Role.VIEWER, User.higher(null, User.Role.VIEWER));
        assertEquals(User.Role.VIEWER, User.higher(User.Role.VIEWER, null));
    }

    @Test
    void anAccountWithAnEmptyHashHasNoPassword() {
        assertFalse(new User("a", "").hasPassword());
        assertFalse(new User("a", null).hasPassword());
        assertTrue(new User("a", "salt:hash").hasPassword());

        User user = new User("a", "salt:hash");
        user.setHasPassword(false);
        assertFalse(user.hasPassword());
        assertEquals("a", user.toIdentityJson().get("username").getAsString());
        assertFalse(user.toIdentityJson().get("hasPassword").getAsBoolean());
    }
}
