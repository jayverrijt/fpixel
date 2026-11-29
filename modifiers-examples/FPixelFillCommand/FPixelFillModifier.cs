using FPixel.Modifiers.SDK;

namespace FPixel.Modifiers.FPixelFillCommand;

public sealed class FPixelFillModifier : FPixelModifierBase
{
    private readonly record struct SavedBlock(int X, int Y, int Z, string BlockType);
    private readonly Dictionary<string, List<SavedBlock>> _undoHistory = new();

    public override void OnCommand(ModifierCommandEvent e)
    {
        switch (e.Command.ToLowerInvariant())
        {
            case "fill":
                HandleFill(e.Player, e.Args);
                break;
            case "empty":
                HandleEmpty(e.Player, e.Args);
                break;
            case "undo":
                HandleUndo(e.Player);
                break;
            case "fillmenu":
                OpenFillMenu(e.Player);
                break;
        }
    }

    private void HandleFill(PlayerInfo player, string[] args)
    {
        if (args.Length < 2)
        {
            Context.Players.SendMessage(player.Uuid, "§c§lCHUNK §8» §cGebruik: §e/mod fill <startY> <endY> [blok] [all|safe]");
            return;
        }

        int playerY = (int)Math.Floor(player.Location.Y);
        if (!TryParseY(args[0], playerY, out int fromY) || !TryParseY(args[1], playerY, out int toY))
        {
            Context.Players.SendMessage(player.Uuid, "§c§lCHUNK §8» §cOngeldige Y-waarden! Gebruik getallen of ~ (bijv. ~ ~-1)");
            return;
        }

        int minY = Math.Max(-64, Math.Min(fromY, toY));
        int maxY = Math.Min(319, Math.Max(fromY, toY));
        if (maxY - minY > 32)
        {
            Context.Players.SendMessage(player.Uuid, "§c§lCHUNK §8» §cMaximaal 32 lagen per keer toegestaan.");
            return;
        }

        string material = args.Length >= 3 ? NormalizeBlockId(args[2]) : "minecraft:stone";
        string mode = args.Length >= 4 ? args[3].ToLowerInvariant() : "all";
        bool safeMode = mode == "safe";

        int chunkX = (int)Math.Floor(player.Location.X) >> 4;
        int chunkZ = (int)Math.Floor(player.Location.Z) >> 4;
        int minX = chunkX << 4;
        int minZ = chunkZ << 4;

        var snapshots = new List<SavedBlock>();
        int count = 0;
        int skipped = 0;

        for (int x = minX; x < minX + 16; x++)
        {
            for (int z = minZ; z < minZ + 16; z++)
            {
                for (int y = minY; y <= maxY; y++)
                {
                    string current = Context.World.GetBlockAsync(x, y, z).GetAwaiter().GetResult();
                    if (current.Equals("minecraft:bedrock", StringComparison.OrdinalIgnoreCase)) continue;

                    if (safeMode && !IsReplaceable(current))
                    {
                        skipped++;
                        continue;
                    }

                    if (!current.Equals(material, StringComparison.OrdinalIgnoreCase))
                    {
                        snapshots.Add(new SavedBlock(x, y, z, current));
                        Context.World.SetBlock(x, y, z, material);
                        count++;
                    }
                }
            }
        }

        _undoHistory[player.Uuid] = snapshots;
        Context.Players.SendMessage(player.Uuid, $"§a§lCHUNK §8» §aChunk [{chunkX}, {chunkZ}] gevuld met §e{material}§a!");
        Context.Players.SendMessage(player.Uuid, $"§7» §f{count} §7blokken geplaatst (Y={minY}..{maxY})" + (safeMode ? $" §8| §e{skipped} behouden" : ""));
        Context.Players.SendMessage(player.Uuid, "§7» §eTyp §6/mod undo §eom dit ongedaan te maken.");
        Context.Players.PlaySound(player.Uuid, "minecraft:entity.player.levelup", 1.0f, 1.2f);
    }

