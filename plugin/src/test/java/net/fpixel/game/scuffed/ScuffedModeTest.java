package net.fpixel.game.scuffed;

import net.fpixel.FPixelPlugin;
import net.fpixel.game.Arena;
import net.fpixel.game.GameState;
import net.fpixel.test.BukkitTestHarness;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScuffedModeTest {

    private static class DummyArena extends Arena {
        DummyArena(FPixelPlugin plugin, World world) {
            super(plugin, "scuffed-test", "Scuffed Test", "SKYWARS", 2, 8);
            this.lobbySpawn = new Location(world, 0, 64, 0);
            this.state = GameState.IN_GAME;
        }

        @Override public void onGameStart() {}
        @Override public void handleGameTick() {}
        @Override public void onGameEnd(Player winner) {}
        @Override public void onArenaReset() {}
        @Override public void checkWinCondition() {}
        @Override public List<String> getScoreboardLines(Player player) { return Collections.emptyList(); }
    }

    @Test
    void scuffedModeAssignsModifiersOnStartAndClearsOnDisableOrReset() {
        FPixelPlugin plugin = BukkitTestHarness.createStubPlugin();
        ScuffedModeManager manager = new ScuffedModeManager(plugin);
        World world = BukkitTestHarness.createWorld("scuffed_world");
        DummyArena arena = new DummyArena(plugin, world);

        assertFalse(manager.isEnabled());
        manager.onArenaStart(arena);
        assertTrue(manager.getActiveModifiers(arena).isEmpty(), "No modifiers when scuffed mode is off");

        manager.setEnabled(true);
        assertTrue(manager.isEnabled());

        manager.onArenaStart(arena);
        assertFalse(manager.getActiveModifiers(arena).isEmpty(), "Modifiers should be assigned when scuffed mode is on");

        manager.onArenaReset(arena);
        assertTrue(manager.getActiveModifiers(arena).isEmpty(), "Modifiers should clear on arena reset");

        manager.setEnabled(false);
        assertFalse(manager.isEnabled());
    }

    @Test
    void forceModifierAndCritLightningCapWorkCorrectly() {
        FPixelPlugin plugin = BukkitTestHarness.createStubPlugin();
        ScuffedModeManager manager = new ScuffedModeManager(plugin);
        World world = BukkitTestHarness.createWorld("scuffed_force_world");
        DummyArena arena = new DummyArena(plugin, world);

        manager.setEnabled(true);
        manager.forceModifier(ScuffedModeManager.Modifier.GLASS_CANNON, true);
        manager.forceModifier(ScuffedModeManager.Modifier.ANTI_GRAVITY, true);
        manager.forceModifier(ScuffedModeManager.Modifier.HOT_POTATO, false);

        manager.onArenaStart(arena);
        assertTrue(manager.hasModifier(arena, ScuffedModeManager.Modifier.GLASS_CANNON));
        assertTrue(manager.hasModifier(arena, ScuffedModeManager.Modifier.ANTI_GRAVITY));
        assertFalse(manager.hasModifier(arena, ScuffedModeManager.Modifier.HOT_POTATO));

        // Verify Crit Lightning never exceeds 7.0 hit points even with high base damage
        Player attacker = BukkitTestHarness.createPlayer("Attacker", java.util.UUID.randomUUID(), world);
        Player victim = BukkitTestHarness.createPlayer("Victim", java.util.UUID.randomUUID(), world);
        var ds = BukkitTestHarness.proxy(org.bukkit.damage.DamageSource.class, (m, args) -> null);
        for (int i = 0; i < 30; i++) {
            @SuppressWarnings("deprecation")
            var dmg = new org.bukkit.event.entity.EntityDamageByEntityEvent(
                    attacker, victim, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, ds, 10.0);
            manager.onPlayerDamage(arena, dmg);
            if (dmg.getDamage() != 10.0) {
                assertTrue(dmg.getFinalDamage() <= 7.0, "Crit lightning finalDamage must be <= 7.0, got " + dmg.getFinalDamage());
            }
        }
    }
}
