package net.fpixel.core.watchdog;

import net.fpixel.FPixelPlugin;
import net.fpixel.test.BukkitTestHarness;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class WatchdogListenerTest {

    private static class RecordingWatchdogManager extends WatchdogManager {
        final List<String> penalizedReasons = new ArrayList<>();

        RecordingWatchdogManager(FPixelPlugin plugin) {
            super(plugin);
        }

        @Override
        public void penalize(Player player, int penaltyPoints, String reason) {
            penalizedReasons.add(reason);
        }
    }

    private static Player withGameMode(Player base, GameMode mode) {
        return (Player) Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[]{Player.class},
                (proxy, method, args) -> {
                    if ("getGameMode".equals(method.getName())) {
                        return mode;
                    }
                    return method.invoke(base, args);
                }
        );
    }

    @Test
    void jeiCheatPermissionChannelIsNotFlagged() {
        FPixelPlugin plugin = BukkitTestHarness.createStubPlugin();
        RecordingWatchdogManager watchdog = new RecordingWatchdogManager(plugin);
        WatchdogListener listener = new WatchdogListener(plugin, watchdog);

        World world = BukkitTestHarness.createWorld("world");
        Player player = BukkitTestHarness.createPlayer("Amigapower2018", UUID.randomUUID(), world);

        listener.onChannelRegister(new PlayerRegisterChannelEvent(player, "jei:cheat_permission"));

        assertTrue(watchdog.penalizedReasons.isEmpty(),
                "Legitimate JEI channel must not trigger a Watchdog penalty");
    }

    @Test
    void hackClientChannelsAreStillFlagged() {
        FPixelPlugin plugin = BukkitTestHarness.createStubPlugin();
        RecordingWatchdogManager watchdog = new RecordingWatchdogManager(plugin);
        WatchdogListener listener = new WatchdogListener(plugin, watchdog);

        World world = BukkitTestHarness.createWorld("world");
        Player player = BukkitTestHarness.createPlayer("Cheater", UUID.randomUUID(), world);

        listener.onChannelRegister(new PlayerRegisterChannelEvent(player, "wurst:hack"));
        listener.onChannelRegister(new PlayerRegisterChannelEvent(player, "meteor:client"));

        assertEquals(2, watchdog.penalizedReasons.size(),
                "Known hack client channels should still be penalized");
    }

    @Test
    void teleportScaleDesyncDoesNotFlagSpeedHack() {
        FPixelPlugin plugin = BukkitTestHarness.createStubPlugin();
        RecordingWatchdogManager watchdog = new RecordingWatchdogManager(plugin);
        WatchdogListener listener = new WatchdogListener(plugin, watchdog);

        World world = BukkitTestHarness.createWorld("world");
        Player player = withGameMode(BukkitTestHarness.createPlayer("Anipower2010", UUID.randomUUID(), world), GameMode.ADVENTURE);

        Location from = new Location(world, 0, 100, 0);
        Location to = new Location(world, 45.95, 101, 0);
        listener.onMove(new PlayerMoveEvent(player, from, to));

        assertTrue(watchdog.penalizedReasons.isEmpty(),
                "Teleport-scale movement desync (45.95 b/t) must not trigger Speed Hack");
    }

    @Test
    void recentTeleportGrantsMovementGracePeriod() {
        FPixelPlugin plugin = BukkitTestHarness.createStubPlugin();
        RecordingWatchdogManager watchdog = new RecordingWatchdogManager(plugin);
        WatchdogListener listener = new WatchdogListener(plugin, watchdog);

        World world = BukkitTestHarness.createWorld("world");
        Player player = withGameMode(BukkitTestHarness.createPlayer("Anipower2010", UUID.randomUUID(), world), GameMode.ADVENTURE);

        Location spawn = new Location(world, 0, 100, 0);
        listener.onTeleport(new PlayerTeleportEvent(player, spawn, spawn));
        listener.onMove(new PlayerMoveEvent(player, spawn, new Location(world, 2.5, 101, 0)));

        assertTrue(watchdog.penalizedReasons.isEmpty(),
                "Movement immediately after teleport must be within grace period");
    }

    @Test
    void doubleJumpAndVelocityGrantSpeedGracePeriod() {
        FPixelPlugin plugin = BukkitTestHarness.createStubPlugin();
        RecordingWatchdogManager watchdog = new RecordingWatchdogManager(plugin);
        WatchdogListener listener = new WatchdogListener(plugin, watchdog);

        World world = BukkitTestHarness.createWorld("world");
        Player player = withGameMode(BukkitTestHarness.createPlayer("Anipower2010", UUID.randomUUID(), world), GameMode.ADVENTURE);

        listener.onToggleFlight(new PlayerToggleFlightEvent(player, true));
        listener.onVelocity(new PlayerVelocityEvent(player, new Vector(2.0, 1.0, 0)));
        listener.onMove(new PlayerMoveEvent(player, new Location(world, 0, 100, 0), new Location(world, 2.5, 101, 0)));

        assertTrue(watchdog.penalizedReasons.isEmpty(),
                "Double-jump and launchpad velocity must not trigger Speed Hack");
    }

    @Test
    void sustainedSpeedHackWarnsBeforeKicking() {
        FPixelPlugin plugin = BukkitTestHarness.createStubPlugin();
        WatchdogManager watchdog = new WatchdogManager(plugin);
        WatchdogListener listener = new WatchdogListener(plugin, watchdog);

        World world = BukkitTestHarness.createWorld("world");
        Player player = withGameMode(BukkitTestHarness.createPlayer("Speeder", UUID.randomUUID(), world), GameMode.SURVIVAL);

        listener.onMove(new PlayerMoveEvent(player, new Location(world, 0, 100, 0), new Location(world, 2.5, 100, 0)));

        assertEquals(95, watchdog.getTrustScore(player),
                "First speed flag should warn (-5 pts) rather than instant-kicking below 90");
    }
}