    private void HandleEmpty(PlayerInfo player, string[] args)
    {
        if (args.Length < 2)
        {
            Context.Players.SendMessage(player.Uuid, "§c§lCHUNK §8» §cGebruik: §e/mod empty <startY> <endY> [all|liquid]");
            return;
        }

        int playerY = (int)Math.Floor(player.Location.Y);
        if (!TryParseY(args[0], playerY, out int fromY) || !TryParseY(args[1], playerY, out int toY))
        {
            Context.Players.SendMessage(player.Uuid, "§c§lCHUNK §8» §cOngeldige Y-waarden!");
            return;
        }

        int minY = Math.Max(-64, Math.Min(fromY, toY));
        int maxY = Math.Min(319, Math.Max(fromY, toY));
        if (maxY - minY > 32)
        {
            Context.Players.SendMessage(player.Uuid, "§c§lCHUNK §8» §cMaximaal 32 lagen per keer toegestaan.");
            return;
        }

        bool liquidOnly = args.Length >= 3 && args[2].Equals("liquid", StringComparison.OrdinalIgnoreCase);

        int chunkX = (int)Math.Floor(player.Location.X) >> 4;
        int chunkZ = (int)Math.Floor(player.Location.Z) >> 4;
        int minX = chunkX << 4;
        int minZ = chunkZ << 4;

        var snapshots = new List<SavedBlock>();
        int count = 0;

        for (int x = minX; x < minX + 16; x++)
        {
            for (int z = minZ; z < minZ + 16; z++)
            {
                for (int y = minY; y <= maxY; y++)
                {
                    string current = Context.World.GetBlockAsync(x, y, z).GetAwaiter().GetResult();
                    if (current.Equals("minecraft:bedrock", StringComparison.OrdinalIgnoreCase)) continue;
                    if (current.Equals("minecraft:air", StringComparison.OrdinalIgnoreCase)) continue;

                    if (liquidOnly &&
                        !current.Equals("minecraft:water", StringComparison.OrdinalIgnoreCase) &&
                        !current.Equals("minecraft:lava", StringComparison.OrdinalIgnoreCase))
                    {
                        continue;
                    }

                    snapshots.Add(new SavedBlock(x, y, z, current));
                    Context.World.SetBlock(x, y, z, "minecraft:air");
                    count++;
                }
            }
        }

        _undoHistory[player.Uuid] = snapshots;
        Context.Players.SendMessage(player.Uuid, $"§a§lCHUNK §8» §aChunk [{chunkX}, {chunkZ}] leeggemaakt ({count} blokken verwijderd, Y={minY}..{maxY})!");
        Context.Players.SendMessage(player.Uuid, "§7» §eTyp §6/mod undo §eom dit ongedaan te maken.");
        Context.Players.PlaySound(player.Uuid, "minecraft:entity.generic.explode", 0.5f, 1.4f);
    }

    private void HandleUndo(PlayerInfo player)
    {
        if (!_undoHistory.TryGetValue(player.Uuid, out var snapshots) || snapshots.Count == 0)
        {
            Context.Players.SendMessage(player.Uuid, "§c§lCHUNK §8» §cGeen eerdere actie gevonden om ongedaan te maken!");
            return;
        }

        _undoHistory.Remove(player.Uuid);
        foreach (var snap in snapshots)
        {
            Context.World.SetBlock(snap.X, snap.Y, snap.Z, snap.BlockType);
        }

        Context.Players.SendMessage(player.Uuid, $"§a§lCHUNK §8» §aLaatste chunk actie hersteld! §7({snapshots.Count} blokken)");
        Context.Players.PlaySound(player.Uuid, "minecraft:block.anvil.use", 1.0f, 1.2f);
    }

    private void OpenFillMenu(PlayerInfo player)
    {
        var form = new FormDefinition
        {
            FormId = "fpixel_fill_menu",
            Title = "FPixel Fill Command",
            Content = "Snelle chunk acties op jouw huidige locatie (Bedrock & Java):",
            Buttons = new List<FormButton>
            {
                new("fill_stone_floor", "Fill Stone Floor (Y-1)", "minecraft:stone", "Vult 1 laag onder je met Stone"),
                new("fill_grass_floor", "Fill Grass Floor (Y-1)", "minecraft:grass_block", "Vult 1 laag onder je met Grass"),
                new("empty_above", "Empty Chunk (Y..Y+8)", "minecraft:barrier", "Maakt 8 lagen boven je leeg"),
                new("undo_last", "Undo Laatste Actie", "minecraft:arrow", "Herstelt de vorige fill/empty")
            }
        };
        Context.Players.ShowForm(player.Uuid, form);
    }

    public override void OnFormResponse(FormResponseEvent e)
    {
        if (e.FormId != "fpixel_fill_menu" || e.Closed || string.IsNullOrEmpty(e.SelectedButtonId)) return;

        switch (e.SelectedButtonId)
        {
            case "fill_stone_floor":
                HandleFill(e.Player, new[] { "~-1", "~-1", "stone", "all" });
                break;
            case "fill_grass_floor":
                HandleFill(e.Player, new[] { "~-1", "~-1", "grass_block", "all" });
                break;
            case "empty_above":
                HandleEmpty(e.Player, new[] { "~", "~8", "all" });
                break;
            case "undo_last":
                HandleUndo(e.Player);
                break;
        }
    }

    private static bool TryParseY(string token, int playerY, out int y)
    {
        if (token == "~")
        {
            y = playerY;
            return true;
        }
        if (token.StartsWith("~") && int.TryParse(token.Substring(1), out int offset))
        {
            y = playerY + offset;
            return true;
        }
        return int.TryParse(token, out y);
    }

    private static string NormalizeBlockId(string input)
    {
        string clean = input.Trim().ToLowerInvariant();
        return clean.Contains(':') ? clean : "minecraft:" + clean;
    }

    private static bool IsReplaceable(string blockType) =>
        blockType is "minecraft:air" or "minecraft:cave_air" or "minecraft:void_air"
            or "minecraft:water" or "minecraft:lava" or "minecraft:short_grass" or "minecraft:tall_grass";
}
