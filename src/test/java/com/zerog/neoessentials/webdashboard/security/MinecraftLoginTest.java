package com.zerog.neoessentials.webdashboard.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.security.SecureRandom;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/** Link tokens, confirm requests and their rate limits, with a clock the test moves by hand. */
class MinecraftLoginTest {
    static final UUID ALICE = UUID.fromString("165050d9-86e2-3846-9415-a9ba682ff149");
    static final UUID BOB = UUID.fromString("ec9241e2-5d64-3e78-a7a8-7cf43ac66ce9");

    AtomicLong now;
    MinecraftLogin login;

    @BeforeEach
    void setUp() {
        now = new AtomicLong(1_000_000L);
        login = new MinecraftLogin(now::get, new SecureRandom());
    }

    // ── Link tokens ─────────────────────────────────────────────────────────────

    @Test
    void aLinkTokenWorksOnceAndIsBoundToThePlayerWhoAskedForIt() {
        String token = login.issueLinkToken(ALICE, "Alice");

        MinecraftLogin.LinkGrant grant = login.redeemLinkToken(token);
        assertNotNull(grant);
        assertEquals(ALICE, grant.uuid());
        assertEquals("Alice", grant.mcName());

        assertNull(login.redeemLinkToken(token), "a second use must fail");
    }

    @Test
    void aLinkTokenExpiresAfterFiveMinutes() {
        String token = login.issueLinkToken(ALICE, "Alice");
        now.addAndGet(MinecraftLogin.LINK_TTL_MS + 1);
        assertNull(login.redeemLinkToken(token));
    }

    @Test
    void aLinkTokenStillWorksJustBeforeItExpires() {
        String token = login.issueLinkToken(ALICE, "Alice");
        now.addAndGet(MinecraftLogin.LINK_TTL_MS - 1);
        assertNotNull(login.redeemLinkToken(token));
    }

    @Test
    void aNewLinkReplacesThePlayersOldOne() {
        String first = login.issueLinkToken(ALICE, "Alice");
        String second = login.issueLinkToken(ALICE, "Alice");
        assertNull(login.redeemLinkToken(first));
        assertNotNull(login.redeemLinkToken(second));
    }

    @Test
    void twoPlayersKeepTheirOwnLinks() {
        String alice = login.issueLinkToken(ALICE, "Alice");
        String bob = login.issueLinkToken(BOB, "Bob");
        assertEquals(BOB, login.redeemLinkToken(bob).uuid());
        assertEquals(ALICE, login.redeemLinkToken(alice).uuid());
    }

    @Test
    void junkTokensAreRefused() {
        assertNull(login.redeemLinkToken(null));
        assertNull(login.redeemLinkToken(""));
        assertNull(login.redeemLinkToken("not-a-real-token"));
        assertNull(login.redeemLinkToken("x".repeat(500)));
    }

    @Test
    void tokensAreLongRandomUrlSafeAndOnlyHashedInMemory() throws Exception {
        String token = login.issueLinkToken(ALICE, "Alice");
        assertEquals(43, token.length(), "32 bytes as unpadded base64url");
        assertTrue(token.matches("[A-Za-z0-9_-]+"));
        assertNotEquals(token, login.issueLinkToken(BOB, "Bob"));

        Field field = MinecraftLogin.class.getDeclaredField("links");
        field.setAccessible(true);
        Map<?, ?> stored = (Map<?, ?>) field.get(login);
        assertFalse(stored.containsKey(token), "the plain token must not be a key");
        for (Object key : stored.keySet()) {
            assertEquals(64, key.toString().length(), "a SHA-256 hex digest");
        }
    }

    // ── Confirm requests ────────────────────────────────────────────────────────

    @Test
    void theMatchCodeHasFourCharactersFromTheAgreedAlphabet() {
        for (int i = 0; i < 200; i++) {
            MinecraftLogin.Started started = login.startConfirm(ALICE, "Alice", "203.0.113.5", false, "minecraft");
            assertEquals(4, started.matchCode().length());
            for (char c : started.matchCode().toCharArray()) {
                assertTrue("ABCDEFGHJKLMNPQRSTUVWXYZ23456789".indexOf(c) >= 0, "unexpected character " + c);
            }
        }
        assertEquals(120, login.startConfirm(ALICE, "Alice", "203.0.113.5", false, "minecraft").expiresInSeconds());
    }

    @Test
    void thePromptShowsOnlyTheFirstTwoPartsOfTheIp() {
        MinecraftLogin.Started started = login.startConfirm(ALICE, "Alice", "203.0.113.5", false, "minecraft");
        assertEquals("203.0.x.x", started.maskedIp());
        assertEquals("203.0.x.x", MinecraftLogin.maskIp("203.0.113.5"));
        assertEquals("2001:db8:x:x", MinecraftLogin.maskIp("2001:db8:85a3::8a2e:370:7334"));
        assertEquals("unknown", MinecraftLogin.maskIp("evil\u00a7cname"));
        assertEquals("unknown", MinecraftLogin.maskIp(null));
        assertEquals("unknown", MinecraftLogin.maskIp("1.2.3"));
    }

