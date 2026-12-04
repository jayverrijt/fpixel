package net.fpixel.commands;

import net.fpixel.FPixelPlugin;
import net.fpixel.core.chunk.FPixelChunkHandler;
import net.fpixel.core.rank.Rank;
import net.fpixel.core.user.FPixelUser;
import net.fpixel.core.util.ChatUtil;
import net.fpixel.game.Arena;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

public class FPixelCommand implements CommandExecutor, TabCompleter {
    private final FPixelPlugin plugin;
    private final FPixelChunkHandler chunkHandler;

    public FPixelCommand(FPixelPlugin plugin, FPixelChunkHandler chunkHandler) {
        this.plugin = plugin;
        this.chunkHandler = chunkHandler;
    }

    private boolean checkAdminPermission(CommandSender sender) {
        if (sender.hasPermission("fpixel.admin") || sender.isOp()) return true;
        if (sender instanceof Player player) {
            Rank rank = plugin.getRankManager().getRank(player);
            return rank != null && rank.getWeight() >= 90;
        }
        return false;
    }

    private boolean checkModPermission(CommandSender sender) {
        if (sender.hasPermission("fpixel.admin") || sender.hasPermission("fpixel.mod") || sender.hasPermission("fpixel.moderator") || sender.isOp()) return true;
        if (sender instanceof Player player) {
            Rank rank = plugin.getRankManager().getRank(player);
            return rank != null && rank.getWeight() >= Rank.MODERATOR.getWeight();
        }
        return false;
    }

    private boolean checkOwnerPermission(CommandSender sender) {
        if (sender.hasPermission("fpixel.owner") || sender.isOp()) return true;
        if (sender instanceof Player player) {
            Rank rank = plugin.getRankManager().getRank(player);
            return rank != null && rank.getWeight() >= Rank.OWNER.getWeight();
        }
        return false;
    }

    private String normalizeGameType(String raw) {
        if (raw == null) return null;
        return switch (raw.toLowerCase()) {
            case "skywars", "sw" -> "SKYWARS";
            case "bedwars", "bw" -> "BEDWARS";
            case "murdermystery", "murder_mystery", "murder", "mm" -> "MURDER_MYSTERY";
            case "prophunt", "prop_hunt", "prop", "ph" -> "PROP_HUNT";
            case "sumo" -> "SUMO";
            case "bridge", "thebridge" -> "BRIDGE";
            case "pvp", "duels", "classic" -> "PVP";
            case "tntrun", "tnt" -> "TNTRUN";
            case "parkour", "pk" -> "PARKOUR";
            default -> null;
        };
    }

    private void launchGameTest(Player player, String gameType) {
        Arena current = plugin.getGameManager().getPlayerArena(player);
        if (current != null) {
            current.leave(player);
        }

        Arena targetArena = null;
        for (Arena arena : plugin.getGameManager().getArenas()) {
            if (arena.getGameType().equalsIgnoreCase(gameType)
                    && (arena.getState() == net.fpixel.game.GameState.WAITING || arena.getState() == net.fpixel.game.GameState.STARTING)) {
                targetArena = arena;
                break;
            }
        }
        if (targetArena == null) {
            for (Arena arena : plugin.getGameManager().getArenas()) {
                if (arena.getGameType().equalsIgnoreCase(gameType) && arena.getPlayerCount() == 0) {
                    arena.resetArena();
                    targetArena = arena;
                    break;
                }
            }
        }
        if (targetArena == null) {
            ChatUtil.sendMessage(player, "§cGeen beschikbare arena gevonden voor §e" + gameType + "§c.");
            return;
        }

        targetArena.join(player);
        if (plugin.getTestingManager() != null) {
            int needed = Math.max(0, targetArena.getMinPlayers() - targetArena.getPlayerCount());
            for (int i = 0; i < needed; i++) {
                targetArena.addSimulatedPlayer(plugin.getTestingManager().createBot());
            }
        }
        targetArena.setCountdown(3);
        targetArena.forceStart();
        ChatUtil.sendMessage(player, "§a§l[TEST] §eTestgame gestart voor §6" + gameType + " §7(" + targetArena.getId() + ")!");
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {

        if (args.length == 0) {
            if (!checkModPermission(sender)) {
                sender.sendMessage(ChatUtil.colorize("§cYou do not have permission to execute this command."));
                return true;
            }
            sendHelp(sender);
            return true;
        }

        String sub = args[0].toLowerCase();

        // ------------------------------------------
        // ADVANCED PARKOUR STUDIO & REVIEW
        // ------------------------------------------
        if (sub.equals("parkour")) {
            return handleParkourCommand(sender, args);
        }

        if (sub.equals("test") || sub.equals("play")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Alleen spelers kunnen /fpixel " + sub + " gebruiken.");
                return true;
            }
            if (!checkModPermission(sender)) {
                ChatUtil.sendMessage(player, "§cJe hebt minstens de §2[MOD] §crang nodig om games of maps te testen.");
                return true;
            }
            if (args.length < 2) {
                ChatUtil.sendMessage(player, "§cGebruik: §e/fpixel " + sub + " <gamemode|parkour-map-id>");
                ChatUtil.sendMessage(player, "§7Gamemodes: §fskywars, bedwars, murdermystery, prophunt, sumo, bridge, pvp, tntrun, parkour");
                return true;
            }
            String target = args[1];
            String normalizedGame = normalizeGameType(target);
            if (normalizedGame != null) {
                launchGameTest(player, normalizedGame);
                return true;
            }
            if (sub.equals("test") && plugin.getParkourManager().getMap(target) != null) {
                plugin.getParkourManager().startTestingSession(player, target);
                return true;
            }
            ChatUtil.sendMessage(player, "§cOnbekende gamemode of parkour map: §f" + target);
            ChatUtil.sendMessage(player, "§7Gamemodes: §fskywars, bedwars, murdermystery, prophunt, sumo, bridge, pvp, tntrun, parkour");
            return true;
        }

        if (sub.equals("approve")) {
            if (!checkOwnerPermission(sender)) {
                sender.sendMessage(ChatUtil.colorize("§cAlleen [OWNER] rang kan parkour maps goedkeuren."));
                return true;
            }
            if (args.length < 2) {
                sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel approve <map-id>"));
                return true;
            }
            plugin.getParkourManager().approveMap(sender, args[1]);
            return true;
        }

        if (sub.equals("disable") || sub.equals("deactivate")) {
            if (!checkOwnerPermission(sender)) {
                sender.sendMessage(ChatUtil.colorize("§cAlleen [OWNER] rang kan parkour maps uit circulatie halen."));
                return true;
            }
            if (args.length < 2) {
                sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel disable <map-id>"));
                return true;
            }
            plugin.getParkourManager().disableMap(sender, args[1]);
            return true;
        }

        if (sub.equals("hub")) {
            if (args.length > 1 && args[1].equalsIgnoreCase("rebuild")) {
                if (!checkOwnerPermission(sender)) {
                    sender.sendMessage(ChatUtil.colorize("§cAlleen [OWNER] rang kan de hub herbouwen."));
                    return true;
                }
                World world = (sender instanceof Player p) ? p.getWorld() : Bukkit.getWorlds().get(0);
                plugin.getHubGenerator().generateCourtyardHub(world);
                plugin.getHubPortalManager().setupPortals(world, 64);
                sender.sendMessage(ChatUtil.colorize("§a§l[Hub] §eDe Courtyard Hub en portalen zijn succesvol herbouwd!"));
                return true;
            }
        }

        if (sub.equals("wand")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Alleen spelers kunnen /fpixel wand gebruiken.");
                return true;
            }
            plugin.getMapMakerManager().giveSetupWand(player);
            ChatUtil.sendMessage(player, "§a§l[Map Maker] §eJe hebt de Setup Wand ontvangen!");
            return true;
        }

