package net.fpixel.lobby.listeners;

import net.fpixel.FPixelPlugin;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.util.Vector;

public class LaunchpadListener implements Listener {
    private final FPixelPlugin plugin;

    public LaunchpadListener(FPixelPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onLaunchpad(PlayerInteractEvent event) {
        if (event.getAction() != Action.PHYSICAL) return;

        Block plate = event.getClickedBlock();
        if (plate == null) return;

        String matName = plate.getType().name();
        if (!matName.contains("PRESSURE_PLATE")) return;

        Block below = plate.getRelative(0, -1, 0);
        Material belowType = below.getType();
        if (belowType == Material.REDSTONE_BLOCK || belowType == Material.EMERALD_BLOCK ||
            belowType == Material.SLIME_BLOCK || belowType == Material.GOLD_BLOCK) {
            Player player = event.getPlayer();
            event.setCancelled(true);

            Location loc = player.getLocation();
            Vector dir = loc.getDirection();

            // Hub intelligent vector targeting: smooth, unobstructed flight arcs
            boolean inHub = (plugin.getLobbyManager() != null && plugin.getLobbyManager().isLobbyWorld(player.getWorld()))
                    || (!plugin.getServer().getWorlds().isEmpty() && player.getWorld().equals(plugin.getServer().getWorlds().get(0)));
            if (inHub) {
                Location spawn = plugin.getLobbyManager() != null ? plugin.getLobbyManager().getSpawnLocation() : null;
                double cx = (spawn != null && spawn.getWorld() != null && spawn.getWorld().equals(player.getWorld())) ? spawn.getX() : 0.0;
                double cz = (spawn != null && spawn.getWorld() != null && spawn.getWorld().equals(player.getWorld())) ? spawn.getZ() : 0.0;
                double dx = plate.getX() - cx;
                double dz = plate.getZ() - cz;
                double distFromCenter = Math.hypot(dx, dz);

                if (distFromCenter <= 25) {
                    // Outward launchpad from Central Plaza: point outward along radial vector to target island!
                    double angle = Math.atan2(dz, dx);
                    dir = new Vector(Math.cos(angle), 0, Math.sin(angle)).normalize();
                    player.setVelocity(dir.multiply(3.2).setY(1.35));
                } else {
                    // Return launchpad on outer island: point back inward towards Central Plaza!
                    double angle = Math.atan2(-dz, -dx);
                    dir = new Vector(Math.cos(angle), 0, Math.sin(angle)).normalize();
                    player.setVelocity(dir.multiply(3.2).setY(1.35));
                }
            } else {
                player.setVelocity(dir.multiply(2.4).setY(1.15));
            }

            player.getWorld().spawnParticle(Particle.EXPLOSION, loc, 1);
            player.getWorld().spawnParticle(Particle.FIREWORK, loc, 35, 0.4, 0.4, 0.4, 0.1);
            player.playSound(loc, Sound.ENTITY_BAT_TAKEOFF, 1.0f, 1.4f);
            player.playSound(loc, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1.0f, 1.0f);
            player.playSound(loc, Sound.ENTITY_ENDER_DRAGON_FLAP, 1.0f, 1.2f);

            if (inHub && "Amigapower2018".equalsIgnoreCase(player.getName())) {
                player.kick(Component.text(
                        "§c§lHUB FLIGHT PAD EASTER EGG\n" +
                        "§8━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n\n" +
                        "§eAmigapower2018 §7is betrapt op een Hub Flight Pad!\n" +
                        "§7Mensen zonder rank worden niet meer gekickt...\n" +
                        "§cBehalve jij, Amigapower2018!\n\n" +
                        "§8━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
                ));
                return;
            }

            if (plugin.getWatchdogManager() != null) {
                plugin.getWatchdogManager().grantLaunchpadGrace(player, 6000L);
            }
        }
    }
}
