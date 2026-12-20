package com.zerog.neoessentials.webdashboard.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * The two ways the game proves who a player is to the dashboard:
 * <ul>
 *   <li><b>Link tokens</b>: the player runs {@code /dashboard} and gets a link. The token is 32
 *       random bytes, kept only as a SHA-256 hash in memory, valid 5 minutes, usable once, and
 *       bound to the UUID that ran the command.</li>
 *   <li><b>Confirm requests</b>: someone types a Minecraft name on the website, the player gets
 *       Confirm/Deny buttons in chat plus a match code that the browser shows too. Valid 120
 *       seconds; a new request for the same player replaces the pending one.</li>
 * </ul>
 * Everything is in memory (a restart cancels pending logins, which is the point). This class
 * knows nothing about Minecraft or HTTP, so it is unit tested directly. Commands run on the
 * server thread and HTTP handlers on other threads, so every method is synchronized.
 */
public final class MinecraftLogin {

    public static final long LINK_TTL_MS = 5 * 60 * 1000L;
    public static final long CONFIRM_TTL_MS = 120 * 1000L;
    /** Characters without look-alikes (no 0/O, 1/I). */
    public static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    public static final int CODE_LENGTH = 4;
    /** confirm/start: per address, per (name, address) pair, and per name over all addresses. */
    public static final int MAX_PER_IP_PER_MINUTE = 5;
    public static final int MAX_PER_NAME_AND_IP_PER_MINUTE = 5;
    public static final int MAX_PER_NAME_PER_MINUTE = 10;
    /** Password logins per address (on top of the per-account lockout). */
    public static final int MAX_LOGINS_PER_IP_PER_MINUTE = 10;
    private static final long RATE_WINDOW_MS = 60_000L;
    private static final int CHAT_ID_LENGTH = 10;

    private static MinecraftLogin INSTANCE;

    public static synchronized MinecraftLogin getInstance() {
        if (INSTANCE == null) INSTANCE = new MinecraftLogin(System::currentTimeMillis, new SecureRandom());
        return INSTANCE;
    }

    private final LongSupplier clock;
    private final SecureRandom random;

    /** SHA-256 hex of the token -> grant. */
    private final Map<String, LinkGrant> links = new HashMap<>();
    /** Player UUID -> hash of that player's current link token (a new /dashboard replaces it). */
    private final Map<UUID, String> linkByPlayer = new HashMap<>();

    private final Map<String, ConfirmRequest> requests = new HashMap<>();
    private final Map<String, String> requestIdByChatId = new HashMap<>();
    private final Map<UUID, String> requestIdByPlayer = new HashMap<>();

    private final Map<String, ArrayDeque<Long>> ipHits = new HashMap<>();
    private final Map<String, ArrayDeque<Long>> nameHits = new HashMap<>();
    private final Map<String, ArrayDeque<Long>> pairHits = new HashMap<>();
    private final Map<String, ArrayDeque<Long>> loginHits = new HashMap<>();

    public MinecraftLogin(LongSupplier clock, SecureRandom random) {
        this.clock = clock;
        this.random = random;
    }

    // ── Link tokens ─────────────────────────────────────────────────────────────

    /** Who a redeemed link token belongs to. */
    public record LinkGrant(UUID uuid, String mcName, long expiresAt) {}

    /** Makes a new link token for this player. Their previous unused token stops working. */
    public synchronized String issueLinkToken(UUID uuid, String mcName) {
        purge();
        String previous = linkByPlayer.remove(uuid);
        if (previous != null) links.remove(previous);

        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        String hash = sha256(token);
        links.put(hash, new LinkGrant(uuid, mcName, clock.getAsLong() + LINK_TTL_MS));
        linkByPlayer.put(uuid, hash);
        return token;
    }

    /** Uses a link token up. Returns null for an unknown, used or expired token. */
    public synchronized LinkGrant redeemLinkToken(String token) {
        if (token == null || token.isEmpty() || token.length() > 200) return null;
        purge();
        String hash = sha256(token);
        LinkGrant grant = links.remove(hash);
        if (grant == null) return null;
        linkByPlayer.remove(grant.uuid(), hash);
        if (clock.getAsLong() > grant.expiresAt()) return null;
        return grant;
    }

    // ── Rate limits ─────────────────────────────────────────────────────────────

