package net.fpixel.core.watchdog;

import net.fpixel.FPixelPlugin;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.*;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.potion.PotionEffectType;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Listens for client handshake brand packets, plugin messages, and live movement/combat patterns
 * to feed real-time integrity signals to the WatchdogManager.
 */
public class WatchdogListener implements Listener {

    private final FPixelPlugin plugin;
    private final WatchdogManager watchdog;

    // Movement tracking
    private final Map<UUID, Integer> airTicks = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastBreakTime = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> breakCount = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastBlockPlaceTime = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastTeleportOrJoinTime = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastVelocityTime = new ConcurrentHashMap<>();

    private static final long TELEPORT_GRACE_MS = 3000L;
    private static final long VELOCITY_GRACE_MS = 2500L;
    private static final double MAX_VALID_MOVE_DELTA = 10.0;

    public WatchdogListener(FPixelPlugin plugin, WatchdogManager watchdog) {
        this.plugin = plugin;
        this.watchdog = watchdog;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(org.bukkit.event.block.BlockPlaceEvent event) {
        lastBlockPlaceTime.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
        airTicks.put(event.getPlayer().getUniqueId(), 0);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uid = player.getUniqueId();
        lastTeleportOrJoinTime.put(uid, System.currentTimeMillis());
        airTicks.put(uid, 0);
        watchdog.registerPlayer(player);

        // Verify client brand after 5 ticks when client packet is delivered
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                String brand = player.getClientBrandName();
                if (brand != null && !brand.isBlank()) {
                    watchdog.processClientBrand(player, brand);
                }
            }
        }, 5L);

        // Secondary verification after 25 ticks (1.25s) in case of slow handshake
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                String brand = player.getClientBrandName();
                if (brand != null && !brand.isBlank()) {
                    watchdog.processClientBrand(player, brand);
                }
            }
        }, 25L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID uid = event.getPlayer().getUniqueId();
        airTicks.remove(uid);
        lastBreakTime.remove(uid);
        breakCount.remove(uid);
        lastBlockPlaceTime.remove(uid);
        lastTeleportOrJoinTime.remove(uid);
        lastVelocityTime.remove(uid);
        watchdog.unregisterPlayer(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        UUID uid = event.getPlayer().getUniqueId();
        lastTeleportOrJoinTime.put(uid, System.currentTimeMillis());
        airTicks.put(uid, 0);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        UUID uid = event.getPlayer().getUniqueId();
        lastTeleportOrJoinTime.put(uid, System.currentTimeMillis());
        airTicks.put(uid, 0);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        UUID uid = event.getPlayer().getUniqueId();
        lastTeleportOrJoinTime.put(uid, System.currentTimeMillis());
        airTicks.put(uid, 0);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVelocity(PlayerVelocityEvent event) {
        UUID uid = event.getPlayer().getUniqueId();
        lastVelocityTime.put(uid, System.currentTimeMillis());
        airTicks.put(uid, 0);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onToggleFlight(PlayerToggleFlightEvent event) {
        UUID uid = event.getPlayer().getUniqueId();
        lastVelocityTime.put(uid, System.currentTimeMillis());
        airTicks.put(uid, 0);
    }

    /**
     * Inspects custom channels requested by the client. Hack clients like Wurst, Meteor, Aristois
     * often register custom channels.
     */
    @EventHandler
    public void onChannelRegister(PlayerRegisterChannelEvent event) {
        String channel = event.getChannel().toLowerCase();
        // Allow legitimate recipe-viewer / utility mod channels (e.g. jei:cheat_permission)
        if (channel.startsWith("jei:")) {
            return;
        }
        if (channel.contains("wurst") || channel.contains("meteor") || channel.contains("liquid")
                || channel.contains("aristois") || channel.contains("cheat") || channel.contains("hack")) {
            watchdog.penalize(event.getPlayer(), 100, "Verboden hack client kanaal geregistreerd: " + event.getChannel());
        }
    }

    /**
     * Live Movement Checks (Fly, Hover, High Speed).
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.ADVENTURE) return;
        if (player.getAllowFlight() || player.isFlying() || player.isGliding()) return;
        if (player.isInsideVehicle()) return;

        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;
        if (from.getWorld() == null || !from.getWorld().equals(to.getWorld())) {
            airTicks.put(player.getUniqueId(), 0);
            return;
        }

        UUID uid = player.getUniqueId();
        long now = System.currentTimeMillis();

        // Grace period after join, teleport, respawn, or world change to prevent stale-position desync false positives
        if (now - lastTeleportOrJoinTime.getOrDefault(uid, 0L) < TELEPORT_GRACE_MS) {
            airTicks.put(uid, 0);
            return;
        }

        // Bedrock Edition players use touch controls, client-side predictive physics and scaffolding packets
        boolean isBedrock = (plugin.getBedrockManager() != null && plugin.getBedrockManager().isBedrock(player))
                || player.getName().startsWith(".");
        if (isBedrock) {
            airTicks.put(uid, 0);
            return;
        }

        // 1. Horizontal Speed Check
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double horizontalDist = Math.sqrt(dx * dx + dz * dz);

        // Ignore teleport-scale position deltas (e.g. client/server desync on join or chunk load)
        if (horizontalDist > MAX_VALID_MOVE_DELTA) {
            airTicks.put(uid, 0);
            return;
        }

        // Maximum normal horizontal speed on ground is ~0.65 (sprinting) or ~0.9 with Speed II
        double maxAllowedSpeed = 1.20;
        if (hasPotionEffectName(player, "speed")) {
            maxAllowedSpeed += 0.40;
        }

        boolean inVelocityGrace = (now - lastVelocityTime.getOrDefault(uid, 0L) < VELOCITY_GRACE_MS)
                || watchdog.hasLaunchpadGrace(player);
        if (inVelocityGrace) {
            airTicks.put(uid, 0);
            return;
        }

        if (horizontalDist > maxAllowedSpeed && from.getY() <= to.getY()) {
            if (plugin.getScuffedModeManager() != null && plugin.getScuffedModeManager().isEnabled()
                    && plugin.getGameManager() != null && plugin.getGameManager().getPlayerArena(player) != null) {
                return;
            }
            watchdog.penalize(player, 5, "Abnormale snelheid / Speed Hack (" + String.format("%.2f", horizontalDist) + " b/t)");
            return;
        }

        // 2. Fly & Mid-Air Hover Check

        // Minigames (SkyWars, The Bridge, Parkour) feature bridging, clutching, and knockback:
        // do not run mid-air hover penalties during active minigames
        if (plugin.getGameManager() != null && plugin.getGameManager().getPlayerArena(player) != null) {
            airTicks.put(uid, 0);
            return;
        }

        // If sneaking or on ground (e.g. bridging on block edges), reset air count immediately!
        if (player.isSneaking() || player.isOnGround()) {
            airTicks.put(uid, 0);
            return;
        }

        // If player placed a block in the last 2.5 seconds, they are actively bridging/building
        long lastPlace = lastBlockPlaceTime.getOrDefault(uid, 0L);
        if (System.currentTimeMillis() - lastPlace < 2500) {
            airTicks.put(uid, 0);
            return;
        }

        double dy = to.getY() - from.getY();
        boolean inLiquidOrClimbing = player.isInWater() || player.isInLava() || player.isClimbing();
        boolean hasJumpBoost = hasPotionEffectName(player, "jump_boost", "levitation");

        if (!inLiquidOrClimbing && !hasJumpBoost) {
            // Check surrounding blocks around player footprint and below (detects slabs, stairs, fences, walls, chests, etc.)
            boolean hasGroundBelow = false;
            double px = to.getX();
            double py = to.getY();
            double pz = to.getZ();
            double[] offsets = {-0.4, 0.0, 0.4};
            for (double ox : offsets) {
                for (double oz : offsets) {
                    for (double oy : new double[]{-1.0, -0.5, 0.0}) {
                        Block b = to.getWorld().getBlockAt((int) Math.floor(px + ox), (int) Math.floor(py + oy), (int) Math.floor(pz + oz));
                        if (!b.isPassable() || b.getType() == Material.WATER || b.getType() == Material.LADDER || b.getType() == Material.SCAFFOLDING) {
                            hasGroundBelow = true;
                            break;
                        }
                    }
                    if (hasGroundBelow) break;
                }
                if (hasGroundBelow) break;
            }

            if (!hasGroundBelow) {
                int airCount = airTicks.getOrDefault(uid, 0) + 1;
                airTicks.put(uid, airCount);

                // If ascending in the air for more than 25 consecutive move packets without ground or effects
                if (dy > 0.35 && airCount > 25) {
                    watchdog.penalize(player, 5, "Vliegen in survival / Fly Hack (Ascending in mid-air)");
                    airTicks.put(uid, 0);
                    return;
                }

                // If hovering at exact same Y in mid-air for more than 50 packets without falling,
                // and there are NO solid blocks within 3 blocks directly beneath
                if (Math.abs(dy) < 0.0001 && airCount > 50) {
                    boolean nearbyFloor = false;
                    for (int dyCheck = 1; dyCheck <= 3; dyCheck++) {
                        Block b = to.clone().subtract(0, dyCheck, 0).getBlock();
                        if (!b.isPassable()) {
                            nearbyFloor = true;
                            break;
                        }
                    }
                    if (!nearbyFloor) {
                        // Rubberband player to avoid false-positive kicks from client jitter / bridging
                        player.teleport(from);
                        airTicks.put(uid, 0);
                        return;
                    }
                }
            } else {
                airTicks.put(uid, 0);
            }
        } else {
            airTicks.put(uid, 0);
        }
    }

    /**
     * Combat Reach & KillAura checks.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)) return;
        Entity target = event.getEntity();
        if (!(target instanceof LivingEntity)) return;
        if (player.getGameMode() == GameMode.CREATIVE) return;

        Location eye = player.getEyeLocation();
        if (eye == null) eye = player.getLocation();
        if (eye == null || target.getLocation() == null) return;
        double distance = getDistanceToTarget(eye, target);
        // Max vanilla Java reach is ~3.0 - 3.5 blocks. Bedrock Edition has native reach up to 5.5 - 6.0 blocks with touch controls
        boolean isBedrock = (plugin.getBedrockManager() != null && plugin.getBedrockManager().isBedrock(player))
                || player.getName().startsWith(".");
        double maxAllowedReach = isBedrock ? 6.50 : 4.60;
        if (distance > maxAllowedReach) {
            watchdog.penalize(player, 5, "Onmogelijke aanvalsafstand / Reach Hack (" + String.format("%.2f", distance) + " blocks)");
        }
    }

    private double getDistanceToTarget(Location eye, Entity target) {
        try {
            var box = target.getBoundingBox();
            if (box != null) {
                double cx = Math.max(box.getMinX(), Math.min(eye.getX(), box.getMaxX()));
                double cy = Math.max(box.getMinY(), Math.min(eye.getY(), box.getMaxY()));
                double cz = Math.max(box.getMinZ(), Math.min(eye.getZ(), box.getMaxZ()));
                return Math.sqrt(Math.pow(eye.getX() - cx, 2) + Math.pow(eye.getY() - cy, 2) + Math.pow(eye.getZ() - cz, 2));
            }
        } catch (Throwable ignored) {
            // Fallback for mocked entities in tests
        }
        return eye.distance(target.getLocation());
    }

    /**
     * FastBreak / Nuker checks.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.ADVENTURE) return;

        UUID uid = player.getUniqueId();
        long now = System.currentTimeMillis();
        long last = lastBreakTime.getOrDefault(uid, 0L);
        lastBreakTime.put(uid, now);

        // Detect implausible rapid block breaks (allows Efficiency V / Haste II insta-mine packet batching)
        if (now - last < 40) {
            int count = breakCount.getOrDefault(uid, 0) + 1;
            breakCount.put(uid, count);
            if (count > 10) {
                watchdog.penalize(player, 5, "Te snel blokken breken / FastBreak Nuker Hack (" + count + " blocks in <50ms)");
                breakCount.put(uid, 0);
            }
        } else {
            breakCount.put(uid, 0);
        }
    }

    private boolean hasPotionEffectName(Player player, String... names) {
        for (org.bukkit.potion.PotionEffect effect : player.getActivePotionEffects()) {
            String key = effect.getType().getKey().getKey().toLowerCase();
            for (String name : names) {
                if (key.equals(name)) {
                    return true;
                }
            }
        }
        return false;
    }
}
