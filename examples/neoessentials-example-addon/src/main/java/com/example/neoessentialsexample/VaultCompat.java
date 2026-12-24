package com.example.neoessentialsexample;

import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Everything that touches the Vault bridge starts here. Only called once {@link ExampleAddon}
 * found the Vault API classes, so without them the JVM never loads this class or
 * {@link ExampleVaultCommand}.
 */
final class VaultCompat {
    private VaultCompat() {}

    static void register() {
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> ExampleVaultCommand.register(event.getDispatcher()));
    }
}
