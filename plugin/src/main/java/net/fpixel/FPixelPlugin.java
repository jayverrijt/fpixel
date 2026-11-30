package net.fpixel;

import net.fpixel.commands.*;
import net.fpixel.core.bedrock.BedrockManager;
import net.fpixel.core.map.WorldManager;
import net.fpixel.core.rank.ChatListener;
import net.fpixel.core.rank.RankManager;
import net.fpixel.core.scoreboard.ScoreboardManager;
import net.fpixel.core.tablist.TablistManager;
import net.fpixel.core.user.UserManager;
import net.fpixel.duels.DuelManager;
import net.fpixel.game.GameManager;
import net.fpixel.game.spectator.SpectatorManager;
import net.fpixel.lobby.LobbyManager;
import net.fpixel.lobby.listeners.DoubleJumpListener;
import net.fpixel.lobby.listeners.LaunchpadListener;
import net.fpixel.lobby.listeners.LobbyListener;
import net.fpixel.party.PartyManager;
import net.fpixel.survival.SurvivalListener;
import net.fpixel.survival.SurvivalManager;
import net.fpixel.core.chunk.FPixelChunkHandler;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;


public class FPixelPlugin extends JavaPlugin {
    private static FPixelPlugin instance;

    private UserManager userManager;
    private RankManager rankManager;
    private ScoreboardManager scoreboardManager;
    private TablistManager tablistManager;
    private BedrockManager bedrockManager;
    private SpectatorManager spectatorManager;
    private GameManager gameManager;
    private LobbyManager lobbyManager;
    private WorldManager worldManager;
    private DuelManager duelManager;
    private PartyManager partyManager;
    private SurvivalManager survivalManager;
    private net.fpixel.core.map.MapImporter mapImporter;
    private net.fpixel.lobby.HubNPCManager hubNPCManager;
    private net.fpixel.lobby.HubLoreManager hubLoreManager;
    private net.fpixel.core.testing.TestingManager testingManager;
    private net.fpixel.core.security.HostnameListener hostnameListener;
    private net.fpixel.games.parkour.ParkourManager parkourManager;
    private net.fpixel.lobby.HubGenerator hubGenerator;
    private net.fpixel.lobby.portal.HubPortalManager hubPortalManager;
    private net.fpixel.worlds.PlayerWorldManager playerWorldManager;
    private net.fpixel.games.maker.MapMakerManager mapMakerManager;
    private net.fpixel.core.watchdog.WatchdogManager watchdogManager;
    private net.fpixel.core.bugreport.BugReportManager bugReportManager;
    private net.fpixel.game.scuffed.ScuffedModeManager scuffedModeManager;
    private net.fpixel.game.kits.CustomKitManager customKitManager;
    private net.fpixel.modifiers.ModifierManager modifierManager;


    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();

        getLogger().info("==========================================");
        getLogger().info("       FPixel Network Core - Enabling     ");
        getLogger().info("==========================================");

        // 1. Initialize Core Managers
        this.userManager = new UserManager(this);
        this.rankManager = new RankManager(this);
        this.bedrockManager = new BedrockManager(this);
        this.spectatorManager = new SpectatorManager(this);
        this.gameManager = new GameManager(this);
        this.lobbyManager = new LobbyManager(this);
        this.hubNPCManager = new net.fpixel.lobby.HubNPCManager(this);
        this.hubLoreManager = new net.fpixel.lobby.HubLoreManager(this);
        this.testingManager = new net.fpixel.core.testing.TestingManager(this);
        this.duelManager = new DuelManager(this);
        this.partyManager = new PartyManager(this);
        this.survivalManager = new SurvivalManager(this);
        this.survivalManager.init();
        this.mapImporter = new net.fpixel.core.map.MapImporter(this);
        this.parkourManager = new net.fpixel.games.parkour.ParkourManager(this);
        this.hubGenerator = new net.fpixel.lobby.HubGenerator(this);
        this.hubPortalManager = new net.fpixel.lobby.portal.HubPortalManager(this);
        this.playerWorldManager = new net.fpixel.worlds.PlayerWorldManager(this);
        this.mapMakerManager = new net.fpixel.games.maker.MapMakerManager(this);
        this.watchdogManager = new net.fpixel.core.watchdog.WatchdogManager(this);
        this.bugReportManager = new net.fpixel.core.bugreport.BugReportManager(this);
        this.scuffedModeManager = new net.fpixel.game.scuffed.ScuffedModeManager(this);
        this.customKitManager = new net.fpixel.game.kits.CustomKitManager(this);
        this.modifierManager = new net.fpixel.modifiers.ModifierManager(this);

