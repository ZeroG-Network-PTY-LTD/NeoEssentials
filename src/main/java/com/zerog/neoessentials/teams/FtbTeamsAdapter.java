package com.zerog.neoessentials.teams;

import com.zerog.neoessentials.logging.LogCategory;
import com.zerog.neoessentials.logging.NeoLog;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Adapter for FTB Teams, resolved entirely via reflection (same approach as
 * {@link com.zerog.neoessentials.permissions.FtbRanksAdapter}) so this class has zero
 * compile-time or classloading dependency on FTB Teams' types — safe to construct
 * unconditionally even on packs that don't have FTB Teams installed at all.
 *
 * <p>Known API strategies probed in order (FTB Teams' public API has shifted the exact
 * accessor path across versions):
 * <ol>
 *   <li>{@code FTBTeamsAPI.api().getManager().getTeamForPlayerID(UUID)} — current NeoForge API</li>
 *   <li>{@code FTBTeamsAPI.api().getTeamForPlayerID(UUID)} — older versions without a
 *       separate manager indirection</li>
 * </ol>
 * Both return an {@code Optional<Team>} (or a bare, possibly-null {@code Team}) — handled
 * either way in {@link #extractTeamId(Object)}.
 */
public class FtbTeamsAdapter implements TeamProviderAdapter {
    private static final Logger LOGGER = LoggerFactory.getLogger(FtbTeamsAdapter.class);
    private static final int MAX_FAILURES = 5;

    private final boolean ftbTeamsLoaded;
    private final String detectedVersion;

    private Method resolvedMethod = null;
    private Object resolvedInstance = null;
    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);

    public FtbTeamsAdapter() {
        this.ftbTeamsLoaded = ModList.get().isLoaded("ftbteams");
        this.detectedVersion = ModList.get().getModContainerById("ftbteams")
                .map(c -> c.getModInfo().getVersion().toString())
                .orElse("unknown");

        if (ftbTeamsLoaded) {
            NeoLog.info(LOGGER, LogCategory.GENERAL, "{} detected — version: {}", getName(), detectedVersion);
            probeApi();
        }
    }

    private void probeApi() {
        try {
            Class<?> apiClass = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI");
            Object apiInstance = apiClass.getMethod("api").invoke(null);
            if (apiInstance == null) {
                LOGGER.warn("{} adapter: FTBTeamsAPI.api() returned null, cannot resolve team lookups", getName());
                return;
            }

            // IMPORTANT: use the CONCRETE runtime class (apiInstance.getClass()), not the
            // FTBTeamsAPI interface Class object. Diagnostics on 2101.1.10 showed
            // FTBTeamsAPIImpl (the enum singleton behind FTBTeamsAPI.api()) declares getManager()
            // itself, but that method is NOT part of the public FTBTeamsAPI interface contract —
            // apiClass.getMethods() (the interface) doesn't see it at all, which is why every
            // earlier strategy keyed off apiClass silently found nothing.
            Class<?> implClass = apiInstance.getClass();

            // Strategy 1/2 (fast path): exact signatures seen on past FTB Teams versions.
            try {
                Object manager = implClass.getMethod("getManager").invoke(apiInstance);
                if (manager != null) {
                    Method m = manager.getClass().getMethod("getTeamForPlayerID", UUID.class);
                    m.setAccessible(true);
                    resolvedMethod = m;
                    resolvedInstance = manager;
                    NeoLog.info(LOGGER, LogCategory.GENERAL, "{} adapter: strategy 1 — manager.getTeamForPlayerID(UUID)", getName());
                    return;
                }
            } catch (Exception e) {
                NeoLog.debug(LOGGER, LogCategory.GENERAL, "{} adapter: strategy 1 failed: {}", getName(), e.getMessage());
            }

            try {
                Method m = implClass.getMethod("getTeamForPlayerID", UUID.class);
                m.setAccessible(true);
                resolvedMethod = m;
                resolvedInstance = apiInstance;
                NeoLog.info(LOGGER, LogCategory.GENERAL, "{} adapter: strategy 2 — api().getTeamForPlayerID(UUID)", getName());
                return;
            } catch (NoSuchMethodException e) {
                NeoLog.debug(LOGGER, LogCategory.GENERAL, "{} adapter: strategy 2 not applicable: {}", getName(), e.getMessage());
            }

            // Strategy 3 (auto-discovery): scan every object reachable from the API instance
            // (via implClass, not apiClass — see note above) for a single-UUID-arg method whose
            // name reads like a player-to-team lookup. setAccessible(true) also sidesteps a real
            // reflection trap: getManager() commonly returns an instance of a package-private
            // impl class, and a Method resolved from that concrete class can throw
            // IllegalAccessException on invoke() even though the method itself is public.
            java.util.List<Object> targets = new java.util.ArrayList<>();
            targets.add(apiInstance);
            for (Method m : implClass.getMethods()) {
                if (m.getDeclaringClass() == Object.class) continue;
                if (m.getParameterCount() == 0 && (m.getName().toLowerCase().contains("manager")
                        || m.getReturnType().getSimpleName().toLowerCase().contains("manager"))) {
                    try {
                        Object val = m.invoke(apiInstance);
                        if (val != null) targets.add(val);
                    } catch (Exception e) {
                        NeoLog.debug(LOGGER, LogCategory.GENERAL, "{} adapter: candidate accessor {} failed: {}", getName(), m.getName(), e.getMessage());
                    }
                }
            }

            for (Object target : targets) {
                Method found = findTeamLookupMethod(target.getClass());
                if (found != null) {
                    found.setAccessible(true);
                    resolvedMethod = found;
                    resolvedInstance = target;
                    NeoLog.info(LOGGER, LogCategory.GENERAL, "{} adapter: strategy 3 (auto-discovered) — {}.{}(UUID)",
                            getName(), target.getClass().getSimpleName(), found.getName());
                    return;
                }
            }

            LOGGER.warn("╔══════════════════════════════════════════════════════════════╗");
            LOGGER.warn("║  FTB TEAMS API NOT RESOLVED                                   ║");
            LOGGER.warn("║  Version {} did not match any known API signature.   ║",
                    padRight(detectedVersion, 24));
            LOGGER.warn("║  The team chat channel will not work until this is resolved.  ║");
            LOGGER.warn("║  Please report this at the NeoEssentials issue tracker, along ║");
            LOGGER.warn("║  with the method list logged just below.                      ║");
            LOGGER.warn("╚══════════════════════════════════════════════════════════════╝");

            // Deep dump: every public method on the API instance itself, PLUS one level deep
            // into whatever every zero-arg accessor on it (via implClass) returns — including
            // any "manager" object already collected into targets above, so its real method
            // names (e.g. TeamManagerImpl's actual player-lookup method) are visible even if
            // strategy 3's name-pattern match missed it.
            for (Object target : targets) {
                dumpAllMethods(target == apiInstance
                        ? "api instance (" + target.getClass().getName() + ")"
                        : "resolved sub-object (" + target.getClass().getName() + ")", target);
            }
            for (Method m : implClass.getMethods()) {
                if (m.getDeclaringClass() == Object.class) continue;
                if (m.getParameterCount() != 0 || m.getReturnType() == void.class || m.getReturnType().isPrimitive()) continue;
                try {
                    Object val = m.invoke(apiInstance);
                    if (val != null && val != apiInstance && !targets.contains(val)) {
                        dumpAllMethods("api." + m.getName() + "() -> " + val.getClass().getName(), val);
                    }
                } catch (Exception e) {
                    NeoLog.debug(LOGGER, LogCategory.GENERAL, "{} adapter diagnostic: accessor {} failed: {}", getName(), m.getName(), e.getMessage());
                }
            }

        } catch (ClassNotFoundException e) {
            NeoLog.debug(LOGGER, LogCategory.GENERAL, "{} API class not found — mod may not be installed", getName());
        } catch (Exception e) {
            LOGGER.warn("{} adapter init failed: {}", getName(), e.getMessage());
        }
    }

    /**
     * Names that disqualify a strategy-3 candidate even if it otherwise matches the
     * "team" + "player"/"id" pattern — this auto-discovery path must only ever bind to a
     * safe, non-mutating read, never something that could change team state.
     */
    private static final String[] MUTATING_NAME_FRAGMENTS = {
            "remove", "delete", "set", "add", "create", "update", "clear", "join", "leave", "invite", "kick"
    };

    /** Finds a public, single-{@link UUID}-arg method whose name reads like a player→team lookup. */
    private Method findTeamLookupMethod(Class<?> clazz) {
        Method best = null;
        for (Method m : clazz.getMethods()) {
            if (m.getParameterCount() != 1 || m.getParameterTypes()[0] != UUID.class) continue;
            String name = m.getName().toLowerCase();
            if (isLikelyMutating(name)) continue;
            if (name.contains("team") && (name.contains("player") || name.contains("id"))) {
                if (best == null || name.contains("player")) best = m;
            }
        }
        return best;
    }

    /** True if a lowercased method name looks like it mutates state rather than just reading it. */
    private static boolean isLikelyMutating(String lowerCaseName) {
        for (String fragment : MUTATING_NAME_FRAGMENTS) {
            if (lowerCaseName.contains(fragment)) return true;
        }
        return false;
    }

    /** Logs every public, non-Object method declared on a candidate target's class, for diagnosing an unresolved API. */
    private void dumpAllMethods(String label, Object target) {
        StringBuilder sb = new StringBuilder(getName()).append(" adapter diagnostic — ").append(label).append(": ");
        boolean any = false;
        for (Method m : target.getClass().getMethods()) {
            if (m.getDeclaringClass() == Object.class) continue;
            sb.append(m.getName()).append("(");
            Class<?>[] params = m.getParameterTypes();
            for (int i = 0; i < params.length; i++) {
                if (i > 0) sb.append(",");
                sb.append(params[i].getSimpleName());
            }
            sb.append(")->").append(m.getReturnType().getSimpleName()).append("  ");
            any = true;
        }
        LOGGER.warn(any ? sb.toString() : sb.append("(no non-Object public methods)").toString());
    }

    @Override
    public boolean isAvailable() {
        return ftbTeamsLoaded && resolvedMethod != null;
    }

    @Override
    public String getName() {
        return "FTB Teams";
    }

    @Override
    public String getTeamId(UUID playerUUID) {
        if (!isAvailable()) return null;
        try {
            Object result = resolvedMethod.invoke(resolvedInstance, playerUUID);
            String teamId = extractTeamId(result);
            consecutiveFailures.set(0);
            return teamId;
        } catch (Exception e) {
            int failures = consecutiveFailures.incrementAndGet();
            if (failures == 1) {
                LOGGER.error("{} lookup failed for player {}: {}", getName(), playerUUID, e.getMessage());
            } else if (failures == MAX_FAILURES) {
                LOGGER.warn("{} adapter unhealthy — {} consecutive failures, last error: {}",
                        getName(), MAX_FAILURES, e.getMessage());
            }
            return null;
        }
    }

    /** Unwraps an {@code Optional<Team>} (or a bare, nullable {@code Team}) into a stable id string. */
    private String extractTeamId(Object result) {
        if (result == null) return null;
        Object team = result;
        if (result instanceof Optional<?> opt) {
            team = opt.orElse(null);
            if (team == null) return null;
        }
        try {
            Object id = team.getClass().getMethod("getId").invoke(team);
            if (id != null) return id.toString();
        } catch (Exception e) {
            NeoLog.debug(LOGGER, LogCategory.GENERAL, "{} adapter: team.getId() unavailable: {}", getName(), e.getMessage());
        }
        try {
            Object shortName = team.getClass().getMethod("getShortName").invoke(team);
            if (shortName != null) return shortName.toString();
        } catch (Exception e) {
            NeoLog.debug(LOGGER, LogCategory.GENERAL, "{} adapter: team.getShortName() unavailable: {}", getName(), e.getMessage());
        }
        return team.toString();
    }

    private static String padRight(String s, int width) {
        if (s == null) s = "";
        if (s.length() >= width) return s.substring(0, width);
        return s + " ".repeat(width - s.length());
    }
}