    /**
     * Counts one confirm attempt against the limits: per address 5/min, per (name, address) pair
     * 5/min, and per name over all addresses 10/min. Returns false, and counts nothing, when any
     * limit is already used up.
     */
    public synchronized boolean tryAcquireRate(String ip, String minecraftName) {
        long now = clock.getAsLong();
        String ipKey = ip == null ? "unknown" : ip;
        String nameKey = minecraftName == null ? "" : minecraftName.toLowerCase(Locale.ROOT);
        ArrayDeque<Long> ipQueue = window(ipHits, ipKey, now);
        ArrayDeque<Long> nameQueue = window(nameHits, nameKey, now);
        ArrayDeque<Long> pairQueue = window(pairHits, nameKey + "|" + ipKey, now);
        if (ipQueue.size() >= MAX_PER_IP_PER_MINUTE
            || pairQueue.size() >= MAX_PER_NAME_AND_IP_PER_MINUTE
            || nameQueue.size() >= MAX_PER_NAME_PER_MINUTE) {
            return false;
        }
        ipQueue.addLast(now);
        nameQueue.addLast(now);
        pairQueue.addLast(now);
        return true;
    }

    /** Counts one password login attempt for this address (10 per minute). False when used up. */
    public synchronized boolean tryAcquireLogin(String ip) {
        long now = clock.getAsLong();
        ArrayDeque<Long> queue = window(loginHits, ip == null ? "unknown" : ip, now);
        if (queue.size() >= MAX_LOGINS_PER_IP_PER_MINUTE) return false;
        queue.addLast(now);
        return true;
    }

    private ArrayDeque<Long> window(Map<String, ArrayDeque<Long>> map, String key, long now) {
        ArrayDeque<Long> queue = map.computeIfAbsent(key, k -> new ArrayDeque<>());
        while (!queue.isEmpty() && now - queue.peekFirst() >= RATE_WINDOW_MS) queue.pollFirst();
        return queue;
    }

    // ── Confirm requests ────────────────────────────────────────────────────────

    /** What the caller needs after a request was created. */
    public record Started(String requestId, String chatId, String matchCode, String maskedIp, long expiresInSeconds) {}

    /**
     * Opens a confirm request for an online player. Replaces any pending request for the same
     * player (the old one then reads as expired).
     *
     * @param requestIp  address of the person at the browser (for a server caller: its clientIp)
     * @param viaServer  true when the paired external dashboard made the request
     * @param method     "minecraft" (normal) or "discord"
     */
    public synchronized Started startConfirm(UUID uuid, String mcName, String requestIp, boolean viaServer, String method) {
        purge();
        dropPlayerRequest(uuid);

        ConfirmRequest request = new ConfirmRequest();
        request.requestId = randomUrlToken(32);
        request.chatId = randomChatId();
        request.uuid = uuid;
        request.mcName = mcName;
        request.matchCode = randomMatchCode();
        request.maskedIp = maskIp(requestIp);
        request.viaServer = viaServer;
        request.method = method == null ? "minecraft" : method;
        request.expiresAt = clock.getAsLong() + CONFIRM_TTL_MS;
        request.state = State.PENDING;

        requests.put(request.requestId, request);
        requestIdByChatId.put(request.chatId, request.requestId);
        requestIdByPlayer.put(uuid, request.requestId);
        return new Started(request.requestId, request.chatId, request.matchCode, request.maskedIp, CONFIRM_TTL_MS / 1000);
    }

    public enum Answer { CONFIRMED, DENIED, EXPIRED, UNKNOWN }

    /**
     * The player clicked Confirm or Deny. Only the player the request is for can answer; anyone
     * else (or a stale id) gets UNKNOWN.
     */
    public synchronized Answer answer(UUID player, String chatId, boolean approve) {
        purge();
        String requestId = chatId == null ? null : requestIdByChatId.get(chatId);
        ConfirmRequest request = requestId == null ? null : requests.get(requestId);
        if (request == null || !request.uuid.equals(player)) return Answer.UNKNOWN;
        if (clock.getAsLong() > request.expiresAt) {
            remove(request);
            return Answer.EXPIRED;
        }
        if (request.state != State.PENDING) return Answer.UNKNOWN;
        request.state = approve ? State.CONFIRMED : State.DENIED;
        return approve ? Answer.CONFIRMED : Answer.DENIED;
    }

    public enum Status { PENDING, DENIED, EXPIRED, CONFIRMED }

    /** Result of a status poll. uuid, mcName and method are only set when CONFIRMED. */
    public record Poll(Status status, UUID uuid, String mcName, String method) {
        static Poll of(Status status) { return new Poll(status, null, null, null); }
    }

    /**
     * Status of a request, as seen by the browser or server that made it. The confirmed answer is
     * given once; after that (and for unknown ids, other callers, replaced or timed out requests)
     * the answer is EXPIRED.
     */
    public synchronized Poll poll(String requestId, boolean viaServer) {
        purge();
        ConfirmRequest request = requestId == null ? null : requests.get(requestId);
        if (request == null || request.viaServer != viaServer) return Poll.of(Status.EXPIRED);
        if (clock.getAsLong() > request.expiresAt) {
            remove(request);
            return Poll.of(Status.EXPIRED);
        }
        switch (request.state) {
            case PENDING:
                return Poll.of(Status.PENDING);
            case DENIED:
                return Poll.of(Status.DENIED);
            default:
                remove(request);
                return new Poll(Status.CONFIRMED, request.uuid, request.mcName, request.method);
        }
    }