        // 2. Visual & Display Managers (Scoreboards & Tablist)
        this.scoreboardManager = new ScoreboardManager(this);
        this.tablistManager = new TablistManager(this);

        // 3. Register Lobby, Chat, Gameplay & Security Listeners
        this.hostnameListener = new net.fpixel.core.security.HostnameListener(this);
        Bukkit.getPluginManager().registerEvents(this.hostnameListener, this);
        Bukkit.getPluginManager().registerEvents(new LobbyListener(this), this);
        Bukkit.getPluginManager().registerEvents(new DoubleJumpListener(this), this);
        Bukkit.getPluginManager().registerEvents(new LaunchpadListener(this), this);
        Bukkit.getPluginManager().registerEvents(new ChatListener(this), this);
        Bukkit.getPluginManager().registerEvents(new SurvivalListener(this), this);
        Bukkit.getPluginManager().registerEvents(new net.fpixel.games.parkour.ParkourListener(this, this.parkourManager), this);
        Bukkit.getPluginManager().registerEvents(new net.fpixel.lobby.portal.HubPortalListener(this.hubPortalManager), this);
        Bukkit.getPluginManager().registerEvents(new net.fpixel.core.watchdog.WatchdogListener(this, this.watchdogManager), this);
        Bukkit.getPluginManager().registerEvents(new net.fpixel.worlds.OneBlockListener(this), this);
        Bukkit.getPluginManager().registerEvents(new net.fpixel.survival.CropPlantListener(this), this);


        // 4. Register Commands
        FPixelChunkHandler chunkHandler = new FPixelChunkHandler(this);
        FPixelCommand fpixelCmd = new FPixelCommand(this, chunkHandler);
        getCommand("fpixel").setExecutor(fpixelCmd);
        getCommand("fpixel").setTabCompleter(fpixelCmd);

        LobbyCommand lobbyCmd = new LobbyCommand(this);
        getCommand("lobby").setExecutor(lobbyCmd);

        JoinCommand joinCmd = new JoinCommand(this);
        getCommand("join").setExecutor(joinCmd);
        getCommand("join").setTabCompleter(joinCmd);

        RankCommand rankCmd = new RankCommand(this);
        getCommand("setrank").setExecutor(rankCmd);
        getCommand("setrank").setTabCompleter(rankCmd);

        MapsCommand mapsCmd = new MapsCommand(this);
        getCommand("maps").setExecutor(mapsCmd);
        getCommand("maps").setTabCompleter(mapsCmd);

        DuelsCommand duelsCmd = new DuelsCommand(this);
        getCommand("duels").setExecutor(duelsCmd);
        getCommand("duels").setTabCompleter(duelsCmd);

        PartyCommand partyCmd = new PartyCommand(this);
        getCommand("party").setExecutor(partyCmd);
        getCommand("party").setTabCompleter(partyCmd);

        ForceStartCommand forceStartCmd = new ForceStartCommand(this);
        getCommand("forcestart").setExecutor(forceStartCmd);

        FlyCommand flyCmd = new FlyCommand(this);
        getCommand("fly").setExecutor(flyCmd);

        SurvivalCommand survivalCmd = new SurvivalCommand(this);
        getCommand("survival").setExecutor(survivalCmd);

        TestingCommand testingCmd = new TestingCommand(this);
        getCommand("testing").setExecutor(testingCmd);
        getCommand("testing").setTabCompleter(testingCmd);

