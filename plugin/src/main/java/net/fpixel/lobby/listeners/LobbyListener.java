package net.fpixel.lobby.listeners;

import net.fpixel.FPixelPlugin;
import net.fpixel.core.rank.Rank;
import net.fpixel.core.user.FPixelUser;
import net.fpixel.core.util.ChatUtil;
import net.fpixel.game.Arena;
import net.fpixel.lobby.menus.GameSelectorMenu;
import net.fpixel.lobby.menus.MapSelectMenu;
import net.fpixel.lobby.menus.PlayerHiderMenu;
import net.fpixel.lobby.menus.StatsMenu;
import java.util.List;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.entity.Firework;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.weather.WeatherChangeEvent;
import org.bukkit.inventory.ItemStack;

public class LobbyListener implements Listener {
    private final FPixelPlugin plugin;

    public LobbyListener(FPixelPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean isInLobby(Player player) {
        if (player == null || player.getWorld() == null) return false;
        if (plugin.getSurvivalManager() != null && plugin.getSurvivalManager().isSurvivalWorld(player.getWorld())) {
            return false;
        }
        String worldName = player.getWorld().getName().toLowerCase();
        if (worldName.contains("survival") || worldName.contains("parkour_studio")
                || worldName.startsWith("player_worlds") || worldName.startsWith("map_build_")) {
            return false;
        }
        if (plugin.getPlayerWorldManager() != null && plugin.getPlayerWorldManager().isPlayerWorld(player.getWorld())) {
            return false;
        }
        if (plugin.getParkourManager() != null && (plugin.getParkourManager().isInTestSession(player) || plugin.getParkourManager().getEditingMapId(player) != null)) {
            return false;
        }
        Location spawn = plugin.getLobbyManager().getSpawnLocation();
        if (spawn != null && spawn.getWorld() != null && !player.getWorld().equals(spawn.getWorld())) {
            return false;
        }
        return plugin.getGameManager().getPlayerArena(player) == null;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        event.joinMessage(ChatUtil.component("§e" + player.getName() + " joined §6§lFPixel"));

        plugin.getRankManager().loadRanks();
        plugin.getRankManager().updatePlayerDisplayName(player);
        plugin.getRankManager().applyPermissions(player);
        plugin.getLobbyManager().teleportToLobby(player);

        // Welcome Title
        Rank rank = plugin.getRankManager().getRank(player);
        ChatUtil.sendTitle(player, "§6§lFPIXEL NETWORK", "§eWelcome back, " + rank.getColor() + player.getName() + "§e!", 10, 50, 15);
        ChatUtil.playSound(player, Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.2f);

        // Chat welcome
        ChatUtil.sendMessage(player, "§aWelcome to §6§lFPixel Network§a!");
        ChatUtil.sendMessage(player, "§7Select a minigame using your §aNavigator Compass§7.");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        event.quitMessage(ChatUtil.component("§e" + player.getName() + " left §6§lFPixel"));
        plugin.getRankManager().removePermissions(player);
        plugin.getScoreboardManager().remove(player);
        plugin.getUserManager().unloadUser(player.getUniqueId());
    }


    @EventHandler
    public void onFood(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player player && isInLobby(player)) {
            event.setCancelled(true);
            player.setFoodLevel(20);
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && isInLobby(player)) {
            event.setCancelled(true);
            if (event.getCause() == EntityDamageEvent.DamageCause.VOID) {
                plugin.getLobbyManager().teleportToLobby(player);
            }
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (isInLobby(player)) {
            Location spawn = plugin.getLobbyManager().getSpawnLocation();
            Location loc = player.getLocation();
            if (loc.getWorld() != null && loc.getWorld().equals(spawn.getWorld())) {
                double dx = loc.getX() - spawn.getX();
                double dz = loc.getZ() - spawn.getZ();
                double distSq = dx * dx + dz * dz;

                // Expanded grand hub radius is 180 blocks, min Y is 50, max Y is 240
                if (distSq > 180 * 180 || loc.getY() < 50 || loc.getY() > 240) {
                    plugin.getLobbyManager().teleportToLobby(player);
                    ChatUtil.sendActionBar(player, "§c§lStay inside the Hub area!");
                    ChatUtil.playSound(player, Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        boolean inPlayerWorld = plugin.getPlayerWorldManager() != null
                && plugin.getPlayerWorldManager().getWorldForLocation(player.getLocation()) != null;
        if (inPlayerWorld) {
            return;
        }
        if (plugin.getGameManager().getPlayerArena(player) != null) {
            return;
        }
        // Hub (world) is the main world: never respawn in a survival/player world from a stale bed spawn
        Location respawnWorldLoc = event.getRespawnLocation();
        if (respawnWorldLoc == null || respawnWorldLoc.getWorld() == null
                || !plugin.getLobbyManager().isLobbyWorld(respawnWorldLoc.getWorld())) {
            event.setRespawnLocation(plugin.getLobbyManager().getSpawnLocation());
        }
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (isInLobby(player) && player.getGameMode() != GameMode.CREATIVE) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHangingBreak(org.bukkit.event.hanging.HangingBreakEvent event) {
        Location spawn = plugin.getLobbyManager().getSpawnLocation();
        if (spawn == null || spawn.getWorld() == null || !event.getEntity().getWorld().equals(spawn.getWorld())) return;
        if (event instanceof org.bukkit.event.hanging.HangingBreakByEntityEvent byEntity && byEntity.getRemover() instanceof Player player) {
            if (isInLobby(player) && player.getGameMode() != GameMode.CREATIVE) {
                event.setCancelled(true);
            }
        } else {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHangingDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof org.bukkit.entity.Hanging hanging)) return;
        Location spawn = plugin.getLobbyManager().getSpawnLocation();
        if (spawn == null || spawn.getWorld() == null || !hanging.getWorld().equals(spawn.getWorld())) return;
        if (event.getDamager() instanceof Player player) {
            if (isInLobby(player) && player.getGameMode() != GameMode.CREATIVE) {
                event.setCancelled(true);
            }
        } else {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        if (isInLobby(player) && player.getGameMode() != GameMode.CREATIVE) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        if (isInLobby(event.getPlayer()) && event.getPlayer().getGameMode() != GameMode.CREATIVE) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (!isInLobby(player)) return;

        if (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            ItemStack item = event.getItem();
            if (item == null) return;

            if (item.getType() == Material.COMPASS) {
                event.setCancelled(true);
                GameSelectorMenu.open(plugin, player);
            } else if (item.getType() == Material.PLAYER_HEAD) {
                event.setCancelled(true);
                StatsMenu.open(plugin, player);
            } else if (item.getType() == Material.LIME_DYE || item.getType() == Material.GRAY_DYE || item.getType() == Material.PURPLE_DYE) {
                event.setCancelled(true);
                PlayerHiderMenu.open(player);
            } else if (item.getType() == Material.NETHER_STAR) {
                event.setCancelled(true);
                net.fpixel.lobby.menus.QuickMenu.open(plugin, player);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFireworkDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof org.bukkit.entity.Firework) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBedReturnInteract(PlayerInteractEvent event) {
        ItemStack item = event.getItem();
        if (item == null || item.getType() != Material.RED_BED) return;

        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
            String name = item.getItemMeta().getDisplayName();
            if (name.contains("Lobby") || name.contains("Back") || name.contains("Hub") || name.contains("Return")) {
                event.setCancelled(true);
                Player player = event.getPlayer();
                Arena arena = plugin.getGameManager().getPlayerArena(player);
                if (arena != null) {
                    arena.leave(player);
                }
                plugin.getLobbyManager().teleportToLobby(player);
                ChatUtil.sendMessage(player, "§eReturned to the Hub!");
                ChatUtil.playSound(player, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayAgainInteract(PlayerInteractEvent event) {
        ItemStack item = event.getItem();
        if (item == null || item.getType() != Material.PAPER) return;

        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
            String name = item.getItemMeta().getDisplayName();
            if (name.contains("Play Again")) {
                event.setCancelled(true);
                Player player = event.getPlayer();
                Arena arena = plugin.getGameManager().getPlayerArena(player);
                if (arena != null) {
                    String gameType = arena.getGameType();
                    arena.leave(player);
                    ChatUtil.sendMessage(player, "§aSearching for a new §e" + gameType + " §agame...");
                    org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        if (player.isOnline()) {
                            plugin.getGameManager().joinQueue(player, gameType);
                        }
                    }, 5L);
                } else {
                    ChatUtil.sendMessage(player, "§cYou are not currently in a minigame!");
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSpectatorTeleporterInteract(PlayerInteractEvent event) {
        ItemStack item = event.getItem();
        if (item == null || item.getType() != Material.COMPASS) return;

        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
            String name = item.getItemMeta().getDisplayName();
            if (name.contains("Select Map")) {
                event.setCancelled(true);
                Player player = event.getPlayer();
                Arena arena = plugin.getGameManager().getPlayerArena(player);
                if (arena != null) {
                    MapSelectMenu.open(plugin, player, arena.getGameType());
                } else {
                    GameSelectorMenu.open(plugin, player);
                }
                return;
            }
            if (name.contains("Teleporter")) {
                event.setCancelled(true);
                Player player = event.getPlayer();
                Arena arena = plugin.getGameManager().getPlayerArena(player);
                if (arena != null) {
                    List<Player> alive = arena.getAlivePlayers();
                    if (!alive.isEmpty()) {
                        Player target = alive.get(new java.util.Random().nextInt(alive.size()));
                        player.teleport(target.getLocation());
                        ChatUtil.sendMessage(player, "§aTeleported to §e" + target.getName() + "§a!");
                        ChatUtil.playSound(player, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.2f);
                    } else {
                        ChatUtil.sendMessage(player, "§cNo alive players found to spectate.");
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSkyWarsKitInteract(PlayerInteractEvent event) {
        ItemStack item = event.getItem();
        if (item == null || item.getType() != Material.BOW) return;

        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
            String name = item.getItemMeta().getDisplayName();
            if (name.contains("Kit") || name.contains("Select Kit")) {
                event.setCancelled(true);
                Player player = event.getPlayer();
                Arena arena = plugin.getGameManager().getPlayerArena(player);
                if (arena instanceof net.fpixel.games.skywars.SkyWarsGame sw) {
                    net.fpixel.games.skywars.SkyWarsKitMenu.open(plugin, player, sw);
                }
            }
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        String title = event.getView().getTitle();

        ItemStack clicked = event.getCurrentItem();
        if (clicked != null && clicked.getType() == Material.RED_BED && clicked.hasItemMeta() && clicked.getItemMeta().hasDisplayName()) {
            String name = clicked.getItemMeta().getDisplayName();
            if (name.contains("Lobby") || name.contains("Back") || name.contains("Hub") || name.contains("Return")) {
                event.setCancelled(true);
                player.closeInventory();
                Arena arena = plugin.getGameManager().getPlayerArena(player);
                if (arena != null) {
                    arena.leave(player);
                }
                plugin.getLobbyManager().teleportToLobby(player);
                ChatUtil.sendMessage(player, "§eReturned to the Hub!");
                ChatUtil.playSound(player, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
                return;
            }
        }

        if (clicked != null && clicked.getType() == Material.PAPER && clicked.hasItemMeta() && clicked.getItemMeta().hasDisplayName()) {
            String name = clicked.getItemMeta().getDisplayName();
            if (name.contains("Play Again")) {
                event.setCancelled(true);
                player.closeInventory();
                Arena arena = plugin.getGameManager().getPlayerArena(player);
                if (arena != null) {
                    String gameType = arena.getGameType();
                    arena.leave(player);
                    ChatUtil.sendMessage(player, "§aSearching for a new §e" + gameType + " §agame...");
                    org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        if (player.isOnline()) {
                            plugin.getGameManager().joinQueue(player, gameType);
                        }
                    }, 5L);
                }
                return;
            }
        }

        if (clicked != null && clicked.getType() == Material.COMPASS && clicked.hasItemMeta() && clicked.getItemMeta().hasDisplayName()) {
            String name = clicked.getItemMeta().getDisplayName();
            if (name.contains("Select Map")) {
                event.setCancelled(true);
                player.closeInventory();
                Arena arena = plugin.getGameManager().getPlayerArena(player);
                if (arena != null) {
                    MapSelectMenu.open(plugin, player, arena.getGameType());
                } else {
                    GameSelectorMenu.open(plugin, player);
                }
                return;
            }
        }

        if (title.contains("Game Navigator")) {
            event.setCancelled(true);
            GameSelectorMenu.handleClick(plugin, player, event.getRawSlot(), event.getClick());
        } else if (title.contains("FPixel Quick Menu")) {
            event.setCancelled(true);
            net.fpixel.lobby.menus.QuickMenu.handleClick(plugin, player, event.getRawSlot());
        } else if (title.contains("Select Map:")) {
            event.setCancelled(true);
            MapSelectMenu.handleClick(plugin, player, title, event.getRawSlot());
        } else if (title.contains("Player Visibility")) {
            event.setCancelled(true);
            PlayerHiderMenu.handleClick(plugin, player, event.getRawSlot());
        } else if (title.contains("My Profile & Stats")) {
            event.setCancelled(true);
        } else if (title.contains("Select SkyWars Kit")) {
            event.setCancelled(true);
            net.fpixel.games.skywars.SkyWarsKitMenu.handleClick(plugin, player, event.getRawSlot());
        } else if (isInLobby(player) && player.getGameMode() != GameMode.CREATIVE) {
            // Lock lobby inventory
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onWeather(WeatherChangeEvent event) {
        if (event.toWeatherState()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onLeavesDecay(org.bukkit.event.block.LeavesDecayEvent event) {
        if (event.getBlock().getWorld().getName().equalsIgnoreCase("world")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onItemSpawn(org.bukkit.event.entity.ItemSpawnEvent event) {
        if (event.getEntity().getWorld().getName().equalsIgnoreCase("world")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerDropItem(PlayerDropItemEvent event) {
        if (isInLobby(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    /**
     * Prevents any natural or monster mob spawning across minigame maps, arenas, lobbies and builder worlds.
     * Only true survival SMP worlds allow mob spawning.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCreatureSpawn(org.bukkit.event.entity.CreatureSpawnEvent event) {
        org.bukkit.World world = event.getLocation().getWorld();
        if (world == null) return;

        // Allow natural mob spawning strictly in true Survival SMP worlds
        if (plugin.getSurvivalManager() != null && plugin.getSurvivalManager().isSurvivalWorld(world)) {
            return;
        }
        if (plugin.getPlayerWorldManager() != null && plugin.getPlayerWorldManager().isPlayerWorld(world)) {
            var pw = plugin.getPlayerWorldManager().getWorld(world.getName());
            if (pw != null && "SURVIVAL".equalsIgnoreCase(pw.getDefaultGameMode())) {
                return;
            }
        }

        // Allow plugin-driven game spawns (e.g. Iron Golems/Silverfish in BedWars, Doom Dragon in SkyWars, NPC armor stands)
        var reason = event.getSpawnReason();
        if (reason == org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.CUSTOM
                || reason == org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.BUILD_IRONGOLEM
                || reason == org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.BUILD_SNOWMAN
                || reason == org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.SPAWNER_EGG) {
            return;
        }

        // Cancel all other mob spawning in minigames, void arenas, lobbies, map maker worlds
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntitySpawn(org.bukkit.event.entity.EntitySpawnEvent event) {
        org.bukkit.entity.Entity entity = event.getEntity();
        if (!(entity instanceof org.bukkit.entity.LivingEntity)) {
            return;
        }
        if (entity instanceof Player || entity instanceof org.bukkit.entity.ArmorStand) {
            return;
        }

        org.bukkit.World world = entity.getWorld();
        if (world == null) return;

        if (plugin.getSurvivalManager() != null && plugin.getSurvivalManager().isSurvivalWorld(world)) {
            return;
        }
        if (plugin.getPlayerWorldManager() != null && plugin.getPlayerWorldManager().isPlayerWorld(world)) {
            var pw = plugin.getPlayerWorldManager().getWorld(world.getName());
            if (pw != null && "SURVIVAL".equalsIgnoreCase(pw.getDefaultGameMode())) {
                return;
            }
        }

        // Allow BedWars shop iron golem / silverfish and SkyWars doom dragon
        if (entity instanceof org.bukkit.entity.IronGolem || entity instanceof org.bukkit.entity.Silverfish || entity instanceof org.bukkit.entity.EnderDragon) {
            return;
        }

        event.setCancelled(true);
    }

    /**
     * Ensures minigame chests (SkyWars, custom maps, playtest worlds) are never empty when opened by players.
     */

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryOpen(org.bukkit.event.inventory.InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        if (plugin.getGameManager().getPlayerArena(player) != null) return;
        var inv = event.getInventory();
        if (inv == null || !inv.isEmpty()) return;

        var holder = inv.getHolder();
        Location loc = null;
        if (holder instanceof org.bukkit.block.Chest chest) {
            loc = chest.getLocation();
        } else if (holder instanceof org.bukkit.block.DoubleChest doubleChest) {
            loc = doubleChest.getLocation();
        }

        if (loc == null || loc.getWorld() == null) return;
        for (Arena arena : plugin.getGameManager().getArenas()) {
            if (arena.getWorld() != null && arena.getWorld().equals(loc.getWorld())
                    && arena.getState() == net.fpixel.game.GameState.IN_GAME) {
                return;
            }
        }

        String wName = loc.getWorld().getName().toLowerCase();
        if (wName.startsWith("map_build_") || (plugin.getMapMakerManager() != null && plugin.getMapMakerManager().isBuilderWorld(loc.getWorld()))) {
            double dist = Math.sqrt(Math.pow(loc.getX(), 2) + Math.pow(loc.getZ(), 2));
            if (dist <= 22) {
                net.fpixel.games.skywars.SkyWarsGame.fillStaticMidChest(inv);
            } else {
                net.fpixel.games.skywars.SkyWarsGame.fillStaticIslandChest(inv);
            }
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onChestOpen(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        var block = event.getClickedBlock();
        if (block == null) return;
        if (block.getType() != Material.CHEST && block.getType() != Material.TRAPPED_CHEST) return;
        if (!(block.getState() instanceof org.bukkit.block.Chest chest)) return;

        Player player = event.getPlayer();
        if (plugin.getGameManager().getPlayerArena(player) != null) return;
        for (Arena arena : plugin.getGameManager().getArenas()) {
            if (arena.getWorld() != null && arena.getWorld().equals(block.getWorld())
                    && arena.getState() == net.fpixel.game.GameState.IN_GAME) {
                return;
            }
        }
        String wName = block.getWorld().getName().toLowerCase();
        if (wName.startsWith("map_build_") || (plugin.getMapMakerManager() != null && plugin.getMapMakerManager().isBuilderWorld(block.getWorld()))) {
            if (chest.getBlockInventory().isEmpty()) {
                double dist = Math.sqrt(Math.pow(chest.getX(), 2) + Math.pow(chest.getZ(), 2));
                if (dist <= 22) {
                    net.fpixel.games.skywars.SkyWarsGame.fillStaticMidChest(chest.getBlockInventory());
                } else {
                    net.fpixel.games.skywars.SkyWarsGame.fillStaticIslandChest(chest.getBlockInventory());
                }
            }
        }
    }
}