        if (sub.equals("map")) {
            return handleMapCommand(sender, args);
        }

        if (sub.equals("world")) {
            return handleWorldCommand(sender, args);
        }

        if (sub.equals("modifier") || sub.equals("modifiers")) {
            return handleModifierCommand(sender, args);
        }

        if ((sub.equals("fill") || sub.equals("empty") || sub.equals("undo")) && sender instanceof Player player) {
            player.sendMessage(ChatUtil.colorize("§eGebruik het universele commando: §b/frun " + sub + " §7(voeg §eFPixel Fill/Empty Command §7toe via §b/modifiers§7)."));
            return true;
        }

        // All other administrative commands require Admin permission (weight >= 90 or OP)
        if (!checkAdminPermission(sender)) {
            sender.sendMessage(ChatUtil.colorize("§cYou do not have permission to execute this command."));
            return true;
        }

        // ------------------------------------------
        // Network Admin Commands
        // ------------------------------------------
        if (sub.equals("setlobby") && sender instanceof Player player) {
            plugin.getLobbyManager().setSpawn(player.getLocation());
            ChatUtil.sendMessage(player, "§aLobby spawn point updated to your current location!");
        } else if (sub.equals("reload")) {
            plugin.reloadConfig();
            plugin.getRankManager().loadRanks();
            plugin.getLobbyManager().loadSpawn();
            sender.sendMessage(ChatUtil.colorize("§aFPixel configuration and ranks reloaded successfully!"));
        } else if (sub.equals("rebuildhub") || sub.equals("hub")) {
            sender.sendMessage(ChatUtil.colorize("§eRebuilding Grand Hub with NPCs, launchpads, and survival-inspired architecture..."));
            plugin.getWorldManager().rebuildGrandHub(Bukkit.getWorlds().get(0));
            sender.sendMessage(ChatUtil.colorize("§aGrand Hub rebuild complete! All 8 gamemode pavilions, launchpads, and NPCs are live."));
        } else if (sub.equals("buildmaps")) {
            sender.sendMessage(ChatUtil.colorize("§eBuilding Grand Hub and 30 custom minigame maps..."));
            plugin.getWorldManager().generateAllMaps(Bukkit.getWorlds().get(0));
            sender.sendMessage(ChatUtil.colorize("§aAll 30 maps generated and registered successfully!"));
        } else if (sub.equals("list")) {
            sender.sendMessage(ChatUtil.colorize("§6§lActive Arenas:"));
            for (Arena arena : plugin.getGameManager().getArenas()) {
                sender.sendMessage(ChatUtil.colorize(" §e• §f" + arena.getId() + " §7(" + arena.getGameType() + "): "
                        + arena.getState().getDisplay() + " §7[" + arena.getPlayerCount() + "/" + arena.getMaxPlayers() + "]"));
            }
        } else if (sub.equals("addcoins") && args.length >= 3) {
            Player target = Bukkit.getPlayer(args[1]);
            if (target == null) {
                sender.sendMessage(ChatUtil.colorize("§cPlayer not found."));
                return true;
            }
            try {
                int amount = Integer.parseInt(args[2]);
                FPixelUser user = plugin.getUserManager().getUser(target);
                user.addCoins(amount);
                sender.sendMessage(ChatUtil.colorize("§aGave " + amount + " coins to " + target.getName() + "."));
                ChatUtil.sendMessage(target, "§6+" + amount + " Coins §7added to your balance!");
            } catch (NumberFormatException e) {
                sender.sendMessage(ChatUtil.colorize("§cInvalid amount."));
            }
        } else if (sub.equals("import")) {
            if (args.length < 2 || args[1].equalsIgnoreCase("list")) {
                List<java.io.File> zips = plugin.getMapImporter() != null ? plugin.getMapImporter().getAvailableZipFiles() : Collections.emptyList();
                ChatUtil.sendMessage(sender, "§6§l━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
                ChatUtil.sendMessage(sender, "§e§l           MAP & HUB IMPORTER");
                ChatUtil.sendMessage(sender, "§7Plaats .zip bestanden in §bimport_worlds/ §7of §bimport_maps/§7.");
                ChatUtil.sendMessage(sender, "§fBeschikbare ZIP bestanden:");
                if (zips.isEmpty()) {
                    ChatUtil.sendMessage(sender, " §7(Geen gevonden in import_worlds/)");
                } else {
                    for (java.io.File z : zips) {
                        ChatUtil.sendMessage(sender, " §a• " + z.getName() + " §7(" + (z.length() / (1024 * 1024)) + "MB)");
                    }
                }
                ChatUtil.sendMessage(sender, "§fActieve geimporteerde maps:");
                if (plugin.getMapImporter() != null) {
                    for (String m : plugin.getMapImporter().getImportedMaps()) {
                        ChatUtil.sendMessage(sender, " §b• " + m);
                    }
                }
                ChatUtil.sendMessage(sender, "§7Commando's:");
                ChatUtil.sendMessage(sender, " §e/fpixel import hub <zipnaam> §7- Importeer custom Hub");
                ChatUtil.sendMessage(sender, " §e/fpixel import map <gametype> <naam> <zipnaam> §7- Importeer minigame map");
                ChatUtil.sendMessage(sender, " §e/fpixel import scan §7- Scan & verwerk alle nieuwe maps");
                ChatUtil.sendMessage(sender, "§6§l━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
                return true;
            }

            String action = args[1].toLowerCase();
            if (action.equals("scan") || action.equals("auto")) {
                if (plugin.getMapImporter() != null) {
                    plugin.getMapImporter().autoScanAndImport();
                    ChatUtil.sendMessage(sender, "§aAuto-scan voltooid!");
                }
            } else if (action.equals("hub")) {
                if (args.length < 3) {
                    ChatUtil.sendMessage(sender, "§cGebruik: §e/fpixel import hub <bestand.zip>");
                    return true;
                }
                if (plugin.getMapImporter() != null) {
                    plugin.getMapImporter().importHub(sender, args[2]);
                }
            } else if (action.equals("map")) {
                if (args.length < 5) {
                    ChatUtil.sendMessage(sender, "§cGebruik: §e/fpixel import map <BEDWARS|SKYWARS|BRIDGE|SUMO|TNTRUN|PARKOUR|MM|PH> <MapNaam> <bestand.zip>");
                    return true;
                }
                String gameType = args[2];
                String displayName = args[3];
                String zipFile = args[4];
                if (plugin.getMapImporter() != null) {
                    plugin.getMapImporter().importMinigameMap(sender, gameType, displayName, zipFile);
                }
            }
            return true;
        } else if (sub.equals("update")) {
            if (!sender.hasPermission("fpixel.owner") && !sender.isOp()) {
                sender.sendMessage(ChatUtil.colorize("§cAlleen Owners kunnen de server updaten/stoppen."));
                return true;
            }
            Bukkit.dispatchCommand(sender, "serverupdate");
            return true;
        } else if (sub.equals("backup")) {
            if (!sender.hasPermission("fpixel.owner") && !sender.isOp()) {
                sender.sendMessage(ChatUtil.colorize("§cAlleen Owners kunnen handmatige server backups uitvoeren."));
                return true;
            }
            Bukkit.dispatchCommand(sender, "serverbackup");
            return true;
        } else if (sub.equals("reloadkits")) {
            if (!checkAdminPermission(sender)) {
                sender.sendMessage(ChatUtil.colorize("§cAlleen [ADMIN] of hoger kan kits herladen."));
                return true;
            }
            if (plugin.getCustomKitManager() != null) {
                plugin.getCustomKitManager().loadKits();
            }
            sender.sendMessage(ChatUtil.colorize("§a§l[KITS] §eCustom kits herladen vanuit custom_kits.json!"));
            return true;
        } else if (sub.equals("scuffed")) {
            if (!checkModPermission(sender)) {
                sender.sendMessage(ChatUtil.colorize("§cJe hebt geen permissie om Scuffed Mode te togglen."));
                return true;
            }
            var scuffed = plugin.getScuffedModeManager();
            if (args.length < 2) {
                scuffed.setEnabled(!scuffed.isEnabled());
                return true;
            }
            String mode = args[1].toLowerCase();
            if (mode.equals("on") || mode.equals("true") || mode.equals("enable")) {
                if (scuffed.isEnabled()) {
                    sender.sendMessage(ChatUtil.colorize("§c§l[SCUFFED] §eScuffed Mode staat al §a§lAAN§e!"));
                } else {
                    scuffed.setEnabled(true);
                }
            } else if (mode.equals("off") || mode.equals("false") || mode.equals("disable")) {
                if (!scuffed.isEnabled()) {
                    sender.sendMessage(ChatUtil.colorize("§c§l[SCUFFED] §eScuffed Mode staat al §c§lUIT§e!"));
                } else {
                    scuffed.setEnabled(false);
                }
            } else if (mode.equals("status")) {
                sender.sendMessage(ChatUtil.colorize("§c§l[SCUFFED] §eStatus: " + (scuffed.isEnabled() ? "§a§lAAN" : "§c§lUIT")));
            } else if (mode.equals("list")) {
                sender.sendMessage(ChatUtil.colorize("§c§l[SCUFFED] §eAlle Modifiers:"));
                for (var m : net.fpixel.game.scuffed.ScuffedModeManager.Modifier.values()) {
                    String tag = scuffed.getForcedOn().contains(m) ? "§a[FORCED ON]"
                            : (scuffed.getForcedOff().contains(m) ? "§c[FORCED OFF]" : "§7[RANDOM]");
                    sender.sendMessage(ChatUtil.colorize(" §8• §f" + m.name() + " " + tag + " §7- " + m.getDescription()));
                }
            } else if (mode.equals("force")) {
                if (args.length < 4) {
                    sender.sendMessage(ChatUtil.colorize("§cGebruik: §e/fpixel scuffed force <MODIFIER|ALL> <on|off|auto>"));
                    return true;
                }
                String modArg = args[2].toUpperCase();
                String stateArg = args[3].toLowerCase();
                if (modArg.equals("ALL")) {
                    if (stateArg.equals("auto") || stateArg.equals("clear")) {
                        scuffed.clearAllForcedModifiers();
                        sender.sendMessage(ChatUtil.colorize("§c§l[SCUFFED] §eAlle geforceerde modifiers gereset naar §7RANDOM§e."));
                    } else if (stateArg.equals("on") || stateArg.equals("off")) {
                        boolean on = stateArg.equals("on");
                        for (var m : net.fpixel.game.scuffed.ScuffedModeManager.Modifier.values()) {
                            scuffed.forceModifier(m, on);
                        }
                        sender.sendMessage(ChatUtil.colorize("§c§l[SCUFFED] §eAlle modifiers geforceerd op " + (on ? "§aAAN" : "§cUIT") + "§e."));
                    } else {
                        sender.sendMessage(ChatUtil.colorize("§cGebruik: §e/fpixel scuffed force ALL <on|off|auto>"));
                    }
                    return true;
                }
                net.fpixel.game.scuffed.ScuffedModeManager.Modifier target;
                try {
                    target = net.fpixel.game.scuffed.ScuffedModeManager.Modifier.valueOf(modArg);
                } catch (IllegalArgumentException e) {
                    sender.sendMessage(ChatUtil.colorize("§cOnbekende modifier: §e" + modArg + "§c. Typ §e/fpixel scuffed list"));
                    return true;
                }
                if (stateArg.equals("on") || stateArg.equals("true")) {
                    scuffed.forceModifier(target, true);
                    sender.sendMessage(ChatUtil.colorize("§c§l[SCUFFED] §f" + target.name() + " §ageforceerd AAN§e!"));
                } else if (stateArg.equals("off") || stateArg.equals("false")) {
                    scuffed.forceModifier(target, false);
                    sender.sendMessage(ChatUtil.colorize("§c§l[SCUFFED] §f" + target.name() + " §cgeforceerd UIT§e!"));
                } else if (stateArg.equals("auto") || stateArg.equals("clear")) {
                    scuffed.clearForcedModifier(target);
                    sender.sendMessage(ChatUtil.colorize("§c§l[SCUFFED] §f" + target.name() + " §7teruggezet naar RANDOM§e."));
                } else {
                    sender.sendMessage(ChatUtil.colorize("§cGebruik: §e/fpixel scuffed force <MODIFIER|ALL> <on|off|auto>"));
                }
            } else {
                sender.sendMessage(ChatUtil.colorize("§cGebruik: §e/fpixel scuffed [on|off|status|list|force <MODIFIER|ALL> <on|off|auto>]"));
            }
            return true;
        } else if (sub.equals("watchdog") || sub.equals("wd")) {
            String[] wdArgs = new String[args.length - 1];
            System.arraycopy(args, 1, wdArgs, 0, args.length - 1);
            return new net.fpixel.core.watchdog.WatchdogCommand(plugin, plugin.getWatchdogManager()).onCommand(sender, command, label, wdArgs);
        } else if (sub.equals("fixinv") || sub.equals("sync") || sub.equals("syncinv")) {
            return new FixInvCommand(plugin).onCommand(sender, command, label, args);
        } else if (sub.equals("bedrock") || sub.equals("bedrockstatus")) {
            return new BedrockStatusCommand(plugin).onCommand(sender, command, label, args);
        } else {
            sendHelp(sender);
        }

        return true;
    }

    private boolean handleParkourCommand(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sendParkourHelp(sender);
            return true;
        }

        String action = args[1].toLowerCase();

        switch (action) {
            case "create" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Alleen spelers kunnen /fpixel parkour create gebruiken.");
                    return true;
                }
                if (!checkModPermission(player)) {
                    ChatUtil.sendMessage(player, "§cJe hebt minstens de §2[MOD] §crang nodig om een parkour map te ontwerpen.");
                    return true;
                }
                String name = "";
                if (args.length > 2) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 2; i < args.length; i++) {
                        if (i > 2) sb.append(" ");
                        sb.append(args[i]);
                    }
                    name = sb.toString();
                }
                plugin.getParkourManager().createMap(player, name);
                return true;
            }
            case "test" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Alleen spelers kunnen test gebruiken.");
                    return true;
                }
                if (!checkModPermission(player)) {
                    ChatUtil.sendMessage(player, "§cJe hebt minstens de §2[MOD] §crang nodig om parkour maps te reviewen.");
                    return true;
                }
                if (args.length < 3) {
                    ChatUtil.sendMessage(player, "§cGebruik: §e/fpixel parkour test <map-id>");
                    return true;
                }
                plugin.getParkourManager().startTestingSession(player, args[2]);
                return true;
            }
            case "approve" -> {
                if (!checkOwnerPermission(sender)) {
                    sender.sendMessage(ChatUtil.colorize("§cAlleen spelers met de [OWNER] rang kunnen parkour maps goedkeuren."));
                    return true;
                }
                if (args.length < 3) {
                    sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel parkour approve <map-id>"));
                    return true;
                }
                plugin.getParkourManager().approveMap(sender, args[2]);
                return true;
            }
            case "reject" -> {
                if (!checkOwnerPermission(sender)) {
                    sender.sendMessage(ChatUtil.colorize("§cAlleen spelers met de [OWNER] rang kunnen parkour maps afkeuren."));
                    return true;
                }
                if (args.length < 3) {
                    sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel parkour reject <map-id> [reden]"));
                    return true;
                }
                String reason = "";
                if (args.length > 3) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 3; i < args.length; i++) {
                        if (i > 3) sb.append(" ");
                        sb.append(args[i]);
                    }
                    reason = sb.toString();
                }
                plugin.getParkourManager().rejectMap(sender, args[2], reason);
                return true;
            }
            case "disable", "deactivate", "unapprove" -> {
                if (!checkOwnerPermission(sender)) {
                    sender.sendMessage(ChatUtil.colorize("§cAlleen spelers met de [OWNER] rang kunnen parkour maps uit circulatie halen."));
                    return true;
                }
                if (args.length < 3) {
                    sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel parkour disable <map-id>"));
                    return true;
                }
                plugin.getParkourManager().disableMap(sender, args[2]);
                return true;
            }
            case "enable" -> {
                if (!checkOwnerPermission(sender)) {
                    sender.sendMessage(ChatUtil.colorize("§cAlleen spelers met de [OWNER] rang kunnen parkour maps activeren."));
                    return true;
                }
                if (args.length < 3) {
                    sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel parkour enable <map-id>"));
                    return true;
                }
                plugin.getParkourManager().enableMap(sender, args[2]);
                return true;
            }
            case "rename" -> {
                if (!checkModPermission(sender)) {
                    sender.sendMessage(ChatUtil.colorize("§cJe hebt minstens de [MODERATOR] rang nodig om maps te hernoemen."));
                    return true;
                }
                if (args.length < 4) {
                    sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel parkour rename <map-id> <nieuwe-naam>"));
                    return true;
                }
                String newName = String.join(" ", Arrays.copyOfRange(args, 3, args.length));
                plugin.getParkourManager().renameMap(sender, args[2], newName);
                return true;
            }
            case "setstart" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Alleen spelers kunnen setstart gebruiken.");
                    return true;
                }
                if (!checkModPermission(player)) {
                    ChatUtil.sendMessage(player, "§cJe hebt minstens de §2[MOD] §crang nodig.");
                    return true;
                }
                String mapId = plugin.getParkourManager().getEditingMapId(player);
                if (mapId == null) {
                    ChatUtil.sendMessage(player, "§cJe bent momenteel geen map aan het bewerken! Gebruik eerst §e/fpixel parkour build <id> §cof §e/fpixel parkour create§c.");
                    return true;
                }
                net.fpixel.games.parkour.CustomParkourMap map = plugin.getParkourManager().getMap(mapId);
                if (map != null) {
                    map.setStart(player.getLocation());
                    plugin.getParkourManager().saveMaps();
                    ChatUtil.sendMessage(player, "§aStartpunt voor map §e" + mapId + " §abijgewerkt naar je huidige positie!");
                }
                return true;
            }
            case "checkpoint", "addcheckpoint" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Alleen spelers kunnen checkpoints toevoegen.");
                    return true;
                }
                if (!checkModPermission(player)) {
                    ChatUtil.sendMessage(player, "§cJe hebt minstens de §2[MOD] §crang nodig.");
                    return true;
                }
                String mapId = plugin.getParkourManager().getEditingMapId(player);
                if (mapId == null) {
                    ChatUtil.sendMessage(player, "§cJe bent momenteel geen map aan het bewerken! Gebruik eerst §e/fpixel parkour build <id>§c.");
                    return true;
                }
                net.fpixel.games.parkour.CustomParkourMap map = plugin.getParkourManager().getMap(mapId);
                if (map != null) {
                    map.addCheckpoint(player.getLocation());
                    plugin.getParkourManager().saveMaps();
                    ChatUtil.sendMessage(player, "§aCheckpoint #" + map.getCheckpoints().size() + " toegevoegd op je huidige positie!");
                }
                return true;
            }
            case "setfinish" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Alleen spelers kunnen setfinish gebruiken.");
                    return true;
                }
                if (!checkModPermission(player)) {
                    ChatUtil.sendMessage(player, "§cJe hebt minstens de §2[MOD] §crang nodig.");
                    return true;
                }
                String mapId = plugin.getParkourManager().getEditingMapId(player);
                if (mapId == null) {
                    ChatUtil.sendMessage(player, "§cJe bent momenteel geen map aan het bewerken! Gebruik eerst §e/fpixel parkour build <id>§c.");
                    return true;
                }
                net.fpixel.games.parkour.CustomParkourMap map = plugin.getParkourManager().getMap(mapId);
                if (map != null) {
                    map.setFinish(player.getLocation());
                    plugin.getParkourManager().saveMaps();
                    ChatUtil.sendMessage(player, "§6Finish lijn voor map §e" + mapId + " §6ingesteld op je huidige positie!");
                }
                return true;
            }
            case "clearcheckpoints" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Alleen spelers kunnen checkpoints wissen.");
                    return true;
                }
                String mapId = plugin.getParkourManager().getEditingMapId(player);
                if (mapId == null) {
                    ChatUtil.sendMessage(player, "§cJe bent momenteel geen map aan het bewerken!");
                    return true;
                }
                net.fpixel.games.parkour.CustomParkourMap map = plugin.getParkourManager().getMap(mapId);
                if (map != null) {
                    map.getCheckpoints().clear();
                    plugin.getParkourManager().saveMaps();
                    ChatUtil.sendMessage(player, "§cAlle checkpoints gewist voor map §e" + mapId + "§c.");
                }
                return true;
            }
            case "build" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Alleen spelers kunnen bouwen.");
                    return true;
                }
                if (!checkModPermission(player)) {
                    ChatUtil.sendMessage(player, "§cJe hebt minstens de §2[MOD] §crang nodig.");
                    return true;
                }
                if (args.length < 3) {
                    ChatUtil.sendMessage(player, "§cGebruik: §e/fpixel parkour build <map-id>");
                    return true;
                }
                net.fpixel.games.parkour.CustomParkourMap map = plugin.getParkourManager().getMap(args[2]);
                if (map == null) {
                    ChatUtil.sendMessage(player, "§cGeen parkour map gevonden met ID: §e" + args[2]);
                    return true;
                }
                World w = plugin.getParkourManager().getOrCreateParkourWorld();
                Location start = map.getStartLocation(w);
                if (start != null) {
                    plugin.getParkourManager().setEditingMapId(player, map.getId());
                    player.teleport(start.clone().add(0, 0.2, 0));
                    player.setGameMode(GameMode.CREATIVE);
                    player.setAllowFlight(true);
                    player.setFlying(true);
                    plugin.getParkourManager().giveBuilderTools(player, map);
                    ChatUtil.sendMessage(player, "§aJe bewerkt nu map: §e" + map.getName() + " §7(" + map.getId() + ")");
                }
                return true;
            }
            case "list" -> {
                sender.sendMessage(ChatUtil.colorize("§6§l━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"));
                sender.sendMessage(ChatUtil.colorize("§e§l         COMMUNITY PARKOUR MAPS"));
                Collection<net.fpixel.games.parkour.CustomParkourMap> all = plugin.getParkourManager().getAllMaps();
                if (all.isEmpty()) {
                    sender.sendMessage(ChatUtil.colorize(" §7(Nog geen custom maps aangemaakt. Gebruik /fpixel parkour create)"));
                } else {
                    for (net.fpixel.games.parkour.CustomParkourMap m : all) {
                        String stColor = m.isApproved() ? "§a" : (m.getStatus().equals("REJECTED") ? "§c" : "§e");
                        sender.sendMessage(ChatUtil.colorize(" §e• §b" + m.getId() + " §f\"" + m.getName() + "\" §7door §a" + m.getCreatorName() +
                                " " + stColor + "[" + m.getStatus() + "] §7(" + m.getCheckpoints().size() + " CPs)"));
                    }
                }
                sender.sendMessage(ChatUtil.colorize("§7Testen: §e/fpixel test <id> §7| Goedkeuren: §e/fpixel approve <id>"));
                sender.sendMessage(ChatUtil.colorize("§6§l━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"));
                return true;
            }
            case "reload" -> {
                plugin.getParkourManager().loadMaps();
                sender.sendMessage(ChatUtil.colorize("§aParkour maps herladen en actieve arena's gesynchroniseerd!"));
                return true;
            }
            default -> {
                sendParkourHelp(sender);
                return true;
            }
        }
    }

    private void sendParkourHelp(CommandSender sender) {
        sender.sendMessage(ChatUtil.colorize("§6§lParkour Creator Studio Commando's:"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel parkour create [naam] §7- Maak een nieuwe lege parkour canvas (MOD+)"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel parkour build <id> §7- Bewerk een bestaande parkour map"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel parkour setstart §7- Verplaats startpunt naar jouw locatie"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel parkour checkpoint §7- Voeg checkpoint toe"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel parkour setfinish §7- Verplaats finishlijn"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel parkour list §7- Bekijk overzicht van alle custom maps"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel test <id> §7- Test / review een parkour parcours"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel parkour approve <id> §7- Keur map goed & activeer in games (OWNER)"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel parkour disable <id> §7- Haal map uit circulatie (OWNER)"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel parkour enable <id> §7- Activeer map opnieuw in games (OWNER)"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel parkour reject <id> [reden] §7- Wijs map af (OWNER)"));
    }

    private int parseY(String arg, int playerY) {
        if (arg.equals("~")) return playerY;
        if (arg.startsWith("~")) return playerY + Integer.parseInt(arg.substring(1));
        return Integer.parseInt(arg);
    }

    private boolean handleMapCommand(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel map <create|test|approve|reject|rename|disable|enable|list>"));
            return true;
        }

        String action = args[1].toLowerCase();
        Player staff = (sender instanceof Player p) ? p : null;

        if (action.equals("create")) {
            String name;
            String typeStr;
            int teams = 2;
            Player creatorPlayer = null;
            String creatorName = "Console";

            if (sender instanceof Player player) {
                if (args.length < 4) {
                    ChatUtil.sendMessage(player, "§cGebruik: /fpixel map create <naam> <BEDWARS|SKYWARS|PARKOUR|...> [teams]");
                    return true;
                }
                name = args[2];
                typeStr = args[3];
                if (args.length > 4) {
                    try { teams = Integer.parseInt(args[4]); } catch (Exception ignored) {}
                }
                creatorPlayer = player;
                creatorName = player.getName();
            } else {
                // Console / RCON
                if (args.length < 4) {
                    sender.sendMessage("Gebruik: /fpixel map create <naam> <BEDWARS|SKYWARS|PARKOUR|...> [teams] [creator]");
                    return true;
                }
                name = args[2];
                typeStr = args[3];
                if (args.length > 4) {
                    try { teams = Integer.parseInt(args[4]); } catch (Exception ignored) {}
                }
                if (args.length > 5) {
                    creatorName = args[5];
                    creatorPlayer = Bukkit.getPlayerExact(creatorName);
                }
            }

            net.fpixel.games.maker.CustomMinigameMap.GameType type = net.fpixel.games.maker.CustomMinigameMap.GameType.fromString(typeStr);
            var map = plugin.getMapMakerManager().createMap(null, name, type, teams, creatorPlayer, creatorName);
            sender.sendMessage("OK: Map " + map.getId() + " created successfully for " + creatorName);
            return true;
        }

        if (action.equals("build") || action.equals("edit") || action.equals("tp")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Alleen spelers kunnen naar een bouwwereld teleporteren.");
                return true;
            }
            if (args.length < 3) {
                ChatUtil.sendMessage(player, "§cGebruik: /fpixel map build <id>");
                return true;
            }
            plugin.getMapMakerManager().enterBuildMode(player, args[2]);
            return true;
        }

        if (action.equals("reload")) {
            plugin.getMapMakerManager().reloadMaps();
            sender.sendMessage("OK: custom_maps.json reloaded.");
            return true;
        }

        if (action.equals("test")) {
            if (staff == null) {
                sender.sendMessage("Alleen spelers kunnen een map testen.");
                return true;
            }
            if (args.length < 3) {
                sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel map test <id>"));
                return true;
            }
            var map = plugin.getMapMakerManager().getMap(args[2]);
            boolean isStaff = checkModPermission(sender);
            boolean isCreator = map != null && (staff.getName().equalsIgnoreCase(map.getCreatorName()) || (map.getCreatorUuid() != null && map.getCreatorUuid().equals(staff.getUniqueId())));
            if (!isStaff && !isCreator) {
                sender.sendMessage(ChatUtil.colorize("§cJe hebt minstens de [MODERATOR] rang nodig om maps te testen."));
                return true;
            }
            plugin.getMapMakerManager().testMap(args[2], staff);
            return true;
        }

        if (action.equals("approve")) {
            if (!checkModPermission(sender)) {
                sender.sendMessage(ChatUtil.colorize("§cJe hebt minstens de [MODERATOR] rang nodig."));
                return true;
            }
            if (args.length < 3) {
                sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel map approve <id>"));
                return true;
            }
            plugin.getMapMakerManager().approveMap(args[2], staff);
            sender.sendMessage(ChatUtil.colorize("§aMap " + args[2] + " goedgekeurd!"));
            return true;
        }

        if (action.equals("reject")) {
            if (!checkModPermission(sender)) {
                sender.sendMessage(ChatUtil.colorize("§cJe hebt minstens de [MODERATOR] rang nodig."));
                return true;
            }
            if (args.length < 3) {
                sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel map reject <id> [reden]"));
                return true;
            }
            String reason = args.length > 3 ? String.join(" ", Arrays.copyOfRange(args, 3, args.length)) : "Niet goedgekeurd door staff";
            plugin.getMapMakerManager().rejectMap(args[2], reason, staff);
            sender.sendMessage(ChatUtil.colorize("§cMap " + args[2] + " afgekeurd met reden: " + reason));
            return true;
        }

        if (action.equals("disable") || action.equals("archive")) {
            if (!checkModPermission(sender)) {
                sender.sendMessage(ChatUtil.colorize("§cJe hebt minstens de [MODERATOR] rang nodig."));
                return true;
            }
            if (args.length < 3) {
                sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel map disable <id>"));
                return true;
            }
            plugin.getMapMakerManager().disableMap(args[2], sender);
            return true;
        }

        if (action.equals("enable") || action.equals("activate") || action.equals("reactivate")) {
            if (!checkModPermission(sender)) {
                sender.sendMessage(ChatUtil.colorize("§cJe hebt minstens de [MODERATOR] rang nodig."));
                return true;
            }
            if (args.length < 3) {
                sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel map enable <id>"));
                return true;
            }
            plugin.getMapMakerManager().enableMap(args[2], sender);
            return true;
        }

        if (action.equals("rename")) {
            if (!checkModPermission(sender)) {
                sender.sendMessage(ChatUtil.colorize("§cJe hebt minstens de [MODERATOR] rang nodig."));
                return true;
            }
            if (args.length < 4) {
                sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel map rename <id> <nieuwe-naam>"));
                return true;
            }
            String newName = String.join(" ", Arrays.copyOfRange(args, 3, args.length));
            plugin.getMapMakerManager().renameMap(args[2], newName, sender);
            return true;
        }

        if (action.equals("setlobby")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Alleen spelers kunnen setlobby gebruiken.");
                return true;
            }
            String mapId = args.length > 2 ? args[2] : null;
            if (mapId == null) {
                String wName = player.getWorld().getName();
                if (wName.startsWith("map_build_")) {
                    mapId = wName.substring("map_build_".length());
                }
            }
            if (mapId == null) {
                sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel map setlobby <id>"));
                return true;
            }
            var m = plugin.getMapMakerManager().getMap(mapId);
            if (m == null) {
                sender.sendMessage(ChatUtil.colorize("§cMap niet gevonden met ID: " + mapId));
                return true;
            }
            m.setWaitingLobby(plugin.getMapMakerManager().formatLoc(player.getLocation()));
            plugin.getMapMakerManager().saveMaps();
            ChatUtil.sendMessage(player, "§aWaiting Lobby spawn voor map §e" + mapId + " §ais ingesteld op jouw positie!");
            return true;
        }

        if (action.equals("generatelobby") || action.equals("buildlobby")) {
            if (args.length < 3) {
                sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel map generatelobby <id>"));
                return true;
            }
            var m = plugin.getMapMakerManager().getMap(args[2]);
            if (m == null) {
                sender.sendMessage(ChatUtil.colorize("§cMap niet gevonden met ID: " + args[2]));
                return true;
            }
            World w = plugin.getMapMakerManager().getOrCreateBuildWorld(m);
            plugin.getMapMakerManager().generateWaitingLobby(w, m);
            sender.sendMessage(ChatUtil.colorize("§aWaiting lobby voor map §e" + args[2] + " §ais succesvol gegenereerd op Y=100!"));
            return true;
        }

        sender.sendMessage(ChatUtil.colorize("§cOnbekend map subcommando: " + action));
        return true;
    }

    private boolean handleModifierCommand(CommandSender sender, String[] args) {
        if (!checkAdminPermission(sender)) {
            sender.sendMessage(ChatUtil.colorize("§cAlleen administrators en RCON hebben toegang tot /fpixel modifier."));
            return true;
        }
        var mm = plugin.getModifierManager();
        if (mm == null) {
            sender.sendMessage("ModifierManager is niet beschikbaar.");
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel modifier <list|install|remove|reload>"));
            return true;
        }
        String action = args[1].toLowerCase();
        if (action.equals("list")) {
            sender.sendMessage(ChatUtil.colorize("§6§lFPixel C# Modifiers (" + mm.getRegisteredModifiers().size() + ") §8| §7Host: " + (mm.isHostRunning() ? "§aOnline" : "§cOffline")));
            for (var m : mm.getRegisteredModifiers()) {
                sender.sendMessage(ChatUtil.colorize(" §a• " + m.getId() + " §f(" + m.getName() + " v" + m.getVersion() + ") §7by " + m.getAuthor()));
            }
            return true;
        } else if (action.equals("reload")) {
            mm.loadRegistry();
            mm.loadAllWorldModifiers();
            sender.sendMessage(ChatUtil.colorize("§aModifier registry en actieve wereld-modifiers herladen!"));
            return true;
        } else if (action.equals("install") && args.length >= 4) {
            boolean ok = mm.installModifier(args[2], args[3]);
            sender.sendMessage(ChatUtil.colorize(ok ? "§aModifier " + args[3] + " geïnstalleerd op wereld " + args[2] : "§cKon modifier niet installeren."));
            return true;
        } else if (action.equals("remove") && args.length >= 4) {
            boolean ok = mm.removeModifier(args[2], args[3]);
            sender.sendMessage(ChatUtil.colorize(ok ? "§cModifier " + args[3] + " verwijderd van wereld " + args[2] : "§cModifier niet gevonden op wereld."));
            return true;
        }
        sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel modifier <list|install <uid> <id>|remove <uid> <id>|reload>"));
        return true;
    }

    private boolean handleWorldCommand(CommandSender sender, String[] args) {
        if (!checkAdminPermission(sender)) {
            sender.sendMessage(ChatUtil.colorize("§cAlleen administrators en RCON hebben toegang tot /fpixel world."));
            return true;
        }

        if (args.length < 2) {
            sender.sendMessage(ChatUtil.colorize("§cGebruik: /fpixel world <create|delete|edit|share|unshare|backup|restore>"));
            return true;
        }

        String action = args[1].toLowerCase();
        var wm = plugin.getPlayerWorldManager();
        if (wm == null) {
            sender.sendMessage("PlayerWorldManager is niet beschikbaar.");
            return true;
        }

        if (action.equals("create")) {
            if (args.length < 5) {
                sender.sendMessage("Gebruik: /fpixel world create <uid> <name> <creator> [seed] [cheats] [gamemode] [generatorType]");
                return true;
            }
            String uid = args[2];
            String name = args[3].replace("_", " ");
            String creator = args[4];
            long seed = args.length > 5 ? Long.parseLong(args[5]) : 0L;
            boolean cheats = args.length > 6 && Boolean.parseBoolean(args[6]);
            String gamemode = args.length > 7 ? args[7].toUpperCase() : "SURVIVAL";
            String generatorType = args.length > 8 ? args[8].toUpperCase() : "NORMAL";

            wm.createWorld(uid, name, creator, null, seed, cheats, gamemode, generatorType);
            sender.sendMessage("OK: World " + uid + " created successfully with gamemode " + gamemode + " and generator " + generatorType + ".");
            return true;
        }

        if (action.equals("sync") || action.equals("dump")) {
            wm.saveWorlds();
            sender.sendMessage("OK: player_worlds.json synchronized to disk.");
            return true;
        }

        if (action.equals("delete")) {
            if (args.length < 3) {
                sender.sendMessage("Gebruik: /fpixel world delete <uid>");
                return true;
            }
            boolean ok = wm.deleteWorld(args[2]);
            sender.sendMessage(ok ? "OK: World " + args[2] + " deleted." : "ERROR: World could not be deleted.");
            return true;
        }

        if (action.equals("edit")) {
            if (args.length < 5) {
                sender.sendMessage("Gebruik: /fpixel world edit <uid> <name> <cheatsEnabled>");
                return true;
            }
            var pw = wm.getWorld(args[2]);
            if (pw == null) {
                sender.sendMessage("ERROR: World not found.");
                return true;
            }
            pw.setName(args[3].replace("_", " "));
            pw.setCheatsEnabled(Boolean.parseBoolean(args[4]));
            wm.saveWorlds();
            sender.sendMessage("OK: World " + args[2] + " updated.");
            return true;
        }

        if (action.equals("share")) {
            if (args.length < 5) {
                sender.sendMessage("Gebruik: /fpixel world share <uid> <player> <allowCheats>");
                return true;
            }
            var pw = wm.getWorld(args[2]);
            if (pw == null) {
                sender.sendMessage("ERROR: World not found.");
                return true;
            }
            pw.getSharedPlayers().put(args[3].toLowerCase(), Boolean.parseBoolean(args[4]));
            wm.saveWorlds();
            sender.sendMessage("OK: Shared world " + args[2] + " with " + args[3]);
            return true;
        }

        if (action.equals("unshare")) {
            if (args.length < 4) {
                sender.sendMessage("Gebruik: /fpixel world unshare <uid> <player>");
                return true;
            }
            var pw = wm.getWorld(args[2]);
            if (pw == null) {
                sender.sendMessage("ERROR: World not found.");
                return true;
            }
            pw.getSharedPlayers().remove(args[3].toLowerCase());
            wm.saveWorlds();
            sender.sendMessage("OK: Unshared " + args[3] + " from world " + args[2]);
            return true;
        }

        if (action.equals("backup")) {
            if (args.length < 3) {
                sender.sendMessage("Gebruik: /fpixel world backup <uid> [requester]");
                return true;
            }
            String uid = args[2];
            String req = args.length > 3 ? args[3] : "Console";
            wm.createGitBackup(uid, req,
                    () -> sender.sendMessage("OK: Backup created for world " + uid),
                    err -> sender.sendMessage("ERROR: " + err));
            return true;
        }

        if (action.equals("restore")) {
            if (args.length < 4) {
                sender.sendMessage("Gebruik: /fpixel world restore <uid> <commitHash>");
                return true;
            }
            wm.restoreGitBackup(args[2], args[3],
                    () -> sender.sendMessage("OK: World " + args[2] + " successfully restored to " + args[3]),
                    err -> sender.sendMessage("ERROR: " + err));
            return true;
        }

        return true;
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage(ChatUtil.colorize("§6§lFPixel Unified Commands:"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel parkour create [naam] §7- Bouw een parkour map in de void (MOD+)"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel parkour list §7- Bekijk alle gemaakte parkour maps"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel test <id> §7- Test / review een parkour parcours"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel parkour approve <id> §7- Keur parkour map goed (OWNER)"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel fill <vanY> <totY> [blok] [all|safe|oneside] §7- Vul chunk"));
        sender.sendMessage(ChatUtil.colorize("   §f• all: §7vult hele chunk tussen Y hoogtes"));
        sender.sendMessage(ChatUtil.colorize("   §f• safe: §7behoudt geplaatste blokken"));
        sender.sendMessage(ChatUtil.colorize("   §f• oneside: §7stopt per Y-laag bij afwijkend blok/muur"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel empty [safe|ignore-water|ignore-water-and-box|glass|sponge] §7- Maak chunk leeg"));
        sender.sendMessage(ChatUtil.colorize("   §f• (leeg): §7maakt hele chunk leeg"));
        sender.sendMessage(ChatUtil.colorize("   §f• safe: §7verwijdert alles boven de speler Y"));
        sender.sendMessage(ChatUtil.colorize("   §f• ignore-water: §7behoudt water"));
        sender.sendMessage(ChatUtil.colorize("   §f• ignore-water-and-box: §7behoudt water en plaatst glazen wand"));
        sender.sendMessage(ChatUtil.colorize("   §f• glass: §7verwijdert alle glas in chunk"));
        sender.sendMessage(ChatUtil.colorize("   §f• sponge: §7verwijdert alle sponzen in chunk"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel undo §7- Herstel laatste actie"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel rebuildhub §7- Rebuild Hub"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel setlobby §7- Set hub spawn point"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel import §7- Map & Hub Importer (/fpixel import list|hub|map|scan)"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel update §7- Start whole-server update (backup, git, compile, restart)"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel backup §7- Create full server backup snapshot"));
        sender.sendMessage(ChatUtil.colorize(" §e/fpixel watchdog §7- Custom Watchdog Anticheat & Client Integrity status"));
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] rawArgs) {
        String cmdLabel = alias.toLowerCase();
        if (cmdLabel.startsWith("/")) cmdLabel = cmdLabel.substring(1);

        String[] args;
        if (cmdLabel.contains("fill")) {
            args = new String[rawArgs.length + 1];
            args[0] = "fill";
            System.arraycopy(rawArgs, 0, args, 1, rawArgs.length);
        } else if (cmdLabel.contains("empty")) {
            args = new String[rawArgs.length + 1];
            args[0] = "empty";
            System.arraycopy(rawArgs, 0, args, 1, rawArgs.length);
        } else {
            args = rawArgs;
        }

        List<String> list = new ArrayList<>();
        if (args.length == 1) {
            list.addAll(Arrays.asList("scuffed", "test", "play", "map", "parkour", "watchdog", "approve", "disable", "fill", "empty", "undo", "import", "update", "backup", "rebuildhub", "setlobby", "buildmaps", "list", "addcoins", "reload"));
        } else if (args[0].equalsIgnoreCase("scuffed")) {
            if (args.length == 2) {
                list.addAll(Arrays.asList("on", "off", "status", "list", "force"));
            } else if (args.length == 3 && args[1].equalsIgnoreCase("force")) {
                list.add("ALL");
                for (var m : net.fpixel.game.scuffed.ScuffedModeManager.Modifier.values()) {
                    list.add(m.name());
                }
            } else if (args.length == 4 && args[1].equalsIgnoreCase("force")) {
                list.addAll(Arrays.asList("on", "off", "auto"));
            }
        } else if (args[0].equalsIgnoreCase("watchdog") || args[0].equalsIgnoreCase("wd")) {
            if (args.length == 2) {
                list.addAll(Arrays.asList("status", "check", "violations", "setscore"));
            } else if (args.length == 3 && (args[1].equalsIgnoreCase("check") || args[1].equalsIgnoreCase("setscore"))) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    list.add(p.getName());
                }
            } else if (args.length == 4 && args[1].equalsIgnoreCase("setscore")) {
                list.addAll(Arrays.asList("100", "95", "90", "80", "50", "0"));
            }
        } else if (args[0].equalsIgnoreCase("map")) {
            if (args.length == 2) {
                list.addAll(Arrays.asList("create", "build", "test", "approve", "reject", "rename", "disable", "enable", "setlobby", "generatelobby", "list"));
            } else if (args.length == 3) {
                String sub = args[1].toLowerCase();
                if (sub.equals("test") || sub.equals("approve") || sub.equals("reject") || sub.equals("rename") || sub.equals("disable") || sub.equals("enable") || sub.equals("build") || sub.equals("setlobby") || sub.equals("generatelobby")) {
                    for (var m : plugin.getMapMakerManager().getAllMaps()) {
                        list.add(m.getId());
                    }
                }
            }
        } else if (args[0].equalsIgnoreCase("parkour")) {
            if (args.length == 2) {
                list.addAll(Arrays.asList("create", "build", "setstart", "checkpoint", "setfinish", "clearcheckpoints", "list", "test", "approve", "disable", "enable", "rename", "reject", "reload"));
            } else if (args.length == 3) {
                String sub = args[1].toLowerCase();
                if (sub.equals("test") || sub.equals("approve") || sub.equals("disable") || sub.equals("enable") || sub.equals("rename") || sub.equals("reject") || sub.equals("build")) {
                    for (net.fpixel.games.parkour.CustomParkourMap m : plugin.getParkourManager().getAllMaps()) {
                        list.add(m.getId());
                    }
                }
            }
        } else if (args[0].equalsIgnoreCase("test") || args[0].equalsIgnoreCase("play")) {
            if (args.length == 2) {
                list.addAll(Arrays.asList("skywars", "bedwars", "murdermystery", "prophunt", "sumo", "bridge", "pvp", "tntrun", "parkour"));
                if (args[0].equalsIgnoreCase("test")) {
                    for (net.fpixel.games.parkour.CustomParkourMap m : plugin.getParkourManager().getAllMaps()) {
                        list.add(m.getId());
                    }
                }
            }
        } else if (args[0].equalsIgnoreCase("approve") || args[0].equalsIgnoreCase("disable")) {
        } else if (args[0].equalsIgnoreCase("import")) {
            if (args.length == 2) {
                list.addAll(Arrays.asList("list", "hub", "map", "scan"));
            } else if (args.length == 3 && args[1].equalsIgnoreCase("map")) {
                list.addAll(Arrays.asList("BEDWARS", "SKYWARS", "BRIDGE", "SUMO", "TNTRUN", "PARKOUR", "MURDER_MYSTERY", "PROP_HUNT"));
            } else if (args.length == 3 && args[1].equalsIgnoreCase("hub")) {
                if (plugin.getMapImporter() != null) {
                    for (java.io.File f : plugin.getMapImporter().getAvailableZipFiles()) {
                        list.add(f.getName());
                    }
                }
            } else if (args.length == 5 && args[1].equalsIgnoreCase("map")) {
                if (plugin.getMapImporter() != null) {
                    for (java.io.File f : plugin.getMapImporter().getAvailableZipFiles()) {
                        list.add(f.getName());
                    }
                }
            }
        } else if (args[0].equalsIgnoreCase("fill")) {
            if (args.length == 2) {
                list.add("52");
                list.add("~");
            } else if (args.length == 3) {
                list.add("54");
                list.add("55");
                list.add("81");
            } else if (args.length == 4) {
                list.add("stone");
                list.add("deepslate");
                list.add("dirt");
                list.add("glass");
                list.add("all");
                list.add("safe");
                list.add("oneside");
            } else if (args.length == 5) {
                list.add("all");
                list.add("safe");
                list.add("oneside");
            }
        } else if (args[0].equalsIgnoreCase("empty")) {
            if (args.length == 2) {
                list.add("safe");
                list.add("ignore-water");
                list.add("ignore-water-and-box");
                list.add("glass");
                list.add("sponge");
            }
        }

        List<String> filtered = new ArrayList<>();
        String current = args[args.length - 1].toLowerCase();
        for (String s : list) {
            if (s.toLowerCase().startsWith(current)) {
                filtered.add(s);
            }
        }
        return filtered;
    }
}