    @Test
    void confirmingGivesTheBrowserTheLoginExactlyOnce() {
        MinecraftLogin.Started started = login.startConfirm(ALICE, "Alice", "203.0.113.5", false, "minecraft");
        assertEquals(MinecraftLogin.Status.PENDING, login.poll(started.requestId(), false).status());

        assertEquals(MinecraftLogin.Answer.CONFIRMED, login.answer(ALICE, started.chatId(), true));

        MinecraftLogin.Poll confirmed = login.poll(started.requestId(), false);
        assertEquals(MinecraftLogin.Status.CONFIRMED, confirmed.status());
        assertEquals(ALICE, confirmed.uuid());
        assertEquals("Alice", confirmed.mcName());
        assertEquals("minecraft", confirmed.method());

        assertEquals(MinecraftLogin.Status.EXPIRED, login.poll(started.requestId(), false).status(),
            "the confirmed answer is given once");
    }

    @Test
    void denyingEndsTheRequest() {
        MinecraftLogin.Started started = login.startConfirm(ALICE, "Alice", "203.0.113.5", false, "minecraft");
        assertEquals(MinecraftLogin.Answer.DENIED, login.answer(ALICE, started.chatId(), false));
        assertEquals(MinecraftLogin.Status.DENIED, login.poll(started.requestId(), false).status());
        assertEquals(MinecraftLogin.Answer.UNKNOWN, login.answer(ALICE, started.chatId(), true),
            "a denied request cannot be confirmed afterwards");
    }

    @Test
    void aRequestTimesOutAfter120Seconds() {
        MinecraftLogin.Started started = login.startConfirm(ALICE, "Alice", "203.0.113.5", false, "minecraft");
        now.addAndGet(MinecraftLogin.CONFIRM_TTL_MS + 1);
        assertEquals(MinecraftLogin.Status.EXPIRED, login.poll(started.requestId(), false).status());
    }

    @Test
    void clickingConfirmAfterTheTimeoutDoesNothing() {
        MinecraftLogin.Started started = login.startConfirm(ALICE, "Alice", "203.0.113.5", false, "minecraft");
        now.addAndGet(MinecraftLogin.CONFIRM_TTL_MS + 1);
        assertEquals(MinecraftLogin.Answer.UNKNOWN, login.answer(ALICE, started.chatId(), true));
        assertEquals(MinecraftLogin.Status.EXPIRED, login.poll(started.requestId(), false).status());
    }

    @Test
    void aNewRequestForTheSamePlayerReplacesThePendingOne() {
        MinecraftLogin.Started first = login.startConfirm(ALICE, "Alice", "203.0.113.5", false, "minecraft");
        MinecraftLogin.Started second = login.startConfirm(ALICE, "Alice", "198.51.100.7", false, "minecraft");

        assertEquals(MinecraftLogin.Status.EXPIRED, login.poll(first.requestId(), false).status());
        assertEquals(MinecraftLogin.Answer.UNKNOWN, login.answer(ALICE, first.chatId(), true),
            "the old buttons no longer work");
        assertEquals(MinecraftLogin.Status.PENDING, login.poll(second.requestId(), false).status());
        assertEquals(MinecraftLogin.Answer.CONFIRMED, login.answer(ALICE, second.chatId(), true));
    }

    @Test
    void onlyThePlayerTheRequestIsForCanAnswerIt() {
        MinecraftLogin.Started started = login.startConfirm(ALICE, "Alice", "203.0.113.5", false, "minecraft");
        assertEquals(MinecraftLogin.Answer.UNKNOWN, login.answer(BOB, started.chatId(), true));
        assertEquals(MinecraftLogin.Status.PENDING, login.poll(started.requestId(), false).status());
    }

    @Test
    void aRequestStartedByTheServerCannotBePolledByABrowserAndBackwards() {
        MinecraftLogin.Started byServer = login.startConfirm(ALICE, "Alice", "203.0.113.5", true, "minecraft");
        assertEquals(MinecraftLogin.Status.EXPIRED, login.poll(byServer.requestId(), false).status());
        assertEquals(MinecraftLogin.Status.PENDING, login.poll(byServer.requestId(), true).status());

        MinecraftLogin.Started byBrowser = login.startConfirm(BOB, "Bob", "203.0.113.5", false, "minecraft");
        assertEquals(MinecraftLogin.Status.EXPIRED, login.poll(byBrowser.requestId(), true).status());
    }

    @Test
    void unknownRequestIdsReadAsExpired() {
        assertEquals(MinecraftLogin.Status.EXPIRED, login.poll("nope", false).status());
        assertEquals(MinecraftLogin.Status.EXPIRED, login.poll(null, false).status());
    }

    @Test
    void theRequestIdIsASecretOnlyTheCallerKnows() {
        MinecraftLogin.Started started = login.startConfirm(ALICE, "Alice", "203.0.113.5", false, "minecraft");
        assertEquals(43, started.requestId().length());
        assertNotEquals(started.requestId(), started.chatId(), "the chat id in the command is not the poll secret");
        assertEquals(MinecraftLogin.Status.EXPIRED, login.poll(started.chatId(), false).status());
    }

