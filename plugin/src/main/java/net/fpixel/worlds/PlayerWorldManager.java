package net.fpixel.worlds;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fpixel.FPixelPlugin;
import net.fpixel.core.rank.Rank;
import net.fpixel.core.util.ChatUtil;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.lang.reflect.Type;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class PlayerWorldManager implements Listener {
    private final FPixelPlugin plugin;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final File worldsFile;
    private final File dataDir;
    private final File worldsContainerDir;
    private final Map<String, PlayerWorld> worlds = new ConcurrentHashMap<>();
    private final Map<UUID, String> currentWorldSession = new ConcurrentHashMap<>();

    public static final String MIGRATED_SMP_UID = "SMP01";

    public PlayerWorldManager(FPixelPlugin plugin) {
        this.plugin = plugin;
        this.worldsFile = new File(plugin.getDataFolder(), "player_worlds.json");
        this.dataDir = new File(plugin.getDataFolder(), "player_worlds_data");
        this.dataDir.mkdirs();

        // Dedicated directory for git-backed player worlds
        File serverDir = plugin.getServer().getWorldContainer();
        this.worldsContainerDir = new File(serverDir, "player_worlds");
        if (!worldsContainerDir.exists()) {
            worldsContainerDir.mkdirs();
        }

        initGitRepo();
        loadWorlds();
        migrateOriginWorld();
        startAutoSaveTask();
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    private void initGitRepo() {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                File gitDir = new File(worldsContainerDir, ".git");
                if (!gitDir.exists()) {
                    runGitCommand(worldsContainerDir, "init", "-b", "world_backups");
                    runGitCommand(worldsContainerDir, "config", "user.name", "FPixel Backups");
                    runGitCommand(worldsContainerDir, "config", "user.email", "backups@fpixel.nl");
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Could not initialize git in player_worlds: " + e.getMessage());
            }
        });
    }

    private void runGitCommand(File workingDir, String... cmd) throws IOException, InterruptedException {
        List<String> fullCmd = new ArrayList<>();
        fullCmd.add("git");
        fullCmd.addAll(Arrays.asList(cmd));
        Process p = new ProcessBuilder(fullCmd).directory(workingDir).start();
        p.waitFor();
    }

    public synchronized void loadWorlds() {
        if (worldsFile.exists()) {
            try (FileReader reader = new FileReader(worldsFile)) {
                Type type = new TypeToken<Map<String, PlayerWorld>>() {}.getType();
                Map<String, PlayerWorld> loaded = gson.fromJson(reader, type);
                if (loaded != null) {
                    worlds.clear();
                    worlds.putAll(loaded);
                }
            } catch (Exception e) {
                plugin.getLogger().severe("Failed to load player_worlds.json: " + e.getMessage());
            }
        }

        // Auto-discover any world folders in server/player_worlds/
        File playerWorldsDir = new File(plugin.getServer().getWorldContainer(), "player_worlds");
        if (playerWorldsDir.exists() && playerWorldsDir.isDirectory()) {
            File[] dirs = playerWorldsDir.listFiles(File::isDirectory);
            if (dirs != null) {
                boolean discovered = false;
                for (File d : dirs) {
                    String dName = d.getName();
                    if (!dName.endsWith("_nether") && !dName.endsWith("_the_end") && !worlds.containsKey(dName.toUpperCase())) {
                        String uid = dName.toUpperCase();
                        boolean isCreative = uid.toLowerCase().contains("creative") || dName.toLowerCase().contains("creative");
                        PlayerWorld pw = new PlayerWorld(
                                uid,
                                isCreative ? "Creative wereld" : "Speler Wereld (" + uid + ")",
                                null,
                                "Jay_V0",
                                0L,
                                true,
                                isCreative ? "CREATIVE" : "SURVIVAL",
                                false
                        );
                        worlds.put(uid, pw);
                        discovered = true;
                        plugin.getLogger().info("Auto-discovered existing player world from disk: " + uid);
                    }
                }
                if (discovered) {
                    saveWorlds();
                }
            }
        }
    }

    public synchronized void saveWorlds() {
        try {
            if (!worldsFile.getParentFile().exists()) worldsFile.getParentFile().mkdirs();
            try (FileWriter writer = new FileWriter(worldsFile)) {
                gson.toJson(worlds, writer);
            }
        } catch (Exception e) {
            plugin.getLogger().severe("Failed to save player_worlds.json: " + e.getMessage());
        }
    }

    /**
     * One-time migration of legacy ORIGIN1 / primary SMP into a standard shared PlayerWorld
     * with a new UID (SMP01), owned by Jay_V0, cheats enabled, and shared with initial members.
     */
    public synchronized void migrateOriginWorld() {
        boolean changed = false;

        // Remove legacy ORIGIN1 or any primarySmp flag entries
        PlayerWorld legacy = worlds.remove("ORIGIN1");
        if (legacy != null) {
            changed = true;
        }
        for (PlayerWorld pw : worlds.values()) {
            if (pw.isPrimarySmp()) {
                pw.setPrimarySmp(false);
                changed = true;
            }
        }

        File serverDir = plugin.getServer().getWorldContainer();
        File legacySurvivalDir = new File(serverDir, "survival");
        File targetWorldDir = new File(worldsContainerDir, MIGRATED_SMP_UID);

        boolean hasOriginData = legacy != null || legacySurvivalDir.exists() || targetWorldDir.exists();
        if (hasOriginData && !worlds.containsKey(MIGRATED_SMP_UID)) {
            migrateWorldDirectory(legacySurvivalDir, targetWorldDir);
            migrateDimensionDirectory(serverDir, "survival_nether", "world_nether", new File(worldsContainerDir, MIGRATED_SMP_UID + "_nether"));
            migrateDimensionDirectory(serverDir, "survival_the_end", "world_the_end", new File(worldsContainerDir, MIGRATED_SMP_UID + "_the_end"));
            migratePlayerDataFiles();

            PlayerWorld smp = new PlayerWorld(
                    MIGRATED_SMP_UID,
                    "Survival SMP (Origineel)",
                    null,
                    "Jay_V0",
                    0L,
                    true,
                    "SURVIVAL",
                    "NORMAL",
                    false
            );
            smp.setPublicWorld(false);
            smp.setInitialized(true);
            smp.getSharedPlayers().put("smileygaming27", true);
            smp.getSharedPlayers().put("minieheks", true);
            smp.getSharedPlayers().put("amigapower2018", true);
            worlds.put(MIGRATED_SMP_UID, smp);
            changed = true;
            plugin.getLogger().info("Migrated ORIGIN1 to standard PlayerWorld " + MIGRATED_SMP_UID + " (Owner: Jay_V0, cheats: true, shared with SmileyGaming27, .minieheks, Amigapower2018).");
        }

        if (changed) {
            saveWorlds();
        }
    }

    private void migrateWorldDirectory(File source, File target) {
        if (source == null || !source.exists() || !source.isDirectory() || target.exists()) {
            return;
        }
        try {
            copyDirectory(source.toPath(), target.toPath());
            plugin.getLogger().info("Copied legacy world folder " + source.getName() + " -> player_worlds/" + target.getName());
        } catch (IOException e) {
            plugin.getLogger().warning("Could not copy legacy world folder " + source.getName() + ": " + e.getMessage());
        }
    }

    private void migrateDimensionDirectory(File serverDir, String primaryName, String fallbackName, File target) {
        if (target.exists()) return;
        File src = new File(serverDir, primaryName);
        if (!src.exists()) {
            src = new File(serverDir, fallbackName);
        }
        if (src.exists() && src.isDirectory()) {
            migrateWorldDirectory(src, target);
        }
    }

    private void migratePlayerDataFiles() {
        File legacyDataDir = new File(plugin.getDataFolder(), "survival_data");
        if (!legacyDataDir.exists() || !legacyDataDir.isDirectory()) return;
        File targetDataDir = new File(dataDir, MIGRATED_SMP_UID);
        targetDataDir.mkdirs();
        File[] files = legacyDataDir.listFiles((dir, name) -> name.endsWith(".yml"));
        if (files == null) return;
        for (File f : files) {
            File dest = new File(targetDataDir, f.getName());
            if (!dest.exists()) {
                try {
                    java.nio.file.Files.copy(f.toPath(), dest.toPath());
                } catch (IOException e) {
                    plugin.getLogger().warning("Could not migrate player data " + f.getName() + ": " + e.getMessage());
                }
            }
        }
    }

    private void copyDirectory(java.nio.file.Path source, java.nio.file.Path target) throws IOException {
        java.nio.file.Files.walk(source).forEach(srcPath -> {
            try {
                java.nio.file.Path rel = source.relativize(srcPath);
                if (rel.toString().equals("session.lock") || rel.toString().endsWith("/session.lock")) return;
                java.nio.file.Path destPath = target.resolve(rel);
                if (java.nio.file.Files.isDirectory(srcPath)) {
                    java.nio.file.Files.createDirectories(destPath);
                } else {
                    java.nio.file.Files.copy(srcPath, destPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
    }

    public Collection<PlayerWorld> getAllWorlds() {
        return Collections.unmodifiableCollection(worlds.values());
    }

    public PlayerWorld getWorld(String uid) {
        if (uid == null) return null;
        return worlds.get(uid.toUpperCase());
    }

    public List<PlayerWorld> getAccessibleWorlds(Player player) {
        List<PlayerWorld> list = new ArrayList<>();
        for (PlayerWorld pw : worlds.values()) {
            if (pw.canAccess(player)) {
                list.add(pw);
            }
        }
        return list;
    }

    public int getMaxWorldsForRank(Rank rank) {
        if (rank == null) return 1;
        return switch (rank) {
            case OWNER, ADMIN -> Integer.MAX_VALUE;
            case MODERATOR -> 5;
            case DONOR -> 3;
            case MEMBER -> 1;
        };
    }

    public int getOwnedWorldCount(String playerName) {
        if (playerName == null) return 0;
        int count = 0;
        String clean = playerName.toLowerCase().startsWith(".") ? playerName.toLowerCase().substring(1) : playerName.toLowerCase();
        for (PlayerWorld pw : worlds.values()) {
            if (pw.isPrimarySmp()) continue; // Do not count root SMP towards limit
            if (pw.getCreatorName() != null) {
                String c = pw.getCreatorName().toLowerCase();
                String cClean = c.startsWith(".") ? c.substring(1) : c;
                if (c.equals(playerName.toLowerCase()) || cClean.equals(clean)) {
                    count++;
                }
            }
        }
        return count;
    }

    public synchronized PlayerWorld createWorld(String uid, String name, String creatorName, UUID creatorUuid, long seed, boolean cheats) {
        return createWorld(uid, name, creatorName, creatorUuid, seed, cheats, "SURVIVAL", "NORMAL");
    }

    public synchronized PlayerWorld createWorld(String uid, String name, String creatorName, UUID creatorUuid, long seed, boolean cheats, String defaultGameMode) {
        return createWorld(uid, name, creatorName, creatorUuid, seed, cheats, defaultGameMode, "NORMAL");
    }

    public synchronized PlayerWorld createWorld(String uid, String name, String creatorName, UUID creatorUuid, long seed, boolean cheats, String defaultGameMode, String generatorType) {
        if (uid == null) {
            uid = generateUid();
        } else {
            uid = uid.toUpperCase().trim();
        }
        if (defaultGameMode == null || defaultGameMode.isBlank()) {
            defaultGameMode = "SURVIVAL";
        }
        defaultGameMode = defaultGameMode.toUpperCase().trim();
        if (generatorType == null || generatorType.isBlank()) {
            generatorType = "NORMAL";
        }
        generatorType = generatorType.toUpperCase().trim();

        PlayerWorld pw = new PlayerWorld(uid, name, creatorUuid, creatorName, seed, cheats, defaultGameMode, generatorType, false);
        worlds.put(uid, pw);
        saveWorlds();

        // Ensure directories and load world
        loadDimensions(pw);
        return pw;
    }

    public synchronized boolean deleteWorld(String uid) {
        PlayerWorld pw = getWorld(uid);
        if (pw == null || pw.isPrimarySmp()) return false;

        // Teleport any players inside to lobby
        unloadDimensions(pw, true);
        worlds.remove(uid.toUpperCase());
        saveWorlds();
        return true;
    }

    public String generateUid() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        Random r = new Random();
        for (int i = 0; i < 1000; i++) {
            StringBuilder sb = new StringBuilder();
            for (int c = 0; c < 7; c++) {
                sb.append(chars.charAt(r.nextInt(chars.length())));
            }
            String uid = sb.toString();
            if (!worlds.containsKey(uid)) {
                return uid;
            }
        }
        return "W" + System.currentTimeMillis() % 1000000;
    }

    public World getOverworld(PlayerWorld pw) {
        String path = "player_worlds/" + pw.getUid();
        World w = Bukkit.getWorld(path);
        boolean isNew = !pw.isInitialized();

        if (w == null) {
            WorldCreator wc = new WorldCreator(path)
                    .environment(World.Environment.NORMAL);
            if ("SKYBLOCK".equalsIgnoreCase(pw.getGeneratorType()) || "ONEBLOCK".equalsIgnoreCase(pw.getGeneratorType())) {
                wc.generator(new net.fpixel.core.map.VoidChunkGenerator());
            } else {
                wc.seed(pw.getSeed() != 0 ? pw.getSeed() : new Random().nextLong());
            }
            w = wc.createWorld();
        }
        if (w != null) {
            w.setPVP(true);
            if ("HARDCORE".equalsIgnoreCase(pw.getDefaultGameMode())) {
                w.setDifficulty(Difficulty.HARD);
            } else if (!"CREATIVE".equalsIgnoreCase(pw.getDefaultGameMode())) {
                w.setDifficulty(Difficulty.NORMAL);
            }
            configureWorldSpawnRules(pw, w);

            if (isNew) {
                initializeSpecialWorld(pw, w);
                pw.setInitialized(true);
                saveWorlds();
            }
        }
        return w;
    }

    public void populateSkyblockChest(World w) {
        if (w == null) return;
        if (!w.isChunkLoaded(0, 0)) {
            w.getChunkAt(0, 0).load(true);
        }
        org.bukkit.block.Block chestBlock = w.getBlockAt(1, 66, 4);
        chestBlock.setType(Material.CHEST, true);
        if (chestBlock.getState() instanceof org.bukkit.block.Chest chest) {
            org.bukkit.inventory.Inventory inv = chest.getInventory();
            if (inv.isEmpty()) {
                inv.setItem(0, new ItemStack(Material.ICE, 2));
                inv.setItem(1, new ItemStack(Material.LAVA_BUCKET, 1));
                inv.setItem(2, new ItemStack(Material.BONE_MEAL, 2));
                inv.setItem(3, new ItemStack(Material.SUGAR_CANE, 1));
                inv.setItem(4, new ItemStack(Material.CACTUS, 1));
                inv.setItem(5, new ItemStack(Material.RED_MUSHROOM, 1));
                inv.setItem(6, new ItemStack(Material.BROWN_MUSHROOM, 1));
                inv.setItem(7, new ItemStack(Material.BREAD, 8));
                inv.setItem(8, new ItemStack(Material.PUMPKIN_SEEDS, 1));
                inv.setItem(9, new ItemStack(Material.MELON_SLICE, 1));
                inv.setItem(10, new ItemStack(Material.OAK_SAPLING, 1));
                inv.setItem(11, new ItemStack(Material.TURTLE_EGG, 1));
                chest.update(true, true);
            }
        }
    }

    private void initializeSpecialWorld(PlayerWorld pw, World w) {
        if ("SKYBLOCK".equalsIgnoreCase(pw.getGeneratorType())) {
            // Build classic Skyblock Island at 0, 65, 0
            for (int x = -10; x <= 10; x++) {
                for (int z = -10; z <= 10; z++) {
                    for (int y = 55; y <= 85; y++) {
                        w.getBlockAt(x, y, z).setType(Material.AIR, false);
                    }
                }
            }

            // Bedrock anchor
            w.getBlockAt(0, 62, 0).setType(Material.BEDROCK, false);

            // Dirt layers (3x3)
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    w.getBlockAt(dx, 63, dz).setType(Material.DIRT, false);
                    w.getBlockAt(dx, 64, dz).setType(Material.DIRT, false);
                    w.getBlockAt(dx, 65, dz).setType(Material.GRASS_BLOCK, false);
                }
            }
            // L-extension (classic Skyblock shape: 3 blocks long)
            for (int ez = 2; ez <= 4; ez++) {
                w.getBlockAt(1, 63, ez).setType(Material.DIRT, false);
                w.getBlockAt(1, 64, ez).setType(Material.DIRT, false);
                w.getBlockAt(1, 65, ez).setType(Material.GRASS_BLOCK, false);
            }

            // Oak tree on the short side
            w.getBlockAt(-1, 66, -1).setType(Material.OAK_SAPLING, false);
            for (int ty = 66; ty <= 70; ty++) {
                w.getBlockAt(-1, ty, -1).setType(Material.OAK_LOG, false);
            }
            for (int lx = -3; lx <= 1; lx++) {
                for (int lz = -3; lz <= 1; lz++) {
                    for (int ly = 69; ly <= 70; ly++) {
                        if (w.getBlockAt(lx, ly, lz).getType() == Material.AIR) {
                            w.getBlockAt(lx, ly, lz).setType(Material.OAK_LEAVES, false);
                        }
                    }
                }
            }
            w.getBlockAt(-1, 71, -1).setType(Material.OAK_LEAVES, false);
            w.getBlockAt(0, 71, -1).setType(Material.OAK_LEAVES, false);
            w.getBlockAt(-2, 71, -1).setType(Material.OAK_LEAVES, false);
            w.getBlockAt(-1, 71, 0).setType(Material.OAK_LEAVES, false);
            w.getBlockAt(-1, 71, -2).setType(Material.OAK_LEAVES, false);

            // Starter Chest at (1, 66, 4)
            populateSkyblockChest(w);
            Bukkit.getScheduler().runTask(plugin, () -> populateSkyblockChest(w));

            w.setSpawnLocation(new Location(w, 0.5, 66.0, 0.5));
        } else if ("ONEBLOCK".equalsIgnoreCase(pw.getGeneratorType())) {
            // Build OneBlock base at 0, 64, 0
            for (int x = -5; x <= 5; x++) {
                for (int z = -5; z <= 5; z++) {
                    for (int y = 50; y <= 75; y++) {
                        w.getBlockAt(x, y, z).setType(Material.AIR, false);
                    }
                }
            }
            // No bedrock underneath per user request: floating OneBlock
            w.getBlockAt(0, 63, 0).setType(Material.AIR, false);
            w.getBlockAt(0, 64, 0).setType(Material.GRASS_BLOCK, false);
            w.setSpawnLocation(new Location(w, 0.5, 65.0, 0.5));
        }
    }

    public World getNether(PlayerWorld pw) {
        if (pw.isPrimarySmp()) {
            World w = Bukkit.getWorld("world_nether");
            World res = w != null ? w : Bukkit.getWorld("the_nether");
            if (res != null) res.setPVP(true);
            return res;
        }
        String path = "player_worlds/" + pw.getUid() + "_nether";
        World w = Bukkit.getWorld(path);
        if (w == null) {
            w = new WorldCreator(path)
                    .environment(World.Environment.NETHER)
                    .createWorld();
        }
        if (w != null) {
            w.setPVP(true);
            w.setDifficulty(Difficulty.NORMAL);
            configureWorldSpawnRules(pw, w);
        }
        return w;
    }

    public World getEnd(PlayerWorld pw) {
        if (pw.isPrimarySmp()) {
            World w = Bukkit.getWorld("world_the_end");
            World res = w != null ? w : Bukkit.getWorld("the_end");
            if (res != null) res.setPVP(true);
            return res;
        }
        String path = "player_worlds/" + pw.getUid() + "_the_end";
        World w = Bukkit.getWorld(path);
        if (w == null) {
            w = new WorldCreator(path)
                    .environment(World.Environment.THE_END)
                    .createWorld();
        }
        if (w != null) {
            w.setPVP(true);
            w.setDifficulty(Difficulty.NORMAL);
            configureWorldSpawnRules(pw, w);
        }
        return w;
    }

    private void configureWorldSpawnRules(PlayerWorld pw, World w) {
        if (pw == null || w == null) return;
        String gm = pw.getDefaultGameMode();
        if ("SURVIVAL".equalsIgnoreCase(gm) || "HARDCORE".equalsIgnoreCase(gm)) {
            w.setGameRule(GameRule.DO_MOB_SPAWNING, true);
            w.setSpawnFlags(w.getDifficulty() != Difficulty.PEACEFUL, true);
        }
    }

    public void loadDimensions(PlayerWorld pw) {
        getOverworld(pw);
        getNether(pw);
        getEnd(pw);
    }

    public void unloadDimensions(PlayerWorld pw, boolean teleportPlayers) {
        if (pw.isPrimarySmp()) return;

        World overworld = Bukkit.getWorld("player_worlds/" + pw.getUid());
        World nether = Bukkit.getWorld("player_worlds/" + pw.getUid() + "_nether");
        World end = Bukkit.getWorld("player_worlds/" + pw.getUid() + "_the_end");

        Location lobbySpawn = plugin.getLobbyManager().getSpawnLocation();

        for (World w : Arrays.asList(overworld, nether, end)) {
            if (w != null) {
                if (teleportPlayers) {
                    for (Player p : w.getPlayers()) {
                        savePlayerState(p, pw.getUid());
                        p.teleport(lobbySpawn);
                        ChatUtil.sendMessage(p, "§e[Wereld] §6De wereld is ontladen. Je bent teruggestuurd naar de Hub.");
                    }
                }
                Bukkit.unloadWorld(w, true);
            }
        }
    }

    public boolean teleportPlayerToWorld(Player player, String uid) {
        PlayerWorld pw = getWorld(uid);
        if (pw == null) {
            ChatUtil.sendMessage(player, "§cWereld niet gevonden: " + uid);
            return false;
        }

        if (!pw.canAccess(player) && !player.hasPermission("fpixel.admin") && !player.isOp()) {
            ChatUtil.sendMessage(player, "§cJe hebt geen toegang tot wereld §f" + pw.getName() + " §7(" + pw.getUid() + ")§c!");
            return false;
        }

        // Save previous world state if needed
        String oldUid = currentWorldSession.get(player.getUniqueId());
        if (oldUid != null && !oldUid.equalsIgnoreCase(uid)) {
            savePlayerState(player, oldUid);
        }

        World targetWorld = getOverworld(pw);
        if (targetWorld == null) {
            ChatUtil.sendMessage(player, "§cKon wereld niet inladen. Probeer opnieuw.");
            return false;
        }

        Location spawn = targetWorld.getSpawnLocation();
        player.teleport(new Location(targetWorld, spawn.getBlockX() + 0.5, spawn.getY(), spawn.getBlockZ() + 0.5, spawn.getYaw(), spawn.getPitch()));

        currentWorldSession.put(player.getUniqueId(), pw.getUid());
        loadPlayerState(player, pw.getUid());
        plugin.getScoreboardManager().remove(player);

        ChatUtil.sendMessage(player, "§a§l[Wereld] §eWelkom in §f" + pw.getName() + "§e! (Eigenaar: §b" + pw.getCreatorName() + "§e)");
        if (pw.isCheatsEnabled()) {
            boolean canCheat = pw.canCheat(player);
            ChatUtil.sendMessage(player, canCheat ?
                    "§d[Cheats] §aCheats zijn INGESCHAKELD voor jou (/gamemode, /weather, /tp, /give, /time)." :
                    "§d[Cheats] §7Cheats zijn ingeschakeld op deze wereld, maar niet voor jouw account.");
        }
        return true;
    }

    public void openPlayerWorldsMenu(Player player) {
        new net.fpixel.worlds.menus.PlayerWorldsMenu(plugin, this, player).open();
    }

    public void clearSession(Player player) {
        if (player == null) return;
        String oldUid = currentWorldSession.remove(player.getUniqueId());
        if (oldUid != null) {
            savePlayerState(player, oldUid);
        }
    }

    // -------------------------------------------------------------
    // PER-WORLD INVENTORY & STATE PERSISTENCE
    // -------------------------------------------------------------
    public void savePlayerState(Player player, String worldUid) {
        if (player == null || worldUid == null) return;

        try {
            File dir = new File(dataDir, worldUid.toUpperCase());
            dir.mkdirs();
            File file = new File(dir, player.getUniqueId() + ".yml");
            YamlConfiguration cfg = new YamlConfiguration();

            // Strip lobby items before saving to prevent corruption
            ItemStack[] inv = player.getInventory().getContents();
            for (int i = 0; i < inv.length; i++) {
                if (net.fpixel.survival.SurvivalProfileManager.isLobbyItem(inv[i])) {
                    inv[i] = null;
                }
            }
            cfg.set("inventory", inv);

            ItemStack[] armor = player.getInventory().getArmorContents();
            for (int i = 0; i < armor.length; i++) {
                if (net.fpixel.survival.SurvivalProfileManager.isLobbyItem(armor[i])) {
                    armor[i] = null;
                }
            }
            cfg.set("armor", armor);

            ItemStack offhand = player.getInventory().getItemInOffHand();
            if (net.fpixel.survival.SurvivalProfileManager.isLobbyItem(offhand)) {
                offhand = null;
            }
            cfg.set("offhand", offhand);

            cfg.set("enderchest", player.getEnderChest().getContents());
            cfg.set("exp", player.getExp());
            cfg.set("level", player.getLevel());
            cfg.set("health", player.getHealth());
            cfg.set("food", player.getFoodLevel());
            cfg.set("saturation", player.getSaturation());
            cfg.set("gamemode", player.getGameMode().name());

            cfg.save(file);
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to save player state for " + player.getName() + " in " + worldUid + ": " + e.getMessage());
        }
    }

    public void loadPlayerState(Player player, String worldUid) {
        if (player == null || worldUid == null) return;
        PlayerWorld pw = getWorld(worldUid);

        File file = new File(new File(dataDir, worldUid.toUpperCase()), player.getUniqueId() + ".yml");
        if (!file.exists()) {
            // First time in this world: clear inventory to prevent cheat leaks from other worlds/lobby
            player.getInventory().clear();
            player.getInventory().setArmorContents(new ItemStack[4]);
            player.getInventory().setItemInOffHand(null);
            player.getEnderChest().clear();
            player.setExp(0);
            player.setLevel(0);
            player.setHealth(20.0);
            player.setFoodLevel(20);
            GameMode initialGm = GameMode.SURVIVAL;
            if (pw != null && pw.canCheat(player) &&
                    (pw.getName().toLowerCase().contains("creative") || "CREATIVE".equalsIgnoreCase(pw.getDefaultGameMode()))) {
                initialGm = GameMode.CREATIVE;
            }
            player.setGameMode(initialGm);
            plugin.getScoreboardManager().remove(player);
            return;
        }

        try {
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
            List<?> inv = cfg.getList("inventory");
            if (inv != null) {
                ItemStack[] items = inv.toArray(new ItemStack[0]);
                for (int i = 0; i < items.length; i++) {
                    if (net.fpixel.survival.SurvivalProfileManager.isLobbyItem(items[i])) {
                        items[i] = null;
                    }
                }
                player.getInventory().setContents(items);
            }
            List<?> armor = cfg.getList("armor");
            if (armor != null) {
                ItemStack[] aItems = armor.toArray(new ItemStack[0]);
                for (int i = 0; i < aItems.length; i++) {
                    if (net.fpixel.survival.SurvivalProfileManager.isLobbyItem(aItems[i])) {
                        aItems[i] = null;
                    }
                }
                player.getInventory().setArmorContents(aItems);
            }
            ItemStack offhand = cfg.getItemStack("offhand");
            if (offhand != null && !net.fpixel.survival.SurvivalProfileManager.isLobbyItem(offhand)) {
                player.getInventory().setItemInOffHand(offhand);
            }
            List<?> ec = cfg.getList("enderchest");
            if (ec != null) {
                player.getEnderChest().setContents(ec.toArray(new ItemStack[0]));
            }
            player.setExp((float) cfg.getDouble("exp", 0.0));
            player.setLevel(cfg.getInt("level", 0));
            double health = cfg.getDouble("health", 20.0);
            if (health > 0 && health <= 20) player.setHealth(health);
            player.setFoodLevel(cfg.getInt("food", 20));
            player.setSaturation((float) cfg.getDouble("saturation", 5.0));

            String gmStr = cfg.getString("gamemode", null);
            GameMode targetGm = GameMode.SURVIVAL;
            if (gmStr != null) {
                try {
                    targetGm = GameMode.valueOf(gmStr);
                } catch (Exception ignored) {}
            } else if (pw != null && pw.canCheat(player) &&
                    (pw.getName().toLowerCase().contains("creative") || "CREATIVE".equalsIgnoreCase(pw.getDefaultGameMode()))) {
                targetGm = GameMode.CREATIVE;
            }
            player.setGameMode(targetGm);
            plugin.getScoreboardManager().remove(player);
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to load player state for " + player.getName() + " in " + worldUid + ": " + e.getMessage());
        }
    }

    // -------------------------------------------------------------
    // SCOPED CHEATS & EVENT LISTENERS
    // -------------------------------------------------------------
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        String msg = event.getMessage().toLowerCase();
        String[] parts = msg.split(" ");
        String baseCmd = parts[0].replace("/", "");

        Set<String> cheatCmds = Set.of("gamemode", "gm", "weather", "tp", "teleport", "give", "time");
        if (!cheatCmds.contains(baseCmd)) {
            return;
        }

        Player player = event.getPlayer();
        if (player.hasPermission("fpixel.admin") || player.isOp()) {
            return; // Admins always allowed
        }

        PlayerWorld pw = getWorldForLocation(player.getLocation());
        if (pw == null || !pw.canCheat(player)) {
            event.setCancelled(true);
            ChatUtil.sendMessage(player, "§c[Cheats] Cheats zijn niet toegestaan in deze wereld voor jouw account.");
        }
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        String fromWorldName = event.getFrom().getName();
        String toWorldName = player.getWorld().getName();

        PlayerWorld fromPw = getWorldFromWorldName(fromWorldName);
        PlayerWorld toPw = getWorldFromWorldName(toWorldName);

        // If intra-world dimension change (e.g. overworld <-> nether in same realm), keep state intact
        if (fromPw != null && toPw != null && fromPw.getUid().equalsIgnoreCase(toPw.getUid())) {
            plugin.getScoreboardManager().remove(player);
            return;
        }

        // If leaving a player world, save that player's realm state
        if (fromPw != null) {
            savePlayerState(player, fromPw.getUid());
        }

        // If entering a player world, load that player's realm state
        if (toPw != null) {
            currentWorldSession.put(player.getUniqueId(), toPw.getUid());
            loadPlayerState(player, toPw.getUid());
            plugin.getScoreboardManager().remove(player);
            Bukkit.broadcast(ChatUtil.component("§e" + player.getName() + " joined the " + toPw.getName() + " realm."));
        } else {
            // Player returned to Hub or Minigames
            currentWorldSession.remove(player.getUniqueId());
            if (plugin.getLobbyManager().isLobbyWorld(player.getWorld())) {
                player.setGameMode(GameMode.ADVENTURE);
                player.setAllowFlight(true);
                player.setFlying(false);
                plugin.getLobbyManager().giveLobbyItems(player);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        PlayerWorld pw = getWorldForLocation(player.getLocation());
        if (pw != null) {
            if (!pw.canAccess(player) && !player.hasPermission("fpixel.admin") && !player.isOp()) {
                event.setRespawnLocation(plugin.getLobbyManager().getSpawnLocation());
                return;
            }
            World ow = getOverworld(pw);
            if (ow != null) {
                Location bed = player.getRespawnLocation();
                if (bed != null && bed.getWorld() != null && bed.getWorld().getName().startsWith("player_worlds/" + pw.getUid())) {
                    event.setRespawnLocation(bed);
                } else {
                    Location spawn = ow.getSpawnLocation();
                    event.setRespawnLocation(new Location(ow, spawn.getBlockX() + 0.5, spawn.getY(), spawn.getBlockZ() + 0.5, spawn.getYaw(), spawn.getPitch()));
                }
            }
            if ("HARDCORE".equalsIgnoreCase(pw.getDefaultGameMode())) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    player.setGameMode(GameMode.SPECTATOR);
                    ChatUtil.sendMessage(player, "§c§l[Hardcore] §eJe bent overleden in deze Hardcore wereld. Je bent nu toeschouwer (Spectator).");
                });
            }
            plugin.getScoreboardManager().remove(player);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onSkyblockChestOpen(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        org.bukkit.block.Block block = event.getClickedBlock();
        if (block == null || block.getType() != Material.CHEST) return;
        if (block.getX() == 1 && block.getY() == 66 && block.getZ() == 4) {
            PlayerWorld pw = getWorldForLocation(block.getLocation());
            if (pw != null && "SKYBLOCK".equalsIgnoreCase(pw.getGeneratorType())) {
                if (block.getState() instanceof org.bukkit.block.Chest chest) {
                    if (chest.getInventory().isEmpty()) {
                        populateSkyblockChest(block.getWorld());
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        String currentUid = currentWorldSession.remove(player.getUniqueId());
        if (currentUid != null) {
            PlayerWorld pw = getWorld(currentUid);
            if (pw != null && !pw.isPrimarySmp()) {
                savePlayerState(player, currentUid);
            }
        } else {
            PlayerWorld pw = getWorldForLocation(player.getLocation());
            if (pw != null && !pw.isPrimarySmp()) {
                savePlayerState(player, pw.getUid());
            }
        }
    }

    private void startAutoSaveTask() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                PlayerWorld pw = getWorldForLocation(player.getLocation());
                if (pw != null && !pw.isPrimarySmp()) {
                    savePlayerState(player, pw.getUid());
                }
            }
        }, 1200L, 1200L); // every 60s
    }

    public void saveAllActiveStates() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerWorld pw = getWorldForLocation(player.getLocation());
            if (pw != null && !pw.isPrimarySmp()) {
                savePlayerState(player, pw.getUid());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPortal(PlayerPortalEvent event) {
        PlayerWorld pw = getWorldForLocation(event.getFrom());
        if (pw == null || pw.isPrimarySmp()) return;

        World currentWorld = event.getFrom().getWorld();
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL) {
            event.setCancelled(true);
            if (currentWorld.getEnvironment() == World.Environment.NETHER) {
                World ow = getOverworld(pw);
                if (ow != null) event.getPlayer().teleport(ow.getSpawnLocation());
            } else {
                World nether = getNether(pw);
                if (nether != null) event.getPlayer().teleport(nether.getSpawnLocation());
            }
        } else if (event.getCause() == PlayerTeleportEvent.TeleportCause.END_PORTAL) {
            event.setCancelled(true);
            if (currentWorld.getEnvironment() == World.Environment.THE_END) {
                World ow = getOverworld(pw);
                if (ow != null) event.getPlayer().teleport(ow.getSpawnLocation());
            } else {
                World end = getEnd(pw);
                if (end != null) event.getPlayer().teleport(new Location(end, 100.5, 49.0, 0.5));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onEntityPortal(EntityPortalEvent event) {
        PlayerWorld pw = getWorldForLocation(event.getFrom());
        if (pw == null || pw.isPrimarySmp()) return;

        World currentWorld = event.getFrom().getWorld();
        if (currentWorld.getEnvironment() == World.Environment.NETHER) {
            World ow = getOverworld(pw);
            if (ow != null) {
                Location from = event.getFrom();
                event.setTo(new Location(ow, from.getX() * 8.0, from.getY(), from.getZ() * 8.0));
                event.setSearchRadius(128);
                event.setCanCreatePortal(true);
            }
        } else if (currentWorld.getEnvironment() == World.Environment.NORMAL) {
            World nether = getNether(pw);
            if (nether != null) {
                Location from = event.getFrom();
                event.setTo(new Location(nether, from.getX() / 8.0, from.getY(), from.getZ() / 8.0));
                event.setSearchRadius(128);
                event.setCanCreatePortal(true);
            }
        }
    }

    public PlayerWorld getWorldForLocation(Location loc) {
        if (loc == null || loc.getWorld() == null) return null;
        return getWorldFromWorldName(loc.getWorld().getName());
    }

    public PlayerWorld getWorldFromWorldName(String worldName) {
        if (worldName == null) return null;
        if (worldName.equalsIgnoreCase("world")) {
            return null; // The default world 'world' is the Lobby Hub (Hoofdwereld)
        }
        if (worldName.startsWith("player_worlds/")) {
            String sub = worldName.substring("player_worlds/".length());
            sub = sub.replace("_nether", "").replace("_the_end", "");
            return worlds.get(sub.toUpperCase());
        }
        return null;
    }

    public boolean isPlayerWorld(World world) {
        if (world == null) return false;
        return getWorldFromWorldName(world.getName()) != null;
    }

    /**
     * Returns true if the given Bukkit world belongs to a Survival or Hardcore PlayerWorld
     * where natural mob and friendly animal spawning should be enabled.
     */
    public boolean isSurvivalWorld(World world) {
        if (world == null) return false;
        PlayerWorld pw = getWorldFromWorldName(world.getName());
        if (pw == null) return false;
        String gm = pw.getDefaultGameMode();
        return "SURVIVAL".equalsIgnoreCase(gm) || "HARDCORE".equalsIgnoreCase(gm);
    }

    // -------------------------------------------------------------
    // ZERO-DOWNTIME GIT BACKUPS & RESTORE
    // -------------------------------------------------------------
    public void createGitBackup(String uid, String requester, Runnable onSuccess, java.util.function.Consumer<String> onError) {
        PlayerWorld pw = getWorld(uid);
        if (pw == null) {
            onError.accept("Wereld niet gevonden.");
            return;
        }

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                String dateStr = new SimpleDateFormat("yyyy+MM+dd+HHmm").format(new Date());
                String commitMsg = requester + "+" + pw.getName().replace(" ", "_") + "+" + dateStr;

                File repoDir = worldsContainerDir;
                String targetPath = pw.getUid();

                runGitCommand(repoDir, "add", targetPath);
                runGitCommand(repoDir, "commit", "-m", commitMsg);

                if (onSuccess != null) {
                    Bukkit.getScheduler().runTask(plugin, onSuccess);
                }
            } catch (Exception e) {
                if (onError != null) {
                    Bukkit.getScheduler().runTask(plugin, () -> onError.accept(e.getMessage()));
                }
            }
        });
    }

    public void restoreGitBackup(String uid, String commitHash, Runnable onSuccess, java.util.function.Consumer<String> onError) {
        PlayerWorld pw = getWorld(uid);
        if (pw == null) {
            onError.accept("Wereld niet gevonden.");
            return;
        }

        // Must run sync for player teleport and world unloading
        Bukkit.getScheduler().runTask(plugin, () -> {
            unloadDimensions(pw, true);

            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    File repoDir = worldsContainerDir;
                    String targetPath = pw.getUid();

                    runGitCommand(repoDir, "checkout", commitHash, "--", targetPath);

                    Bukkit.getScheduler().runTask(plugin, () -> {
                        loadDimensions(pw);
                        if (onSuccess != null) onSuccess.run();
                    });
                } catch (Exception e) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        loadDimensions(pw); // reload anyway
                        if (onError != null) onError.accept(e.getMessage());
                    });
                }
            });
        });
    }
}
