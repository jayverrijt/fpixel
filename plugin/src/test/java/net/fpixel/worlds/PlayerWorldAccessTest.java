package net.fpixel.worlds;

import net.fpixel.FPixelPlugin;
import net.fpixel.test.BukkitTestHarness;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileWriter;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PlayerWorldAccessTest {

    @Test
    void unsharedPersonalWorldIsPrivateByDefault() {
        World world = BukkitTestHarness.createWorld("world");
        UUID ownerId = UUID.randomUUID();
        Player owner = BukkitTestHarness.createPlayer("Jay_V0", ownerId, world);
        Player stranger = BukkitTestHarness.createPlayer("SmileyGaming", UUID.randomUUID(), world);

        PlayerWorld creativeWorld = new PlayerWorld(
                "creative1", "Creative world", ownerId, "Jay_V0", 12345L, true, "CREATIVE", "NORMAL", false);

        assertFalse(creativeWorld.isPublicWorld(), "Personal worlds must default to private");
        assertTrue(creativeWorld.canAccess(owner), "Owner must have access");
        assertFalse(creativeWorld.canAccess(stranger), "Unshared player must NOT have access");

        creativeWorld.getSharedPlayers().put("smileygaming", false);
        assertTrue(creativeWorld.canAccess(stranger), "Shared player should have access");
    }

    @Test
    void defaultNoArgConstructorDefaultsToPrivate() {
        World world = BukkitTestHarness.createWorld("world");
        Player stranger = BukkitTestHarness.createPlayer("SmileyGaming", UUID.randomUUID(), world);

        // Simulates Gson deserializing a world JSON that omits publicWorld
        PlayerWorld deserialized = new PlayerWorld();
        deserialized.setUid("creative2");
        deserialized.setCreatorName("Jay_V0");
        deserialized.setPrimarySmp(false);

        assertFalse(deserialized.isPublicWorld(), "Deserialized world without publicWorld must default to private");
        assertFalse(deserialized.canAccess(stranger), "Unshared player must NOT see or join deserialized private world");
    }

    private static FPixelPlugin createIsolatedPlugin(File dataFolder, File serverDir) throws Exception {
        FPixelPlugin plugin = BukkitTestHarness.createStubPlugin();
        var dataFolderField = JavaPlugin.class.getDeclaredField("dataFolder");
        dataFolderField.setAccessible(true);
        dataFolderField.set(plugin, dataFolder);

        Server baseServer = org.bukkit.Bukkit.getServer();
        Server serverProxy = (Server) Proxy.newProxyInstance(
                Server.class.getClassLoader(),
                new Class<?>[]{Server.class},
                (proxy, method, args) -> "getWorldContainer".equals(method.getName()) ? serverDir : method.invoke(baseServer, args)
        );
        var serverField = JavaPlugin.class.getDeclaredField("server");
        serverField.setAccessible(true);
        serverField.set(plugin, serverProxy);
        return plugin;
    }

    @Test
    void origin1MigrationCreatesSmp01WithExpectedOwnerSharesAndCheats(@TempDir Path tempDir) throws Exception {
        File serverDir = tempDir.toFile();
        File dataFolder = new File(serverDir, "plugins/FPixelCore");
        dataFolder.mkdirs();

        // Simulate legacy ORIGIN1 in player_worlds.json and legacy survival folder on disk
        File legacySurvival = new File(serverDir, "survival");
        legacySurvival.mkdirs();
        new File(legacySurvival, "level.dat").createNewFile();

        File legacyData = new File(dataFolder, "survival_data");
        legacyData.mkdirs();
        UUID jayUuid = UUID.randomUUID();
        new File(legacyData, jayUuid + ".yml").createNewFile();

        File worldsJson = new File(dataFolder, "player_worlds.json");
        try (FileWriter w = new FileWriter(worldsJson)) {
            w.write("{\"ORIGIN1\":{\"uid\":\"ORIGIN1\",\"name\":\"Survival SMP (Origineel)\",\"creatorName\":\"Jay_V0\",\"cheatsEnabled\":false,\"isPrimarySmp\":true}}");
        }

        FPixelPlugin plugin = createIsolatedPlugin(dataFolder, serverDir);
        PlayerWorldManager pwm = new PlayerWorldManager(plugin);

        assertNull(pwm.getWorld("ORIGIN1"), "Legacy ORIGIN1 UID must be removed");
        PlayerWorld smp = pwm.getWorld(PlayerWorldManager.MIGRATED_SMP_UID);
        assertNotNull(smp, "Migrated world SMP01 must exist");
        assertFalse(smp.isPrimarySmp(), "Migrated world must be a standard PlayerWorld, not primarySmp");
        assertFalse(smp.isPublicWorld(), "Migrated world must not be public");
        assertTrue(smp.isCheatsEnabled(), "Migrated world must have cheats enabled");
        assertEquals("Jay_V0", smp.getCreatorName());

        World world = BukkitTestHarness.createWorld("world");
        Player jay = BukkitTestHarness.createPlayer("Jay_V0", jayUuid, world);
        Player smiley = BukkitTestHarness.createPlayer("SmileyGaming27", UUID.randomUUID(), world);
        Player minieheks = BukkitTestHarness.createPlayer(".minieheks", UUID.randomUUID(), world);
        Player amiga = BukkitTestHarness.createPlayer("Amigapower2018", UUID.randomUUID(), world);
        Player stranger = BukkitTestHarness.createPlayer("RandomPlayer", UUID.randomUUID(), world);

        assertTrue(smp.canAccess(jay) && smp.canCheat(jay), "Jay_V0 must have access and cheats");
        assertTrue(smp.canAccess(smiley) && smp.canCheat(smiley), "SmileyGaming27 must have access and cheats");
        assertTrue(smp.canAccess(minieheks) && smp.canCheat(minieheks), ".minieheks must have access and cheats");
        assertTrue(smp.canAccess(amiga) && smp.canCheat(amiga), "Amigapower2018 must have access and cheats");
        assertFalse(smp.canAccess(stranger), "Unauthorized player must NOT have access");
        assertFalse(smp.canCheat(stranger), "Unauthorized player must NOT have cheats");

        assertTrue(new File(serverDir, "player_worlds/" + PlayerWorldManager.MIGRATED_SMP_UID + "/level.dat").exists(),
                "Legacy survival world files must be migrated to player_worlds/SMP01");
        assertTrue(new File(dataFolder, "player_worlds_data/" + PlayerWorldManager.MIGRATED_SMP_UID + "/" + jayUuid + ".yml").exists(),
                "Legacy survival_data player profiles must be migrated");
    }

    @Test
    void hubIsMainWorldAndMinigameDeathDoesNotRespawnInPlayerWorld(@TempDir Path tempDir) throws Exception {
        File serverDir = tempDir.toFile();
        File dataFolder = new File(serverDir, "plugins/FPixelCore");
        dataFolder.mkdirs();

        FPixelPlugin plugin = createIsolatedPlugin(dataFolder, serverDir);
        PlayerWorldManager pwm = new PlayerWorldManager(plugin);

        assertNull(pwm.getWorldFromWorldName("world"), "Hub 'world' must be main world, not a PlayerWorld");
        assertNull(pwm.getWorldFromWorldName("survival"), "Legacy 'survival' must not map to a PlayerWorld");

        World arenaWorld = BukkitTestHarness.createWorld("fpixel_arenas");
        World hubWorld = BukkitTestHarness.createWorld("world");
        Player player = BukkitTestHarness.createPlayer("RandomPlayer", UUID.randomUUID(), arenaWorld);
        Location hubSpawn = new Location(hubWorld, 0, 100, 0);
        PlayerRespawnEvent respawnEvent = new PlayerRespawnEvent(player, hubSpawn, false);
        pwm.onRespawn(respawnEvent);

        assertEquals(hubWorld, respawnEvent.getRespawnLocation().getWorld(),
                "Dying outside a PlayerWorld must never redirect respawn into a PlayerWorld");
    }

    @Test
    void friendlyAnimalsCanSpawnInSurvivalPlayerWorlds(@TempDir Path tempDir) throws Exception {
        File serverDir = tempDir.toFile();
        File dataFolder = new File(serverDir, "plugins/FPixelCore");
        dataFolder.mkdirs();

        File worldsJson = new File(dataFolder, "player_worlds.json");
        try (FileWriter w = new FileWriter(worldsJson)) {
            w.write("{\"AMIGA1\":{\"uid\":\"AMIGA1\",\"name\":\"Amiga Survival\",\"creatorName\":\"Amigapower2018\",\"defaultGameMode\":\"SURVIVAL\",\"cheatsEnabled\":false}}");
        }

        FPixelPlugin plugin = createIsolatedPlugin(dataFolder, serverDir);
        PlayerWorldManager pwm = new PlayerWorldManager(plugin);
        java.lang.reflect.Field pwmField = FPixelPlugin.class.getDeclaredField("playerWorldManager");
        pwmField.setAccessible(true);
        pwmField.set(plugin, pwm);

        World survivalPlayerWorld = BukkitTestHarness.createWorld("player_worlds/AMIGA1");
        assertTrue(pwm.isSurvivalWorld(survivalPlayerWorld),
                "player_worlds/AMIGA1 must be recognized as a Survival world");

        net.fpixel.lobby.listeners.LobbyListener lobbyListener = new net.fpixel.lobby.listeners.LobbyListener(plugin);
        org.bukkit.entity.Cow cow = BukkitTestHarness.proxy(org.bukkit.entity.Cow.class, (m, args) -> switch (m.getName()) {
            case "getWorld" -> survivalPlayerWorld;
            case "getLocation" -> new Location(survivalPlayerWorld, 0, 64, 0);
            default -> null;
        });

        var creatureEvent = new org.bukkit.event.entity.CreatureSpawnEvent(
                cow, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.NATURAL);
        lobbyListener.onCreatureSpawn(creatureEvent);
        assertFalse(creatureEvent.isCancelled(),
                "Friendly animals (Cow) must NOT be cancelled in Amigapower2018's Survival PlayerWorld");

        var entityEvent = new org.bukkit.event.entity.EntitySpawnEvent(cow);
        lobbyListener.onEntitySpawn(entityEvent);
        assertFalse(entityEvent.isCancelled(),
                "EntitySpawnEvent for friendly animals must NOT be cancelled in Survival PlayerWorld");
    }
}