    @Test
    void theMethodIsRemembered() {
        MinecraftLogin.Started started = login.startConfirm(ALICE, "Alice", "203.0.113.5", false, "discord");
        login.answer(ALICE, started.chatId(), true);
        assertEquals("discord", login.poll(started.requestId(), false).method());
    }

    // ── Rate limits ─────────────────────────────────────────────────────────────

    @Test
    void aNameAllowsTenAttemptsAMinuteFromAllAddressesTogether() {
        for (int i = 0; i < 10; i++) {
            assertTrue(login.tryAcquireRate("10.0.0." + i, i % 2 == 0 ? "Alice" : "alice"), "attempt " + i);
        }
        assertFalse(login.tryAcquireRate("10.0.1.1", "ALICE"), "the name limit is global and not case sensitive");
        assertTrue(login.tryAcquireRate("10.0.1.1", "Bob"), "other names are not affected");
    }

    @Test
    void aNameFromOneAddressAllowsFiveAttemptsAMinute() {
        for (int i = 0; i < 5; i++) assertTrue(login.tryAcquireRate("1.1.1.1", "Alice"));
        assertFalse(login.tryAcquireRate("1.1.1.1", "Alice"));
        assertTrue(login.tryAcquireRate("2.2.2.2", "Alice"), "another address may still try that name");
    }

    @Test
    void anIpAllowsFiveAttemptsAMinute() {
        for (int i = 0; i < 5; i++) {
            assertTrue(login.tryAcquireRate("9.9.9.9", "Player" + i));
        }
        assertFalse(login.tryAcquireRate("9.9.9.9", "Another"));
        assertTrue(login.tryAcquireRate("8.8.8.8", "Another"), "other addresses are not affected");
    }

    @Test
    void theLimitsOpenUpAgainAfterAMinute() {
        for (int i = 0; i < 5; i++) assertTrue(login.tryAcquireRate("1.1.1.1", "Alice"));
        assertFalse(login.tryAcquireRate("1.1.1.1", "Alice"));
        now.addAndGet(60_000L);
        assertTrue(login.tryAcquireRate("1.1.1.1", "Alice"));
    }

    @Test
    void aRefusedAttemptDoesNotUseUpTheOtherLimits() {
        for (int i = 0; i < 10; i++) assertTrue(login.tryAcquireRate("10.0.0." + i, "Alice"));
        assertFalse(login.tryAcquireRate("7.7.7.7", "Alice"));
        // 7.7.7.7 was refused, so it still has its whole budget for other names.
        for (int i = 0; i < 5; i++) assertTrue(login.tryAcquireRate("7.7.7.7", "Name" + i));
        assertFalse(login.tryAcquireRate("7.7.7.7", "Name9"));
    }

    @Test
    void passwordLoginsAreLimitedToTenAMinutePerAddress() {
        for (int i = 0; i < 10; i++) assertTrue(login.tryAcquireLogin("5.5.5.5"));
        assertFalse(login.tryAcquireLogin("5.5.5.5"));
        assertTrue(login.tryAcquireLogin("6.6.6.6"));
        now.addAndGet(60_000L);
        assertTrue(login.tryAcquireLogin("5.5.5.5"));
    }

    // ── Link address ────────────────────────────────────────────────────────────

    @Test
    void thePairedExternalDashboardGetsItsOwnLoginPage() {
        assertEquals("https://dash.example.com/login/minecraft?token=T",
            MinecraftLogin.buildLoginLink("https://dash.example.com/", "keyid", true, "http://srv:8080", "0.0.0.0", 8080, "T"));
        assertEquals("https://dash.example.com/login/minecraft?token=T",
            MinecraftLogin.buildLoginLink("https://dash.example.com", "keyid", false, "", "0.0.0.0", 8080, "T"));
    }

    @Test
    void withoutAPairingTheBuiltInDashboardIsUsed() {
        assertEquals("http://play.example.com:8080/login/link?token=T",
            MinecraftLogin.buildLoginLink("", "", true, "http://play.example.com:8080/", "0.0.0.0", 8080, "T"));
        assertEquals("http://10.0.0.5:9000/login/link?token=T",
            MinecraftLogin.buildLoginLink(null, null, true, "", "10.0.0.5", 9000, "T"));
        assertEquals("http://localhost:8080/login/link?token=T",
            MinecraftLogin.buildLoginLink("", "", true, "", "0.0.0.0", 8080, "T"));
    }

    @Test
    void anUrlWithoutAKeyIsNotAPairing() {
        assertEquals("http://localhost:8080/login/link?token=T",
            MinecraftLogin.buildLoginLink("https://dash.example.com", "", true, "", "0.0.0.0", 8080, "T"));
    }

    @Test
    void externalModeWithoutAPairingHasNoLink() {
        assertNull(MinecraftLogin.buildLoginLink("", "", false, "http://x", "0.0.0.0", 8080, "T"));
        assertNull(MinecraftLogin.buildLoginLink(null, null, false, "", "0.0.0.0", 8080, "T"));
    }
}
