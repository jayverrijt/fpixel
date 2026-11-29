using FPixel.Modifiers.SDK;

namespace FPixel.Modifiers.FPixelFill;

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
            case "undo":
                HandleUndo(e.Player);
                break;
        }
    }

    private void HandleFill(PlayerInfo player, string[] args)
    {
        // startY en endY zijn VERPLICHT: /frun fill <startY> <endY> [blok] [all|safe|oneside]
        if (args.Length < 2)
        {
            Context.Players.SendMessage(player.Uuid, "§c§lCHUNK §8» §cGebruik: §e/frun fill <startY> <endY> [blok] [all|safe|oneside]");
            return;
        }

        int playerY = (int)Math.Floor(player.Location.Y);
        if (!TryParseY(args[0], playerY, out int fromY) || !TryParseY(args[1], playerY, out int toY))
        {
            Context.Players.SendMessage(player.Uuid, "§c§lCHUNK §8» §cOngeldige Y-waarden! startY en endY zijn verplicht (bijv. §e/frun fill 60 64 stone all§c).");
            return;
        }

        int minY = Math.Max(-64, Math.Min(fromY, toY));
        int maxY = Math.Min(319, Math.Max(fromY, toY));

        string material = "minecraft:stone";
        string mode = "all";

        for (int i = 2; i < args.Length; i++)
        {
            string a = args[i].ToLowerInvariant();
            if (a is "all" or "safe" or "oneside")
            {
                mode = a;
            }
            else
            {
                material = NormalizeBlockId(args[i]);
            }
        }

        int chunkX = (int)Math.Floor(player.Location.X) >> 4;
        int chunkZ = (int)Math.Floor(player.Location.Z) >> 4;
        int minX = chunkX << 4;
        int maxX = minX + 15;
        int minZ = chunkZ << 4;
        int maxZ = minZ + 15;

        var nonAir = Context.World.GetChunkNonAirBlocksAsync(chunkX, chunkZ, minY, maxY).GetAwaiter().GetResult();
        string GetBlock(int x, int y, int z) =>
            nonAir.TryGetValue((x, y, z), out var b) ? b : "minecraft:air";

        var snapshots = new List<SavedBlock>();
        int count = 0;
        int skipped = 0;

        if (mode == "oneside")
        {
            int seedX = Math.Max(minX, Math.Min(maxX, (int)Math.Floor(player.Location.X)));
            int seedZ = Math.Max(minZ, Math.Min(maxZ, (int)Math.Floor(player.Location.Z)));

            for (int y = minY; y <= maxY; y++)
            {
                int startX = seedX;
                int startZ = seedZ;
                if (!IsReplaceable(GetBlock(startX, y, startZ)))
                {
                    bool found = false;
                    for (int r = 1; r <= 3 && !found; r++)
                    {
                        for (int dx = -r; dx <= r && !found; dx++)
                        for (int dz = -r; dz <= r && !found; dz++)
                        {
                            int cx = seedX + dx, cz = seedZ + dz;
                            if (cx < minX || cx > maxX || cz < minZ || cz > maxZ) continue;
                            if (IsReplaceable(GetBlock(cx, y, cz)))
                            {
                                startX = cx;
                                startZ = cz;
                                found = true;
                            }
                        }
                    }
                    if (!found) continue;
                }

                var visited = new HashSet<(int, int)>();
                var queue = new Queue<(int X, int Z)>();
                visited.Add((startX, startZ));
                queue.Enqueue((startX, startZ));

                while (queue.Count > 0)
                {
                    var (cx, cz) = queue.Dequeue();
                    string current = GetBlock(cx, y, cz);
                    if (current.Equals("minecraft:bedrock", StringComparison.OrdinalIgnoreCase)) continue;
                    if (!current.Equals(material, StringComparison.OrdinalIgnoreCase))
                    {
                        snapshots.Add(new SavedBlock(cx, y, cz, current));
                        Context.World.SetBlock(cx, y, cz, material);
                        count++;
                    }

                    foreach (var (nx, nz) in new[] { (cx + 1, cz), (cx - 1, cz), (cx, cz + 1), (cx, cz - 1) })
                    {
                        if (nx < minX || nx > maxX || nz < minZ || nz > maxZ) continue;
                        if (!visited.Add((nx, nz))) continue;
                        if (IsReplaceable(GetBlock(nx, y, nz)))
                        {
                            queue.Enqueue((nx, nz));
                        }
                    }
                }
            }
        }
        else
        {
            bool safeMode = mode == "safe";
            for (int x = minX; x <= maxX; x++)
            for (int z = minZ; z <= maxZ; z++)
            for (int y = minY; y <= maxY; y++)
            {
                string current = GetBlock(x, y, z);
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

        _undoHistory[player.Uuid] = snapshots;
        Context.Players.SendMessage(player.Uuid, $"§a§lCHUNK §8» §aChunk [{chunkX}, {chunkZ}] gevuld met §e{material}§a (§b{mode}§a)!");
        Context.Players.SendMessage(player.Uuid, $"§7» §f{count} §7blokken geplaatst (Y={minY}..{maxY})" + (skipped > 0 ? $" §8| §e{skipped} behouden" : ""));
        Context.Players.SendMessage(player.Uuid, "§7» §eTyp §6/frun undo §eom dit ongedaan te maken.");
        Context.Players.PlaySound(player.Uuid, "minecraft:entity.player.levelup", 1.0f, 1.2f);
    }

    private void HandleUndo(PlayerInfo player)
    {
        if (!_undoHistory.TryGetValue(player.Uuid, out var snapshots) || snapshots.Count == 0) return;

        _undoHistory.Remove(player.Uuid);
        foreach (var snap in snapshots)
        {
            Context.World.SetBlock(snap.X, snap.Y, snap.Z, snap.BlockType);
        }

        Context.Players.SendMessage(player.Uuid, $"§a§lCHUNK §8» §aFill ongedaan gemaakt! §7({snapshots.Count} blokken hersteld)");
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

    private static string NormalizeBlockId(string input)
    {
        string clean = input.Trim().ToLowerInvariant();
        return clean.Contains(':') ? clean : "minecraft:" + clean;
    }

    private static bool IsReplaceable(string blockType) =>
        blockType is "minecraft:air" or "minecraft:cave_air" or "minecraft:void_air"
            or "minecraft:water" or "minecraft:lava" or "minecraft:short_grass" or "minecraft:tall_grass";
}