        ShopCommand shopCmd = new ShopCommand(this);
        getCommand("shop").setExecutor(shopCmd);

        WebPassCommand webPassCmd = new WebPassCommand(this);
        getCommand("webpass").setExecutor(webPassCmd);

        getCommand("secrets").setExecutor(this.hubLoreManager);

        SurvivalBackupCommand backupCmd = new SurvivalBackupCommand(this);
        getCommand("survivalbackup").setExecutor(backupCmd);

        CoinsCommand coinsCmd = new CoinsCommand(this);
        getCommand("coins").setExecutor(coinsCmd);
        getCommand("coins").setTabCompleter(coinsCmd);
        getCommand("addcoins").setExecutor(coinsCmd);
        getCommand("addcoins").setTabCompleter(coinsCmd);


        ServerUpdateCommand updateCmd = new ServerUpdateCommand(this);
        getCommand("serverupdate").setExecutor(updateCmd);

        ServerBackupCommand sBackupCmd = new ServerBackupCommand(this);
        getCommand("serverbackup").setExecutor(sBackupCmd);

        JoinWorldCommand joinWorldCmd = new JoinWorldCommand(this);
        getCommand("joinworld").setExecutor(joinWorldCmd);
        getCommand("joinworld").setTabCompleter(joinWorldCmd);

        MapBuildCommand mapBuildCmd = new MapBuildCommand(this);
        getCommand("mapbuild").setExecutor(mapBuildCmd);
        getCommand("mapbuild").setTabCompleter(mapBuildCmd);

        net.fpixel.core.watchdog.WatchdogCommand watchdogCmd = new net.fpixel.core.watchdog.WatchdogCommand(this, this.watchdogManager);
        getCommand("watchdog").setExecutor(watchdogCmd);
        getCommand("watchdog").setTabCompleter(watchdogCmd);

        net.fpixel.commands.FixInvCommand fixInvCmd = new net.fpixel.commands.FixInvCommand(this);
        getCommand("fixinv").setExecutor(fixInvCmd);

        net.fpixel.commands.BedrockStatusCommand bedrockCmd = new net.fpixel.commands.BedrockStatusCommand(this);
        getCommand("bedrock").setExecutor(bedrockCmd);
        getCommand("bedrock").setTabCompleter(bedrockCmd);

        net.fpixel.core.bugreport.BugReportCommand bugReportCmd = new net.fpixel.core.bugreport.BugReportCommand(this, this.bugReportManager);
        getCommand("bugreport").setExecutor(bugReportCmd);
        getCommand("bugreport").setTabCompleter(bugReportCmd);

        net.fpixel.commands.ModifierCommand modCmd = new net.fpixel.commands.ModifierCommand(this);
        if (getCommand("frun") != null) getCommand("frun").setExecutor(modCmd);
        if (getCommand("modifiers") != null) getCommand("modifiers").setExecutor(modCmd);

        // 5. Build Grand Hub and 30 Minigame Maps (10 per game)
        this.worldManager = new WorldManager(this);
        Bukkit.getScheduler().runTask(this, () -> {
            World defaultWorld = Bukkit.getWorlds().get(0);
            worldManager.generateAllMaps(defaultWorld);
            hubPortalManager.setupPortals(defaultWorld, 64);
        });

        getLogger().info("FPixelCore has successfully loaded! Ready for players.");

        // Apply rank permissions and names to all currently online players
        for (Player p : Bukkit.getOnlinePlayers()) {
            rankManager.updatePlayerDisplayName(p);
            rankManager.applyPermissions(p);
        }