    // ── Helpers ─────────────────────────────────────────────────────────────────

    /**
     * The address the in-game link points at, or null when there is nowhere to send the player.
     * Paired external dashboard first ({@code <url>/login/minecraft?token=}); else the built-in UI
     * ({@code <publicUrl or http://bindAddress:port>/login/link?token=}); in external mode without
     * a pairing there is no link.
     */
    public static String buildLoginLink(String externalUrl, String externalKeyId, boolean internalUiEnabled,
                                        String publicUrl, String bindAddress, int port, String token) {
        boolean paired = externalUrl != null && !externalUrl.isBlank()
            && externalKeyId != null && !externalKeyId.isBlank();
        if (paired) {
            return trimSlash(externalUrl.trim()) + "/login/minecraft?token=" + token;
        }
        if (!internalUiEnabled) return null;
        String base;
        if (publicUrl != null && !publicUrl.isBlank()) {
            base = trimSlash(publicUrl.trim());
        } else {
            // 0.0.0.0 means "all interfaces" for the server; it is not an address a browser can open.
            String host = bindAddress == null || bindAddress.isBlank() || "0.0.0.0".equals(bindAddress.trim())
                ? "localhost" : bindAddress.trim();
            base = "http://" + host + ":" + port;
        }
        return base + "/login/link?token=" + token;
    }

    private static String trimSlash(String url) {
        String result = url;
        while (result.endsWith("/")) result = result.substring(0, result.length() - 1);
        return result;
    }

    /** "203.0.113.5" becomes "203.0.x.x". Anything that does not look like an address becomes "unknown". */
    public static String maskIp(String ip) {
        if (ip == null) return "unknown";
        String clean = ip.trim();
        if (clean.isEmpty() || clean.length() > 45 || !clean.matches("[0-9a-fA-F.:]+")) return "unknown";
        if (clean.indexOf('.') >= 0 && clean.indexOf(':') < 0) {
            String[] parts = clean.split("\\.");
            if (parts.length != 4) return "unknown";
            return parts[0] + "." + parts[1] + ".x.x";
        }
        String[] groups = clean.split(":");
        if (groups.length < 2 || groups[0].isEmpty()) return "unknown";
        return groups[0] + ":" + groups[1] + ":x:x";
    }

    private void dropPlayerRequest(UUID uuid) {
        String old = requestIdByPlayer.remove(uuid);
        if (old != null) {
            ConfirmRequest previous = requests.get(old);
            if (previous != null) remove(previous);
        }
    }

    private void remove(ConfirmRequest request) {
        requests.remove(request.requestId);
        requestIdByChatId.remove(request.chatId, request.requestId);
        requestIdByPlayer.remove(request.uuid, request.requestId);
    }

    /** Drops expired links, requests and old rate-limit entries. Called on every operation. */
    private void purge() {
        long now = clock.getAsLong();

        Iterator<Map.Entry<String, LinkGrant>> linkIt = links.entrySet().iterator();
        while (linkIt.hasNext()) {
            Map.Entry<String, LinkGrant> entry = linkIt.next();
            if (now > entry.getValue().expiresAt()) {
                linkByPlayer.remove(entry.getValue().uuid(), entry.getKey());
                linkIt.remove();
            }
        }

        for (ConfirmRequest request : new java.util.ArrayList<>(requests.values())) {
            if (now > request.expiresAt) remove(request);
        }

        pruneRates(ipHits, now);
        pruneRates(nameHits, now);
        pruneRates(pairHits, now);
        pruneRates(loginHits, now);
    }

    private void pruneRates(Map<String, ArrayDeque<Long>> map, long now) {
        map.values().removeIf(queue -> {
            while (!queue.isEmpty() && now - queue.peekFirst() >= RATE_WINDOW_MS) queue.pollFirst();
            return queue.isEmpty();
        });
    }

    private String randomMatchCode() {
        StringBuilder code = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) code.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
        return code.toString();
    }

    private String randomChatId() {
        StringBuilder id = new StringBuilder(CHAT_ID_LENGTH);
        for (int i = 0; i < CHAT_ID_LENGTH; i++) id.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
        return id.toString();
    }

    private String randomUrlToken(int bytes) {
        byte[] raw = new byte[bytes];
        random.nextBytes(raw);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    }

    private static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // SHA-256 exists on every JVM
        }
    }

    private enum State { PENDING, CONFIRMED, DENIED }

    private static final class ConfirmRequest {
        String requestId;
        String chatId;
        UUID uuid;
        String mcName;
        String matchCode;
        String maskedIp;
        boolean viaServer;
        String method;
        long expiresAt;
        State state;
    }
}
