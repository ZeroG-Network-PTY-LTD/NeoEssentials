package com.zerog.neoessentials.api.economy;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class ApiVersionTest {
    /** The jar's version (gradle.properties) and the constant mods compare against must agree. */
    @Test void theConstantMatchesTheJarVersion() throws IOException {
        Properties gradle = new Properties();
        try (Reader in = Files.newBufferedReader(Path.of("gradle.properties"))) {
            gradle.load(in);
        }
        assertEquals(gradle.getProperty("economy_api_version"), NeoEssentialsEconomy.API_VERSION);
    }

    @Test void isAtLeastComparesWithinOneMajorVersion() {
        assertEquals(NeoEssentialsEconomy.API_VERSION, NeoEssentialsEconomy.runtimeApiVersion());
        assertTrue(NeoEssentialsEconomy.isAtLeast(1, 0));
        assertFalse(NeoEssentialsEconomy.isAtLeast(1, 1));
        assertFalse(NeoEssentialsEconomy.isAtLeast(2, 0));
        assertFalse(NeoEssentialsEconomy.isAtLeast(0, 9), "another major version may have broken things");
    }
}
