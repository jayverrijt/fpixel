package net.fpixel.survival;

import net.fpixel.FPixelPlugin;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;

public class SurvivalListener implements Listener {
    private final FPixelPlugin plugin;

    public SurvivalListener(FPixelPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        World fromWorld = event.getFrom().getWorld();
        World toWorld = event.getTo() != null ? event.getTo().getWorld() : null;

        if (fromWorld == null || toWorld == null) return;

        boolean fromSurvival = plugin.getSurvivalManager().isSurvivalWorld(fromWorld);
        boolean toSurvival = plugin.getSurvivalManager().isSurvivalWorld(toWorld);

        // Leaving Survival dimensions completely (e.g. going to Hub or Arenas)
        if (fromSurvival && !toSurvival) {
            if (plugin.getSurvivalManager().isPlayerInSurvival(player)) {
                plugin.getSurvivalManager().getProfileManager().saveProfile(player);
                plugin.getSurvivalManager().removeSurvivalPlayer(player);
                player.getInventory().clear();
                player.getInventory().setArmorContents(null);
                player.getInventory().setItemInOffHand(null);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerPortal(org.bukkit.event.player.PlayerPortalEvent event) {
        Player player = event.getPlayer();
        World fromWorld = event.getFrom().getWorld();
        if (fromWorld == null) return;

        if (plugin.getSurvivalManager().isSurvivalWorld(fromWorld)) {
            // Keep player marked in survival mode across all portals
            plugin.getSurvivalManager().addSurvivalPlayer(player);

            if (event.getCause() == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL) {
                if (fromWorld.getEnvironment() == World.Environment.NORMAL) {
                    // Survival Overworld -> Survival Nether
                    World nether = plugin.getSurvivalManager().getNetherWorld();
                    if (nether != null) {
                        org.bukkit.Location from = event.getFrom();
                        org.bukkit.Location dest = new org.bukkit.Location(nether, from.getX() / 8.0, from.getY(), from.getZ() / 8.0, from.getYaw(), from.getPitch());
                        event.setTo(dest);
                        // In the Nether, search radius must be 16 blocks (128 blocks Overworld equivalent)!
                        // Using 128 here causes portals up to 1024 Overworld blocks away to cross-link into other players' bases.
                        event.setSearchRadius(16);
                        event.setCreationRadius(16);
                        event.setCanCreatePortal(true);
                    }
                } else if (fromWorld.getEnvironment() == World.Environment.NETHER) {
                    // Survival Nether -> Survival Overworld (MUST RETURN TO SURVIVAL WORLD, NOT HUB!)
                    World survivalWorld = plugin.getSurvivalManager().getSurvivalWorld();
                    if (survivalWorld != null) {
                        org.bukkit.Location from = event.getFrom();
                        org.bukkit.Location dest = new org.bukkit.Location(survivalWorld, from.getX() * 8.0, from.getY(), from.getZ() * 8.0, from.getYaw(), from.getPitch());
                        event.setTo(dest);
                        event.setSearchRadius(128);
                        event.setCreationRadius(16);
                        event.setCanCreatePortal(true);
                    }
                }
            } else if (event.getCause() == PlayerTeleportEvent.TeleportCause.END_PORTAL) {
                if (fromWorld.getEnvironment() == World.Environment.NORMAL) {
                    World end = plugin.getSurvivalManager().getEndWorld();
                    if (end != null) {
                        event.setTo(end.getSpawnLocation());
                    }
                } else if (fromWorld.getEnvironment() == World.Environment.THE_END) {
                    World survivalWorld = plugin.getSurvivalManager().getSurvivalWorld();
                    if (survivalWorld != null) {
                        org.bukkit.Location bedSpawn = player.getRespawnLocation();
                        event.setTo(bedSpawn != null ? bedSpawn : survivalWorld.getSpawnLocation());
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onEntityPortal(org.bukkit.event.entity.EntityPortalEvent event) {
        World fromWorld = event.getFrom().getWorld();
        if (fromWorld == null) return;

        if (plugin.getSurvivalManager().isSurvivalWorld(fromWorld)) {
            if (fromWorld.getEnvironment() == World.Environment.NORMAL) {
                // Overworld -> Nether for entities (guardians, mobs, items, minecarts)
                World nether = plugin.getSurvivalManager().getNetherWorld();
                if (nether != null) {
                    org.bukkit.Location from = event.getFrom();
                    org.bukkit.Location dest = new org.bukkit.Location(nether, from.getX() / 8.0, from.getY(), from.getZ() / 8.0);
                    event.setTo(dest);
                    event.setSearchRadius(16);
                    event.setCreationRadius(16);
                    event.setCanCreatePortal(true);
                }
            } else if (fromWorld.getEnvironment() == World.Environment.NETHER) {
                // Nether -> Overworld for entities (guardians, mobs, items)
                World survivalWorld = plugin.getSurvivalManager().getSurvivalWorld();
                if (survivalWorld != null) {
                    org.bukkit.Location from = event.getFrom();
                    org.bukkit.Location dest = new org.bukkit.Location(survivalWorld, from.getX() * 8.0, from.getY(), from.getZ() * 8.0);
                    event.setTo(dest);
                    event.setSearchRadius(128);
                    event.setCreationRadius(16);
                    event.setCanCreatePortal(true);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        boolean fromSurvival = plugin.getSurvivalManager().isSurvivalWorld(event.getFrom());
        boolean currentSurvival = plugin.getSurvivalManager().isSurvivalWorld(player.getWorld());

        // Returning to Lobby from Survival
        if (fromSurvival && !currentSurvival) {
            if (plugin.getGameManager().getPlayerArena(player) == null) {
                plugin.getLobbyManager().giveLobbyItems(player);
                player.setGameMode(GameMode.ADVENTURE);
            }
        } else if (!fromSurvival && currentSurvival) {
            // Entering survival: remove lobby scoreboard, load survival profile
            plugin.getScoreboardManager().remove(player);
            if (!plugin.getSurvivalManager().isPlayerInSurvival(player)) {
                plugin.getSurvivalManager().addSurvivalPlayer(player);
                plugin.getSurvivalManager().getProfileManager().loadProfile(player, player.getWorld());
            }
            org.bukkit.Bukkit.broadcast(net.fpixel.core.util.ChatUtil.component("§e" + player.getName() + " joined the Survival realm."));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (plugin.getSurvivalManager().isSurvivalWorld(player.getWorld())) {
            plugin.getSurvivalManager().getProfileManager().saveProfile(player);
        }
        plugin.getSurvivalManager().removeSurvivalPlayer(player);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        if (plugin.getSurvivalManager().isSurvivalWorld(player.getLocation().getWorld())
                && plugin.getSurvivalManager().isPlayerInSurvival(player)) {
            World respawnWorld = event.getRespawnLocation().getWorld();
            if (respawnWorld == null || !plugin.getSurvivalManager().isSurvivalWorld(respawnWorld)) {
                // If respawn is in Hub world, redirect to bed in survival or survival world spawn
                World survivalWorld = plugin.getSurvivalManager().getSurvivalWorld();
                if (survivalWorld != null) {
                    org.bukkit.Location bed = player.getRespawnLocation();
                    event.setRespawnLocation(bed != null ? bed : survivalWorld.getSpawnLocation());
                }
            }
            plugin.getSurvivalManager().addSurvivalPlayer(player);
            plugin.getScoreboardManager().remove(player);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerCommandPreprocess(org.bukkit.event.player.PlayerCommandPreprocessEvent event) {
        String msg = event.getMessage();
        if (msg.startsWith("//")) {
            String singleSlash = "/" + msg.substring(2);
            String lower = singleSlash.toLowerCase();
            if (lower.startsWith("/fpixel") || lower.startsWith("/fp")
                    || lower.startsWith("/fill") || lower.startsWith("/empty")
                    || lower.startsWith("/fillchunk") || lower.startsWith("/fillchunck")
                    || lower.startsWith("/undo")) {
                event.setMessage(singleSlash);
            }
        }
    }
}
