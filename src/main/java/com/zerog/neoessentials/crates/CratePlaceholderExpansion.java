package com.zerog.neoessentials.crates;

import com.zerog.neoessentials.api.PlaceholderExpansion;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.Set;

/** {@code {crate_keys:<crate>}}: the viewing player's virtual keys for that crate. */
public class CratePlaceholderExpansion extends PlaceholderExpansion {
    @Override public String getIdentifier() { return "crate"; }
    @Override public String getVersion() { return "2.0.0"; }
    @Override public String getAuthor() { return "ZeroG Network"; }

    @Override public Set<String> getPlaceholders() {
        Crates crates = Crates.get();
        return crates == null ? Set.of() : Set.copyOf(crates.crates().keySet());
    }

    @Nullable
    @Override public String onPlaceholderRequest(@Nullable ServerPlayer player, String identifier, @Nullable String params) {
        Crates crates = Crates.get();
        if (crates == null || player == null || !"keys".equals(identifier) || params == null || crates.crate(params) == null) return null;
        return String.valueOf(crates.keys(player.getUUID(), params));
    }
}
