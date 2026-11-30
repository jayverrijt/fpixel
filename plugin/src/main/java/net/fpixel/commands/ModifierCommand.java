package net.fpixel.commands;

import net.fpixel.FPixelPlugin;
import net.fpixel.core.util.ChatUtil;
import net.fpixel.core.util.ItemBuilder;
import net.fpixel.modifiers.ModifierInfo;
import net.fpixel.modifiers.ModifierManager;
import net.fpixel.worlds.PlayerWorld;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.geysermc.cumulus.form.SimpleForm;
import org.geysermc.floodgate.api.FloodgateApi;
import org.geysermc.floodgate.api.player.FloodgatePlayer;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class ModifierCommand implements CommandExecutor, Listener {
    private static final String MENU_TITLE = "§8» §6§lWereld Modifiers §8«";
    private final FPixelPlugin plugin;
    private final Map<UUID, Map<Integer, String>> openMenus = new ConcurrentHashMap<>();
    private final Map<UUID, String> openMenuWorldUid = new ConcurrentHashMap<>();

    public ModifierCommand(FPixelPlugin plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Alleen spelers kunnen /" + label + " gebruiken.");
            return true;
        }

        ModifierManager mm = plugin.getModifierManager();
        if (mm == null) {
            player.sendMessage(ChatUtil.colorize("§cModifier framework is niet geladen."));
            return true;
        }

        if (command.getName().equalsIgnoreCase("frun")) {
            if (args.length == 0) {
                sendFrunHelp(player);
                return true;
            }
            String sub = args[0];
            String[] subArgs = Arrays.copyOfRange(args, 1, args.length);
            if (!mm.isHostRunning()) {
                player.sendMessage(ChatUtil.colorize("§c[Modifiers] C# Modifier Host draait niet op de server (controleer .NET 10 runtime)."));
                return true;
            }
            if (!mm.dispatchModifierCommand(player, sub, subArgs)) {
                player.sendMessage(ChatUtil.colorize("§cJe bevindt je niet in een wereld met actieve modifiers."));
            }
            return true;
        }

        // /modifiers -> open cross-platform world modifier manager
        PlayerWorld pw = plugin.getPlayerWorldManager().getWorldFromWorldName(player.getWorld().getName());
        if (pw == null) {
            player.sendMessage(ChatUtil.colorize("§cGa eerst naar een van je werelden (via §b/joinworld§c) om modifiers toe te voegen of te verwijderen."));
            return true;
        }

        boolean isOwner = pw.getCreatorName() != null &&
                pw.getCreatorName().replaceFirst("^\\.", "").equalsIgnoreCase(player.getName().replaceFirst("^\\.", ""));
        if (!isOwner && !player.hasPermission("fpixel.admin")) {
            player.sendMessage(ChatUtil.colorize("§cAlleen de eigenaar van deze wereld kan modifiers beheren."));
            return true;
        }

        openWorldModifiersMenu(player, pw);
        return true;
    }

    private void sendFrunHelp(Player player) {
        PlayerWorld pw = plugin.getPlayerWorldManager() != null
                ? plugin.getPlayerWorldManager().getWorldFromWorldName(player.getWorld().getName())
                : null;
        player.sendMessage(ChatUtil.colorize("§6§l━━━━━━━━━━━ FPixel /frun Help ━━━━━━━━━━━"));
        if (pw != null && !pw.getInstalledModifiers().isEmpty()) {
            player.sendMessage(ChatUtil.colorize("§7Actieve modifiers in §e" + pw.getName() + "§7: §a" + String.join("§7, §a", pw.getInstalledModifiers())));
        } else {
            player.sendMessage(ChatUtil.colorize("§7Geen actieve modifiers in deze wereld. Open §b/modifiers §7om toe te voegen."));
        }
        player.sendMessage(ChatUtil.colorize("§e/frun fill <startY> <endY> [blok] [all|safe|oneside] §7- Vul chunklagen (Y verplicht)"));
        player.sendMessage(ChatUtil.colorize("§e/frun empty [startY endY] [all|liquid] §7- Leeg chunk (zonder Y = hele chunk)"));
        player.sendMessage(ChatUtil.colorize("§e/frun undo §7- Maak laatste fill/empty ongedaan"));
        player.sendMessage(ChatUtil.colorize("§e/frun jump §8| §e/frun starter §7- Overige modifier commando's"));
        player.sendMessage(ChatUtil.colorize("§b/modifiers §7- Beheer modifiers in jouw wereld"));
    }

    private void openWorldModifiersMenu(Player player, PlayerWorld pw) {
        ModifierManager mm = plugin.getModifierManager();
        List<ModifierInfo> all = new ArrayList<>(mm.getRegisteredModifiers());

        if (plugin.getBedrockManager() != null && plugin.getBedrockManager().isBedrock(player)) {
            FloodgatePlayer fg = FloodgateApi.getInstance().getPlayer(player.getUniqueId());
            if (fg != null) {
                SimpleForm.Builder builder = SimpleForm.builder()
                        .title("Wereld Modifiers: " + pw.getName())
                        .content("Tik op een C# modifier om deze toe te voegen of te verwijderen.\n(Updates worden centraal door FPixel geregeld.)");

                for (ModifierInfo info : all) {
                    boolean installed = pw.hasModifier(info.getId());
                    String status = installed ? "§a[ACTIEF - Tik om te verwijderen]" : "§7[Niet actief - Tik om toe te voegen]";
                    builder.button(info.getName() + " v" + info.getVersion() + "\n" + status);
                }

                builder.validResultHandler(resp -> {
                    int idx = resp.clickedButtonId();
                    if (idx >= 0 && idx < all.size()) {
                        ModifierInfo chosen = all.get(idx);
                        toggleModifier(player, pw, chosen);
                    }
                });
                fg.sendForm(builder.build());
                return;
            }
        }

        // Java GUI
        Inventory inv = Bukkit.createInventory(null, 54, ChatUtil.component(MENU_TITLE));
        ItemStack filler = new ItemBuilder(Material.GRAY_STAINED_GLASS_PANE).name(" ").build();
        for (int i = 0; i < 54; i++) inv.setItem(i, filler);

        Map<Integer, String> slotMap = new HashMap<>();
        int slot = 10;
        for (ModifierInfo info : all) {
            if (slot % 9 == 8) slot += 2;
            if (slot >= 44) break;

            boolean installed = pw.hasModifier(info.getId());
            Material mat = installed ? Material.EMERALD_BLOCK : Material.IRON_BLOCK;
            List<String> lore = new ArrayList<>();
            lore.add("§7ID: §f" + info.getId() + " §8| §7v" + info.getVersion());
            lore.add("§7Maker: §e" + info.getAuthor());
            lore.add("§7Crossplay: §bBedrock & Java");
            lore.add("");
            lore.add("§7" + info.getDescription());
            lore.add("");
            lore.add(installed ? "§a✔ Geïnstalleerd §8• §cKlik om te verwijderen" : "§e➕ Klik om toe te voegen");

            inv.setItem(slot, new ItemBuilder(mat)
                    .name((installed ? "§a§l" : "§f§l") + info.getName())
                    .lore(lore)
                    .build());
            slotMap.put(slot, info.getId());
            slot++;
        }

        openMenus.put(player.getUniqueId(), slotMap);
        openMenuWorldUid.put(player.getUniqueId(), pw.getUid());
        player.openInventory(inv);
    }

    private void toggleModifier(Player player, PlayerWorld pw, ModifierInfo info) {
        ModifierManager mm = plugin.getModifierManager();
        if (pw.hasModifier(info.getId())) {
            mm.removeModifier(pw.getUid(), info.getId());
            player.sendMessage(ChatUtil.colorize("§c✖ Modifier §f" + info.getName() + " §cverwijderd uit wereld §e" + pw.getName() + "§c."));
        } else {
            mm.installModifier(pw.getUid(), info.getId());
            player.sendMessage(ChatUtil.colorize("§a✔ Modifier §f" + info.getName() + " §atoegevoegd aan wereld §e" + pw.getName() + "§a!"));
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Map<Integer, String> slotMap = openMenus.get(player.getUniqueId());
        if (slotMap == null) return;

        event.setCancelled(true);
        String modId = slotMap.get(event.getRawSlot());
        String worldUid = openMenuWorldUid.get(player.getUniqueId());
        if (modId == null || worldUid == null) return;

        PlayerWorld pw = plugin.getPlayerWorldManager().getWorld(worldUid);
        ModifierInfo info = plugin.getModifierManager().getModifierInfo(modId);
        if (pw == null || info == null) return;

        toggleModifier(player, pw, info);
        Bukkit.getScheduler().runTask(plugin, () -> openWorldModifiersMenu(player, pw));
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        openMenus.remove(id);
        openMenuWorldUid.remove(id);
    }
}
