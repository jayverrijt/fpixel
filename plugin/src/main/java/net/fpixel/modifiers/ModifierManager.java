package net.fpixel.modifiers;

import com.google.gson.*;
import net.fpixel.FPixelPlugin;
import net.fpixel.core.util.ChatUtil;
import net.fpixel.core.util.ItemBuilder;
import net.fpixel.worlds.PlayerWorld;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.geysermc.cumulus.form.SimpleForm;
import org.geysermc.floodgate.api.FloodgateApi;
import org.geysermc.floodgate.api.player.FloodgatePlayer;

import java.io.File;
import java.io.FileReader;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class ModifierManager implements Listener {
    private static final class OpenJavaForm {
        final String worldId;
        final String formId;
        final Map<Integer, String> slotToButtonId = new HashMap<>();

        OpenJavaForm(String worldId, String formId) {
            this.worldId = worldId;
            this.formId = formId;
        }
    }

    private final FPixelPlugin plugin;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final File modifiersDir;
    private final File packagesDir;
    private final File storageDir;
    private final File registryFile;
    private final Map<String, ModifierInfo> registry = new LinkedHashMap<>();
    private final Map<UUID, OpenJavaForm> openJavaForms = new ConcurrentHashMap<>();
    private final Set<String> activeBreakGuard = ConcurrentHashMap.newKeySet();
    private final Map<String, World> activeWorldByUid = new ConcurrentHashMap<>();

    private ModifierHostClient hostClient;

    public ModifierManager(FPixelPlugin plugin) {
        this.plugin = plugin;
        this.modifiersDir = new File(plugin.getDataFolder(), "modifiers");
        this.packagesDir = new File(modifiersDir, "packages");
        this.storageDir = new File(modifiersDir, "storage");
        this.registryFile = new File(modifiersDir, "registry.json");

        this.modifiersDir.mkdirs();
        this.packagesDir.mkdirs();
        this.storageDir.mkdirs();

        loadRegistry();
        startHost();
        loadAllWorldModifiers();

        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    private File findHostDll() {
        File local = new File(modifiersDir, "host/FPixel.Modifiers.Host.dll");
        if (local.exists()) return local;

        // Check workspace relative path (e.g. ../modifiers-host/...)
        File worldContainer = plugin.getServer().getWorldContainer().getAbsoluteFile();
        File parent = worldContainer.getParentFile();
        if (parent != null) {
            File devHost = new File(parent, "modifiers-host/FPixel.Modifiers.Host/bin/Release/net10.0/FPixel.Modifiers.Host.dll");
            if (devHost.exists()) return devHost;
        }
        return local;
    }

    public void startHost() {
        if (hostClient != null) {
            hostClient.stop();
        }
        File hostDll = findHostDll();
        hostClient = new ModifierHostClient(
                plugin.getLogger(),
                hostDll,
                this::handleBlockQuery,
                this::handleChunkQuery,
                msg -> plugin.getLogger().info("[C# Modifier] " + msg)
        );
        hostClient.start();
    }

    public void shutdown() {
        if (hostClient != null) {
            hostClient.stop();
        }
    }

    public synchronized void loadRegistry() {
        registry.clear();
        if (!registryFile.exists()) return;
        try (FileReader reader = new FileReader(registryFile)) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            if (root.has("modifiers") && root.get("modifiers").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("modifiers")) {
                    ModifierInfo info = gson.fromJson(el, ModifierInfo.class);
                    if (info != null && info.getId() != null && !info.getId().isBlank()) {
                        registry.put(info.getId().toLowerCase(), info);
                    }
                }
            }
            plugin.getLogger().info("[Modifiers] Loaded " + registry.size() + " C# modifiers from registry.");
        } catch (Exception e) {
            plugin.getLogger().warning("[Modifiers] Failed to load registry.json: " + e.getMessage());
        }
    }

    public Collection<ModifierInfo> getRegisteredModifiers() {
        return Collections.unmodifiableCollection(registry.values());
    }

    public ModifierInfo getModifierInfo(String id) {
        if (id == null) return null;
        return registry.get(id.toLowerCase());
    }

    public boolean isHostRunning() {
        return hostClient != null && hostClient.isRunning();
    }

    public void loadAllWorldModifiers() {
        if (!isHostRunning() || plugin.getPlayerWorldManager() == null) return;
        for (PlayerWorld pw : plugin.getPlayerWorldManager().getAllWorlds()) {
            for (String modId : pw.getInstalledModifiers()) {
                loadModifierIntoHost(pw.getUid(), modId);
            }
        }
    }

    public boolean installModifier(String worldUid, String modifierId) {
        if (plugin.getPlayerWorldManager() == null) return false;
        PlayerWorld pw = plugin.getPlayerWorldManager().getWorld(worldUid);
        ModifierInfo info = getModifierInfo(modifierId);
        if (pw == null || info == null) return false;

        pw.addModifier(info.getId());
        plugin.getPlayerWorldManager().saveWorlds();

        if (isHostRunning()) {
            loadModifierIntoHost(pw.getUid(), info.getId());
        }
        return true;
    }

    public boolean removeModifier(String worldUid, String modifierId) {
        if (plugin.getPlayerWorldManager() == null) return false;
        PlayerWorld pw = plugin.getPlayerWorldManager().getWorld(worldUid);
        if (pw == null) return false;

        boolean removed = pw.removeModifier(modifierId);
        if (removed) {
            plugin.getPlayerWorldManager().saveWorlds();
            if (isHostRunning()) {
                hostClient.unloadModifier(pw.getUid(), modifierId);
            }
        }
        return removed;
    }

    private void loadModifierIntoHost(String worldUid, String modifierId) {
        ModifierInfo info = getModifierInfo(modifierId);
        if (info == null || !isHostRunning()) return;

        String pkgFile = (info.getPackageFile() != null && !info.getPackageFile().isBlank())
                ? info.getPackageFile()
                : info.getId() + ".fpmod";
        File pkg = new File(packagesDir, pkgFile);
        if (!pkg.exists()) {
            plugin.getLogger().warning("[Modifiers] Package not found: " + pkg.getAbsolutePath());
            return;
        }

        hostClient.loadModifier(worldUid, info.getId(), pkg.getAbsolutePath(), storageDir.getAbsolutePath())
                .whenComplete((resp, err) -> {
                    if (err != null) {
                        plugin.getLogger().warning("[Modifiers] Error loading " + info.getId() + " for " + worldUid + ": " + err.getMessage());
                    } else if (resp != null && !resp.get("ok").getAsBoolean()) {
                        plugin.getLogger().warning("[Modifiers] Failed loading " + info.getId() + ": " + resp.get("error"));
                    }
                });
    }

    private PlayerWorld resolvePlayerWorld(World world) {
        if (world == null || plugin.getPlayerWorldManager() == null) return null;
        return plugin.getPlayerWorldManager().getWorldFromWorldName(world.getName());
    }

    private boolean hasModifiers(PlayerWorld pw) {
        return pw != null && !pw.getInstalledModifiers().isEmpty() && isHostRunning();
    }

    private String handleBlockQuery(String worldId, int x, int y, int z) {
        if (plugin.getPlayerWorldManager() == null) return "minecraft:air";
        PlayerWorld pw = plugin.getPlayerWorldManager().getWorld(worldId);
        if (pw == null) return "minecraft:air";
        World w = plugin.getPlayerWorldManager().getOverworld(pw);
        if (w == null) return "minecraft:air";

        if (Bukkit.isPrimaryThread()) {
            return "minecraft:" + w.getBlockAt(x, y, z).getType().name().toLowerCase();
        }
        try {
            return Bukkit.getScheduler().callSyncMethod(plugin, () ->
                    "minecraft:" + w.getBlockAt(x, y, z).getType().name().toLowerCase()
            ).get(2, TimeUnit.SECONDS);
        } catch (Exception e) {
            return "minecraft:air";
        }
    }

    private String handleChunkQuery(String worldId, int chunkX, int chunkZ, int minY, int maxY) {
        World w = activeWorldByUid.get(worldId.toUpperCase());
        if (w == null) {
            w = Bukkit.getWorld(worldId);
        }
        if (w == null && plugin.getPlayerWorldManager() != null) {
            PlayerWorld pw = plugin.getPlayerWorldManager().getWorld(worldId);
            if (pw != null) w = plugin.getPlayerWorldManager().getOverworld(pw);
        }
        if (w == null) {
            plugin.getLogger().warning("[Modifiers] handleChunkQuery could not resolve world for id=" + worldId);
            return "";
        }

        final World targetWorld = w;
        try {
            ChunkSnapshot snap = Bukkit.isPrimaryThread()
                    ? targetWorld.getChunkAt(chunkX, chunkZ).getChunkSnapshot(false, false, false)
                    : Bukkit.getScheduler().callSyncMethod(plugin, () ->
                            targetWorld.getChunkAt(chunkX, chunkZ).getChunkSnapshot(false, false, false)
                    ).get(5, TimeUnit.SECONDS);

            StringBuilder sb = new StringBuilder();
            int clampedMin = Math.max(targetWorld.getMinHeight(), minY);
            int clampedMax = Math.min(targetWorld.getMaxHeight() - 1, maxY);
            int minX = chunkX << 4;
            int minZ = chunkZ << 4;
            for (int lx = 0; lx < 16; lx++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int y = clampedMin; y <= clampedMax; y++) {
                        Material mat = snap.getBlockType(lx, y, lz);
                        if (!mat.isAir()) {
                            sb.append(minX + lx).append(',').append(y).append(',').append(minZ + lz)
                                    .append("=minecraft:").append(mat.name().toLowerCase()).append(';');
                        }
                    }
                }
            }
            return sb.toString();
        } catch (Exception e) {
            plugin.getLogger().warning("[Modifiers] handleChunkQuery failed: " + e.getMessage());
            return "";
        }
    }

    // ==================== Event Bridges ====================

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        PlayerWorld pw = resolvePlayerWorld(player.getWorld());
        if (!hasModifiers(pw)) return;

        JsonObject payload = new JsonObject();
        payload.add("Player", serializePlayer(player));
        dispatchAsync(pw.getUid(), "PlayerJoin", payload, player.getWorld());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        PlayerWorld pw = resolvePlayerWorld(player.getWorld());
        if (!hasModifiers(pw)) return;

        JsonObject payload = new JsonObject();
        payload.add("Player", serializePlayer(player));
        dispatchAsync(pw.getUid(), "PlayerJoin", payload, player.getWorld());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        openJavaForms.remove(player.getUniqueId());
        PlayerWorld pw = resolvePlayerWorld(player.getWorld());
        if (!hasModifiers(pw)) return;

        JsonObject payload = new JsonObject();
        payload.add("Player", serializePlayer(player));
        dispatchAsync(pw.getUid(), "PlayerQuit", payload, player.getWorld());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        String key = block.getWorld().getName() + ":" + block.getX() + "," + block.getY() + "," + block.getZ();
        if (activeBreakGuard.contains(key)) return;

        PlayerWorld pw = resolvePlayerWorld(block.getWorld());
        if (!hasModifiers(pw)) return;

        JsonObject payload = new JsonObject();
        payload.add("Player", serializePlayer(event.getPlayer()));
        payload.add("Block", serializeBlockPos(pw.getUid(), block));
        payload.addProperty("BlockType", "minecraft:" + block.getType().name().toLowerCase());

        if (dispatchSync(pw.getUid(), "BlockBreak", payload, block.getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        PlayerWorld pw = resolvePlayerWorld(block.getWorld());
        if (!hasModifiers(pw)) return;

        JsonObject payload = new JsonObject();
        payload.add("Player", serializePlayer(event.getPlayer()));
        payload.add("Block", serializeBlockPos(pw.getUid(), block));
        payload.addProperty("BlockType", "minecraft:" + block.getType().name().toLowerCase());

        if (dispatchSync(pw.getUid(), "BlockPlace", payload, block.getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        PlayerWorld pw = resolvePlayerWorld(player.getWorld());
        if (!hasModifiers(pw)) return;
        if (event.getAction() == Action.PHYSICAL) return;

        JsonObject payload = new JsonObject();
        payload.add("Player", serializePlayer(player));
        payload.addProperty("Action", event.getAction().name());
        if (event.getClickedBlock() != null) {
            payload.add("ClickedBlock", serializeBlockPos(pw.getUid(), event.getClickedBlock()));
            payload.addProperty("ClickedBlockType", "minecraft:" + event.getClickedBlock().getType().name().toLowerCase());
        }
        ItemStack item = event.getItem();
        payload.addProperty("ItemType", item != null ? "minecraft:" + item.getType().name().toLowerCase() : "minecraft:air");

        if (dispatchSync(pw.getUid(), "PlayerInteract", payload, player.getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageEvent event) {
        PlayerWorld pw = resolvePlayerWorld(event.getEntity().getWorld());
        if (!hasModifiers(pw)) return;

        JsonObject payload = new JsonObject();
        if (event.getEntity() instanceof Player victim) {
            payload.add("VictimPlayer", serializePlayer(victim));
        }
        if (event instanceof EntityDamageByEntityEvent byEntity && byEntity.getDamager() instanceof Player attacker) {
            payload.add("AttackerPlayer", serializePlayer(attacker));
        }
        payload.addProperty("VictimType", "minecraft:" + event.getEntityType().name().toLowerCase());
        payload.addProperty("Damage", event.getDamage());
        payload.addProperty("Cause", event.getCause().name());

        if (dispatchSync(pw.getUid(), "EntityDamage", payload, event.getEntity().getWorld())) {
            event.setCancelled(true);
        }
    }

    public boolean dispatchModifierCommand(Player player, String command, String[] args) {
        PlayerWorld pw = resolvePlayerWorld(player.getWorld());
        if (!hasModifiers(pw)) return false;

        activeWorldByUid.put(pw.getUid().toUpperCase(), player.getWorld());
        JsonObject payload = new JsonObject();
        payload.add("Player", serializePlayer(player));
        payload.addProperty("Command", command);
        JsonArray arr = new JsonArray();
        for (String a : args) arr.add(a);
        payload.add("Args", arr);

        dispatchAsync(pw.getUid(), "Command", payload, player.getWorld());
        return true;
    }

    // ==================== Java Form Inventory Handling ====================

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        OpenJavaForm form = openJavaForms.get(player.getUniqueId());
        if (form == null) return;

        event.setCancelled(true);
        String buttonId = form.slotToButtonId.get(event.getRawSlot());
        if (buttonId == null) return;

        openJavaForms.remove(player.getUniqueId());
        player.closeInventory();
        sendFormResponse(player, form.worldId, form.formId, buttonId, false);
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        OpenJavaForm form = openJavaForms.remove(player.getUniqueId());
        if (form != null) {
            sendFormResponse(player, form.worldId, form.formId, null, true);
        }
    }

    private void sendFormResponse(Player player, String worldId, String formId, String buttonId, boolean closed) {
        if (!isHostRunning()) return;
        JsonObject payload = new JsonObject();
        payload.add("Player", serializePlayer(player));
        payload.addProperty("FormId", formId);
        if (buttonId != null) payload.addProperty("SelectedButtonId", buttonId);
        payload.addProperty("Closed", closed);
        dispatchAsync(worldId, "FormResponse", payload, player.getWorld());
    }

    // ==================== Dispatch & Action Execution ====================

    private boolean dispatchSync(String worldId, String eventType, JsonObject payload, World bukkitWorld) {
        try {
            JsonObject resp = hostClient.dispatchEvent(worldId, eventType, payload).get(800, TimeUnit.MILLISECONDS);
            if (resp != null && resp.has("actions")) {
                executeActions(resp.getAsJsonArray("actions"), bukkitWorld);
            }
            return resp != null && resp.has("cancel") && resp.get("cancel").getAsBoolean();
        } catch (Exception e) {
            return false;
        }
    }

    private void dispatchAsync(String worldId, String eventType, JsonObject payload, World bukkitWorld) {
        hostClient.dispatchEvent(worldId, eventType, payload).whenComplete((resp, err) -> {
            if (err != null) {
                plugin.getLogger().warning("[Modifiers] Async event " + eventType + " failed for " + worldId + ": " + err.getMessage());
                return;
            }
            if (resp != null && resp.has("actions")) {
                Bukkit.getScheduler().runTask(plugin, () -> executeActions(resp.getAsJsonArray("actions"), bukkitWorld));
            }
        });
    }

    private void executeActions(JsonArray actions, World defaultWorld) {
        if (actions == null) return;
        for (JsonElement el : actions) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            String action = obj.has("action") ? obj.get("action").getAsString() : "";
            String worldId = obj.has("worldId") ? obj.get("worldId").getAsString() : "";
            JsonObject params = obj.has("params") && obj.get("params").isJsonObject()
                    ? obj.getAsJsonObject("params") : new JsonObject();

            World world = defaultWorld;
            if (!worldId.isBlank() && plugin.getPlayerWorldManager() != null) {
                PlayerWorld pw = plugin.getPlayerWorldManager().getWorld(worldId);
                if (pw != null) {
                    World overworld = plugin.getPlayerWorldManager().getOverworld(pw);
                    if (overworld != null) world = overworld;
                }
            }

            try {
                executeSingleAction(action, worldId, world, params);
            } catch (Exception e) {
                plugin.getLogger().warning("[Modifiers] Action '" + action + "' failed: " + e.getMessage());
            }
        }
    }

    private void executeSingleAction(String action, String worldId, World world, JsonObject p) {
        switch (action) {
            case "sendMessage" -> {
                Player pl = getPlayer(p);
                if (pl != null) pl.sendMessage(ChatUtil.colorize(getString(p, "message", "")));
            }
            case "broadcastMessage" -> {
                if (world != null) {
                    String msg = ChatUtil.colorize(getString(p, "message", ""));
                    world.getPlayers().forEach(pl -> pl.sendMessage(msg));
                }
            }
            case "sendActionBar" -> {
                Player pl = getPlayer(p);
                if (pl != null) pl.sendActionBar(ChatUtil.component(getString(p, "message", "")));
            }
            case "sendTitle" -> {
                Player pl = getPlayer(p);
                if (pl != null) {
                    pl.showTitle(net.kyori.adventure.title.Title.title(
                            ChatUtil.component(getString(p, "title", "")),
                            ChatUtil.component(getString(p, "subtitle", ""))
                    ));
                }
            }
            case "showForm" -> {
                Player pl = getPlayer(p);
                if (pl != null && p.has("form") && p.get("form").isJsonObject()) {
                    showCrossPlatformForm(pl, worldId, p.getAsJsonObject("form"));
                }
            }
            case "giveItem" -> {
                Player pl = getPlayer(p);
                if (pl != null) {
                    Material mat = matchMaterial(getString(p, "itemType", "minecraft:stone"));
                    int amount = getInt(p, "amount", 1);
                    ItemBuilder ib = new ItemBuilder(mat, amount);
                    String name = getString(p, "displayName", null);
                    if (name != null) ib.name(name);
                    pl.getInventory().addItem(ib.build());
                }
            }
            case "teleport" -> {
                Player pl = getPlayer(p);
                if (pl != null && world != null) {
                    Location loc = new Location(world, getDouble(p, "x", 0), getDouble(p, "y", 64), getDouble(p, "z", 0));
                    if (p.has("yaw") && !p.get("yaw").isJsonNull()) loc.setYaw(p.get("yaw").getAsFloat());
                    if (p.has("pitch") && !p.get("pitch").isJsonNull()) loc.setPitch(p.get("pitch").getAsFloat());
                    pl.teleport(loc);
                }
            }
            case "applyEffect" -> {
                Player pl = getPlayer(p);
                if (pl != null) {
                    PotionEffectType type = PotionEffectType.getByName(getString(p, "effectType", "SPEED").toUpperCase());
                    if (type != null) {
                        pl.addPotionEffect(new PotionEffect(type, getInt(p, "duration", 100), getInt(p, "amplifier", 0)));
                    }
                }
            }
            case "setVelocity" -> {
                Player pl = getPlayer(p);
                if (pl != null) {
                    pl.setVelocity(new Vector(getDouble(p, "vx", 0), getDouble(p, "vy", 0), getDouble(p, "vz", 0)));
                }
            }
            case "playPlayerSound" -> {
                Player pl = getPlayer(p);
                if (pl != null) {
                    pl.playSound(pl.getLocation(), getString(p, "sound", "minecraft:entity.experience_orb.pickup"),
                            (float) getDouble(p, "volume", 1.0), (float) getDouble(p, "pitch", 1.0));
                }
            }
            case "playWorldSound" -> {
                if (world != null) {
                    Location loc = new Location(world, getDouble(p, "x", 0), getDouble(p, "y", 64), getDouble(p, "z", 0));
                    world.playSound(loc, getString(p, "sound", "minecraft:entity.experience_orb.pickup"),
                            (float) getDouble(p, "volume", 1.0), (float) getDouble(p, "pitch", 1.0));
                }
            }
            case "spawnParticle" -> {
                if (world != null) {
                    Location loc = new Location(world, getDouble(p, "x", 0), getDouble(p, "y", 64), getDouble(p, "z", 0));
                    Particle particle = matchParticle(getString(p, "particle", "minecraft:cloud"));
                    world.spawnParticle(particle, loc, getInt(p, "count", 10),
                            getDouble(p, "offsetX", 0.2), getDouble(p, "offsetY", 0.2), getDouble(p, "offsetZ", 0.2), 0.02);
                }
            }
            case "setBlock" -> {
                if (world != null) {
                    Material mat = matchMaterial(getString(p, "blockType", "minecraft:air"));
                    world.getBlockAt(getInt(p, "x", 0), getInt(p, "y", 64), getInt(p, "z", 0)).setType(mat);
                }
            }
            case "breakBlockNaturally" -> {
                if (world != null) {
                    int x = getInt(p, "x", 0), y = getInt(p, "y", 64), z = getInt(p, "z", 0);
                    String key = world.getName() + ":" + x + "," + y + "," + z;
                    activeBreakGuard.add(key);
                    try {
                        Block b = world.getBlockAt(x, y, z);
                        String toolName = getString(p, "toolItem", null);
                        if (toolName != null && !toolName.equals("minecraft:air")) {
                            b.breakNaturally(new ItemStack(matchMaterial(toolName)));
                        } else {
                            b.breakNaturally();
                        }
                    } finally {
                        activeBreakGuard.remove(key);
                    }
                }
            }
            case "spawnEntity" -> {
                if (world != null) {
                    Location loc = new Location(world, getDouble(p, "x", 0), getDouble(p, "y", 64), getDouble(p, "z", 0));
                    String raw = getString(p, "entityType", "minecraft:pig").replace("minecraft:", "").toUpperCase();
                    try {
                        world.spawnEntity(loc, EntityType.valueOf(raw));
                    } catch (IllegalArgumentException ignored) {}
                }
            }
            case "dropItem" -> {
                if (world != null) {
                    Location loc = new Location(world, getDouble(p, "x", 0), getDouble(p, "y", 64), getDouble(p, "z", 0));
                    world.dropItemNaturally(loc, new ItemStack(matchMaterial(getString(p, "itemType", "minecraft:stone")), getInt(p, "amount", 1)));
                }
            }
            case "strikeLightning" -> {
                if (world != null) {
                    Location loc = new Location(world, getDouble(p, "x", 0), getDouble(p, "y", 64), getDouble(p, "z", 0));
                    if (p.has("effectOnly") && p.get("effectOnly").getAsBoolean()) {
                        world.strikeLightningEffect(loc);
                    } else {
                        world.strikeLightning(loc);
                    }
                }
            }
            case "createExplosion" -> {
                if (world != null) {
                    Location loc = new Location(world, getDouble(p, "x", 0), getDouble(p, "y", 64), getDouble(p, "z", 0));
                    world.createExplosion(loc, (float) getDouble(p, "power", 2.0),
                            p.has("setFire") && p.get("setFire").getAsBoolean(),
                            !p.has("breakBlocks") || p.get("breakBlocks").getAsBoolean());
                }
            }
            case "setTime" -> {
                if (world != null) world.setTime(p.get("time").getAsLong());
            }
            case "setGameMode" -> {
                Player pl = getPlayer(p);
                if (pl != null) {
                    try {
                        pl.setGameMode(GameMode.valueOf(getString(p, "gameMode", "SURVIVAL").toUpperCase()));
                    } catch (IllegalArgumentException ignored) {}
                }
            }
        }
    }

    private void showCrossPlatformForm(Player player, String worldId, JsonObject formObj) {
        String formId = getString(formObj, "FormId", UUID.randomUUID().toString());
        String title = getString(formObj, "Title", "Modifier Menu");
        String content = getString(formObj, "Content", "");
        JsonArray buttons = formObj.has("Buttons") && formObj.get("Buttons").isJsonArray()
                ? formObj.getAsJsonArray("Buttons") : new JsonArray();

        if (plugin.getBedrockManager() != null && plugin.getBedrockManager().isBedrock(player)) {
            FloodgatePlayer fg = FloodgateApi.getInstance().getPlayer(player.getUniqueId());
            if (fg != null) {
                List<String> btnIds = new ArrayList<>();
                SimpleForm.Builder builder = SimpleForm.builder()
                        .title(title)
                        .content(content);

                for (JsonElement el : buttons) {
                    JsonObject b = el.getAsJsonObject();
                    String bId = getString(b, "Id", "");
                    String bText = getString(b, "Text", bId);
                    btnIds.add(bId);
                    builder.button(bText);
                }

                builder.validResultHandler(resp -> {
                    int idx = resp.clickedButtonId();
                    String clickedId = (idx >= 0 && idx < btnIds.size()) ? btnIds.get(idx) : null;
                    sendFormResponse(player, worldId, formId, clickedId, false);
                });
                builder.closedOrInvalidResultHandler(() ->
                        sendFormResponse(player, worldId, formId, null, true));

                fg.sendForm(builder.build());
                return;
            }
        }

        // Java Edition: Chest Inventory GUI
        Inventory inv = Bukkit.createInventory(null, 27, ChatUtil.component("§8» §6§l" + title));
        ItemStack filler = new ItemBuilder(Material.GRAY_STAINED_GLASS_PANE).name(" ").build();
        for (int i = 0; i < 27; i++) inv.setItem(i, filler);

        OpenJavaForm openForm = new OpenJavaForm(worldId, formId);
        int slot = 10;
        for (JsonElement el : buttons) {
            if (slot > 16) break;
            JsonObject b = el.getAsJsonObject();
            String bId = getString(b, "Id", "");
            String bText = getString(b, "Text", bId);
            String matName = getString(b, "IconMaterial", "minecraft:paper");

            List<String> lore = new ArrayList<>();
            if (b.has("Lore") && b.get("Lore").isJsonArray()) {
                for (JsonElement l : b.getAsJsonArray("Lore")) {
                    lore.add("§7" + l.getAsString());
                }
            }
            lore.add("");
            lore.add("§e▶ Klik om te selecteren");

            inv.setItem(slot, new ItemBuilder(matchMaterial(matName)).name("§a§l" + bText).lore(lore).build());
            openForm.slotToButtonId.put(slot, bId);
            slot++;
        }

        openJavaForms.put(player.getUniqueId(), openForm);
        player.openInventory(inv);
    }

    // ==================== Serialization & Helpers ====================

    private JsonObject serializePlayer(Player p) {
        JsonObject obj = new JsonObject();
        obj.addProperty("Uuid", p.getUniqueId().toString());
        obj.addProperty("Name", p.getName());
        boolean isBedrock = plugin.getBedrockManager() != null && plugin.getBedrockManager().isBedrock(p);
        obj.addProperty("IsBedrock", isBedrock);

        JsonObject loc = new JsonObject();
        loc.addProperty("World", p.getWorld().getName());
        loc.addProperty("X", p.getLocation().getX());
        loc.addProperty("Y", p.getLocation().getY());
        loc.addProperty("Z", p.getLocation().getZ());
        loc.addProperty("Yaw", p.getLocation().getYaw());
        loc.addProperty("Pitch", p.getLocation().getPitch());
        obj.add("Location", loc);

        obj.addProperty("Health", p.getHealth());
        obj.addProperty("FoodLevel", p.getFoodLevel());
        obj.addProperty("GameMode", p.getGameMode().name());
        obj.addProperty("IsSneaking", p.isSneaking());
        ItemStack hand = p.getInventory().getItemInMainHand();
        obj.addProperty("HeldItem", "minecraft:" + hand.getType().name().toLowerCase());
        return obj;
    }

    private JsonObject serializeBlockPos(String worldId, Block b) {
        JsonObject obj = new JsonObject();
        obj.addProperty("World", worldId);
        obj.addProperty("X", b.getX());
        obj.addProperty("Y", b.getY());
        obj.addProperty("Z", b.getZ());
        return obj;
    }

    private Player getPlayer(JsonObject p) {
        String uuidStr = getString(p, "playerUuid", null);
        if (uuidStr == null) return null;
        try {
            return Bukkit.getPlayer(UUID.fromString(uuidStr));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String getString(JsonObject obj, String key, String def) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString() : def;
    }

    private static int getInt(JsonObject obj, String key, int def) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsInt() : def;
    }

    private static double getDouble(JsonObject obj, String key, double def) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsDouble() : def;
    }

    private static Material matchMaterial(String id) {
        if (id == null) return Material.STONE;
        String clean = id.replace("minecraft:", "").toUpperCase();
        Material m = Material.matchMaterial(clean);
        return m != null ? m : Material.PAPER;
    }

    private static Particle matchParticle(String id) {
        if (id == null) return Particle.CLOUD;
        String clean = id.replace("minecraft:", "").toUpperCase();
        try {
            return Particle.valueOf(clean);
        } catch (IllegalArgumentException e) {
            return Particle.CLOUD;
        }
    }
}
