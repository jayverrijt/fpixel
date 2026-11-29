using FPixel.Modifiers.SDK;

namespace FPixel.Modifiers.FPixelEmpty;

public sealed class FPixelEmptyModifier : FPixelModifierBase
{
    private readonly record struct SavedBlock(int X, int Y, int Z, string BlockType);
    private readonly Dictionary<string, List<SavedBlock>> _undoHistory = new();

    public override void OnCommand(ModifierCommandEvent e)
    {
        switch (e.Command.ToLowerInvariant())
        {
            case "empty":
                HandleEmpty(e.Player, e.Args);
                break;
            case "undo":
                HandleUndo(e.Player);
                break;
        }
    }

    private void HandleEmpty(PlayerInfo player, string[] args)
    {
        int playerY = (int)Math.Floor(player.Location.Y);
        int argIdx = 0;

        // startY en endY zijn OPTIONEEL: zonder Y-waarden wordt de hele chunk geleegd!
        int fromY = -64;
        int toY = 319;

        if (args.Length >= 2 && TryParseY(args[0], playerY, out int parsedFrom) && TryParseY(args[1], playerY, out int parsedTo))
        {
            fromY = parsedFrom;
            toY = parsedTo;
            argIdx = 2;
        }
        else if (args.Length >= 1 && TryParseY(args[0], playerY, out int singleY))
        {
            fromY = singleY;
            toY = singleY;
            argIdx = 1;
        }

        int minY = Math.Max(-64, Math.Min(fromY, toY));
        int maxY = Math.Min(319, Math.Max(fromY, toY));

        string mode = argIdx < args.Length ? args[argIdx].ToLowerInvariant() : "all";
        bool liquidOnly = mode == "liquid";

        int chunkX = (int)Math.Floor(player.Location.X) >> 4;
        int chunkZ = (int)Math.Floor(player.Location.Z) >> 4;

        var nonAir = Context.World.GetChunkNonAirBlocksAsync(chunkX, chunkZ, minY, maxY).GetAwaiter().GetResult();
        var snapshots = new List<SavedBlock>();
        int count = 0;

        foreach (var kv in nonAir)
        {
            var (x, y, z) = kv.Key;
            string current = kv.Value;
            if (current.Equals("minecraft:bedrock", StringComparison.OrdinalIgnoreCase)) continue;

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

        _undoHistory[player.Uuid] = snapshots;
        Context.Players.SendMessage(player.Uuid, $"§a§lCHUNK §8» §aChunk [{chunkX}, {chunkZ}] leeggemaakt ({count} blokken verwijderd, Y={minY}..{maxY})!");
        Context.Players.SendMessage(player.Uuid, "§7» §eTyp §6/frun undo §eom dit ongedaan te maken.");
        Context.Players.PlaySound(player.Uuid, "minecraft:entity.generic.explode", 0.5f, 1.4f);
    }

    private void HandleUndo(PlayerInfo player)
    {
        if (!_undoHistory.TryGetValue(player.Uuid, out var snapshots) || snapshots.Count == 0) return;

        _undoHistory.Remove(player.Uuid);
        foreach (var snap in snapshots)
        {
            Context.World.SetBlock(snap.X, snap.Y, snap.Z, snap.BlockType);
        }

        Context.Players.SendMessage(player.Uuid, $"§a§lCHUNK §8» §aEmpty ongedaan gemaakt! §7({snapshots.Count} blokken hersteld)");
        Context.Players.PlaySound(player.Uuid, "minecraft:block.anvil.use", 1.0f, 1.2f);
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
}
