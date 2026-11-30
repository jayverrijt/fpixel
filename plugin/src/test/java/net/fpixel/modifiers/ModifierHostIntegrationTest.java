package net.fpixel.modifiers;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class ModifierHostIntegrationTest {

    private static File resolveHostDll() {
        File dev = new File("../modifiers-host/FPixel.Modifiers.Host/bin/Release/net10.0/FPixel.Modifiers.Host.dll");
        if (dev.exists()) return dev;
        return new File("../server/plugins/FPixelCore/modifiers/host/FPixel.Modifiers.Host.dll");
    }

    private static boolean hasDotnet() {
        for (String bin : new String[]{"/opt/homebrew/bin/dotnet", "/usr/local/bin/dotnet", "/usr/bin/dotnet", "dotnet"}) {
            try {
                Process p = new ProcessBuilder(bin, "--version").start();
                if (p.waitFor() == 0) return true;
            } catch (Exception ignored) {}
        }
        return false;
    }

    @Test
    void hostLoadsCSharpModifierAndExecutesCrossPlatformCommand() throws Exception {
        Assumptions.assumeTrue(hasDotnet(), "dotnet runtime not installed in CI");
        File hostDll = resolveHostDll();
        File pkg = new File("../server/plugins/FPixelCore/modifiers/packages/double-jump.fpmod");
        assertTrue(hostDll.exists(), "Host DLL must exist at " + hostDll.getAbsolutePath());
        assertTrue(pkg.exists(), "Package must exist at " + pkg.getAbsolutePath());

        File storageDir = Files.createTempDirectory("fpixel-mod-test").toFile();
        List<String> logs = new ArrayList<>();
        ModifierHostClient client = new ModifierHostClient(
                Logger.getLogger("ModifierTest"),
                hostDll,
                (worldId, x, y, z) -> "minecraft:diamond_ore",
                logs::add
        );

        assertTrue(client.start(), "C# Modifier Host should start");
        try {
            JsonObject loadResp = client.loadModifier("W_TEST", "double-jump", pkg.getAbsolutePath(), storageDir.getAbsolutePath())
                    .get(5, TimeUnit.SECONDS);
            assertTrue(loadResp.get("ok").getAsBoolean(), "Modifier load must succeed");

            JsonObject payload = new JsonObject();
            payload.addProperty("Command", "jump");
            payload.add("Args", new com.google.gson.JsonArray());

            JsonObject player = new JsonObject();
            player.addProperty("Uuid", "00000000-0000-0000-0000-000000000002");
            player.addProperty("Name", ".BedrockTester");
            player.addProperty("IsBedrock", true);
            JsonObject loc = new JsonObject();
            loc.addProperty("World", "W_TEST");
            loc.addProperty("X", 10);
            loc.addProperty("Y", 64);
            loc.addProperty("Z", 10);
            loc.addProperty("Yaw", 0);
            loc.addProperty("Pitch", 0);
            player.add("Location", loc);
            payload.add("Player", player);

            JsonObject evResp = client.dispatchEvent("W_TEST", "Command", payload).get(5, TimeUnit.SECONDS);
            assertTrue(evResp.get("ok").getAsBoolean());
            assertTrue(evResp.getAsJsonArray("actions").size() >= 3, "DoubleJump should emit velocity, sound, particle, actionbar");

            JsonObject unloadResp = client.unloadModifier("W_TEST", "double-jump").get(5, TimeUnit.SECONDS);
            assertTrue(unloadResp.get("ok").getAsBoolean());
        } finally {
            client.stop();
        }
    }

    @Test
    void fpixelFillCommandLoadsAndFillsChunk() throws Exception {
        Assumptions.assumeTrue(hasDotnet(), "dotnet runtime not installed in CI");
        File hostDll = resolveHostDll();
        File pkg = new File("../server/plugins/FPixelCore/modifiers/packages/fpixel-fill.fpmod");
        assertTrue(pkg.exists(), "FPixel Fill package must exist");

        File storageDir = Files.createTempDirectory("fpixel-fill-test").toFile();
        ModifierHostClient client = new ModifierHostClient(
                Logger.getLogger("FillTest"),
                hostDll,
                (worldId, x, y, z) -> "minecraft:air",
                (worldId, cx, cz, minY, maxY) -> "",
                msg -> {}
        );

        assertTrue(client.start());
        try {
            JsonObject loadResp = client.loadModifier("W_FILL", "fpixel-fill", pkg.getAbsolutePath(), storageDir.getAbsolutePath())
                    .get(5, TimeUnit.SECONDS);
            assertTrue(loadResp.get("ok").getAsBoolean());

            JsonObject payload = new JsonObject();
            payload.addProperty("Command", "fill");
            com.google.gson.JsonArray args = new com.google.gson.JsonArray();
            args.add("64");
            args.add("64");
            args.add("stone");
            args.add("all");
            payload.add("Args", args);

            JsonObject player = new JsonObject();
            player.addProperty("Uuid", "00000000-0000-0000-0000-000000000003");
            player.addProperty("Name", "Jay_V0");
            player.addProperty("IsBedrock", false);
            JsonObject loc = new JsonObject();
            loc.addProperty("World", "W_FILL");
            loc.addProperty("X", 0);
            loc.addProperty("Y", 64);
            loc.addProperty("Z", 0);
            player.add("Location", loc);
            payload.add("Player", player);

            JsonObject evResp = client.dispatchEvent("W_FILL", "Command", payload).get(10, TimeUnit.SECONDS);
            assertTrue(evResp.get("ok").getAsBoolean());
            // 16x16 = 256 setBlock actions + 3 messages + 1 sound = 260 actions
            assertTrue(evResp.getAsJsonArray("actions").size() >= 256);
        } finally {
            client.stop();
        }
    }

    @Test
    void fpixelEmptyCommandRemovesAllNonAirBlocks() throws Exception {
        Assumptions.assumeTrue(hasDotnet(), "dotnet runtime not installed in CI");
        File hostDll = resolveHostDll();
        File pkg = new File("../server/plugins/FPixelCore/modifiers/packages/fpixel-empty.fpmod");
        assertTrue(pkg.exists(), "FPixel Empty package must exist");

        // Simulate 2560 non-air blocks (10 layers * 16 * 16)
        StringBuilder mockChunk = new StringBuilder();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 60; y < 70; y++) {
                    mockChunk.append(x).append(',').append(y).append(',').append(z).append("=minecraft:stone;");
                }
            }
        }

        File storageDir = Files.createTempDirectory("fpixel-empty-test").toFile();
        ModifierHostClient client = new ModifierHostClient(
                Logger.getLogger("EmptyTest"),
                hostDll,
                (worldId, x, y, z) -> "minecraft:air",
                (worldId, cx, cz, minY, maxY) -> mockChunk.toString(),
                msg -> {}
        );

        assertTrue(client.start());
        try {
            JsonObject loadResp = client.loadModifier("W_EMPTY", "fpixel-empty", pkg.getAbsolutePath(), storageDir.getAbsolutePath())
                    .get(5, TimeUnit.SECONDS);
            assertTrue(loadResp.get("ok").getAsBoolean());

            JsonObject payload = new JsonObject();
            payload.addProperty("Command", "empty");
            com.google.gson.JsonArray args = new com.google.gson.JsonArray();
            args.add("all");
            payload.add("Args", args);

            JsonObject player = new JsonObject();
            player.addProperty("Uuid", "00000000-0000-0000-0000-000000000003");
            player.addProperty("Name", "Jay_V0");
            player.addProperty("IsBedrock", false);
            JsonObject loc = new JsonObject();
            loc.addProperty("World", "W_EMPTY");
            loc.addProperty("X", 5);
            loc.addProperty("Y", 70);
            loc.addProperty("Z", 5);
            player.add("Location", loc);
            payload.add("Player", player);

            JsonObject evResp = client.dispatchEvent("W_EMPTY", "Command", payload).get(10, TimeUnit.SECONDS);
            assertTrue(evResp.get("ok").getAsBoolean());
            assertTrue(evResp.getAsJsonArray("actions").size() >= 2560, "Expected >=2560 setBlock air actions, got " + evResp.getAsJsonArray("actions").size());
        } finally {
            client.stop();
        }
    }
}