        // Anti-Mob Auto-Purge Task for all minigame, arena, lobby, and builder worlds
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (World w : Bukkit.getWorlds()) {
                if (survivalManager != null && survivalManager.isSurvivalWorld(w)) continue;
                if (playerWorldManager != null && playerWorldManager.isPlayerWorld(w)) {
                    var pw = playerWorldManager.getWorld(w.getName());
                    if (pw != null && "SURVIVAL".equalsIgnoreCase(pw.getDefaultGameMode())) continue;
                }
                for (org.bukkit.entity.Entity e : w.getEntities()) {
                    if (e instanceof org.bukkit.entity.LivingEntity
                            && !(e instanceof Player)
                            && !(e instanceof org.bukkit.entity.ArmorStand)
                            && !(e instanceof org.bukkit.entity.IronGolem)
                            && !(e instanceof org.bukkit.entity.Silverfish)
                            && !(e instanceof org.bukkit.entity.EnderDragon)) {
                        e.remove();
                    }
                }
            }
        }, 100L, 200L);
    }

    @Override
    public void onDisable() {
        if (rankManager != null) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                rankManager.removePermissions(p);
            }
            rankManager.saveRanks();
        }
        if (userManager != null) {
            userManager.saveAll();
        }
        if (survivalManager != null) {
            survivalManager.saveAllActiveProfiles();
        }
        if (playerWorldManager != null) {
            playerWorldManager.saveAllActiveStates();
            playerWorldManager.saveWorlds();
        }
        if (mapMakerManager != null) {
            mapMakerManager.saveMaps();
        }
        if (modifierManager != null) {
            modifierManager.shutdown();
        }
        if (gameManager != null) {
            for (var arena : gameManager.getArenas()) {
                arena.resetArena();
            }
        }
        getLogger().info("FPixelCore has safely shut down.");
    }

    public static FPixelPlugin getInstance() { return instance; }
    public UserManager getUserManager() { return userManager; }
    public RankManager getRankManager() { return rankManager; }
    public ScoreboardManager getScoreboardManager() { return scoreboardManager; }
    public TablistManager getTablistManager() { return tablistManager; }
    public BedrockManager getBedrockManager() { return bedrockManager; }
    public SpectatorManager getSpectatorManager() { return spectatorManager; }
    public GameManager getGameManager() { return gameManager; }
    public LobbyManager getLobbyManager() { return lobbyManager; }
    public WorldManager getWorldManager() { return worldManager; }
    public DuelManager getDuelManager() { return duelManager; }
    public PartyManager getPartyManager() { return partyManager; }
    public SurvivalManager getSurvivalManager() { return survivalManager; }
    public net.fpixel.core.map.MapImporter getMapImporter() { return mapImporter; }
    public net.fpixel.lobby.HubNPCManager getHubNPCManager() { return hubNPCManager; }
    public net.fpixel.lobby.HubLoreManager getHubLoreManager() { return hubLoreManager; }
    public net.fpixel.core.testing.TestingManager getTestingManager() { return testingManager; }
    public net.fpixel.core.security.HostnameListener getHostnameListener() { return hostnameListener; }
    public net.fpixel.games.parkour.ParkourManager getParkourManager() { return parkourManager; }
    public net.fpixel.lobby.HubGenerator getHubGenerator() { return hubGenerator; }
    public net.fpixel.lobby.portal.HubPortalManager getHubPortalManager() { return hubPortalManager; }
    public net.fpixel.worlds.PlayerWorldManager getPlayerWorldManager() { return playerWorldManager; }
    public net.fpixel.games.maker.MapMakerManager getMapMakerManager() { return mapMakerManager; }
    public net.fpixel.core.watchdog.WatchdogManager getWatchdogManager() { return watchdogManager; }
    public net.fpixel.core.bugreport.BugReportManager getBugReportManager() { return bugReportManager; }
    public net.fpixel.game.scuffed.ScuffedModeManager getScuffedModeManager() { return scuffedModeManager; }
    public net.fpixel.game.kits.CustomKitManager getCustomKitManager() { return customKitManager; }
    public net.fpixel.modifiers.ModifierManager getModifierManager() { return modifierManager; }

    @Override
    public org.bukkit.generator.ChunkGenerator getDefaultWorldGenerator(String worldName, String id) {
        return new net.fpixel.core.map.VoidChunkGenerator();
    }
}


