package com.zerog.neoessentials.api.economy;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The API jar holds only com.zerog.neoessentials.api.economy, so its classes may not use the
 * mod's other classes: a mod compiling against the jar would miss them. Only the entry point
 * reaches the implementation, which the mod jar has at run time. Gson ships with Minecraft.
 */
class ApiSurfaceTest {
    static final Path ROOT = Path.of("src/main/java/com/zerog/neoessentials/api/economy");
    static final Pattern IMPORT = Pattern.compile("^import (?:static )?([\\w.]+)", Pattern.MULTILINE);
    static final Pattern QUALIFIED = Pattern.compile("com\\.zerog\\.neoessentials\\.(?!api\\.economy\\b)[\\w.]+");
    static final List<String> ALLOWED = List.of("java.", "net.minecraft.", "net.neoforged.bus.api.", "net.neoforged.neoforge.common.", "com.google.gson.", "com.zerog.neoessentials.api.economy.");

    @Test void apiClassesOnlyUseTheApiTheJdkMinecraftAndNeoForge() throws IOException {
        List<String> problems = new ArrayList<>();
        try (Stream<Path> files = Files.walk(ROOT)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String text = Files.readString(f);
                boolean entryPoint = f.getFileName().toString().equals("NeoEssentialsEconomy.java");
                Matcher imports = IMPORT.matcher(text);
                while (imports.find()) {
                    String name = imports.group(1);
                    boolean ok = ALLOWED.stream().anyMatch(name::startsWith)
                        || entryPoint && name.equals("com.zerog.neoessentials.money.api.ApiEconomy");
                    if (!ok) problems.add(f.getFileName() + ": import " + name);
                }
                if (!entryPoint) {
                    Matcher qualified = QUALIFIED.matcher(text);
                    while (qualified.find()) problems.add(f.getFileName() + ": uses " + qualified.group());
                }
            }
        }
        assertEquals(List.of(), problems);
    }
}
