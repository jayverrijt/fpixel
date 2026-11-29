using FPixel.Modifiers.SDK;

namespace FPixel.Modifiers.Examples;

public sealed class VeinMinerModifier : FPixelModifierBase
{
    private static readonly HashSet<string> Ores = new(StringComparer.OrdinalIgnoreCase)
    {
        "minecraft:coal_ore", "minecraft:deepslate_coal_ore",
        "minecraft:iron_ore", "minecraft:deepslate_iron_ore",
        "minecraft:copper_ore", "minecraft:deepslate_copper_ore",
        "minecraft:gold_ore", "minecraft:deepslate_gold_ore",
        "minecraft:redstone_ore", "minecraft:deepslate_redstone_ore",
        "minecraft:emerald_ore", "minecraft:deepslate_emerald_ore",
        "minecraft:lapis_ore", "minecraft:deepslate_lapis_ore",
        "minecraft:diamond_ore", "minecraft:deepslate_diamond_ore",
        "minecraft:nether_gold_ore", "minecraft:nether_quartz_ore",
        "minecraft:ancient_debris"
    };

    public override void OnBlockBreak(BlockBreakEvent e)
    {
        if (!e.Player.IsSneaking) return;
        if (!Ores.Contains(e.BlockType)) return;

        // Vein-mine 3x3x3 neighborhood around broken ore for fast cross-platform mining
        int count = 0;
        for (int dx = -1; dx <= 1; dx++)
        for (int dy = -1; dy <= 1; dy++)
        for (int dz = -1; dz <= 1; dz++)
        {
            if (dx == 0 && dy == 0 && dz == 0) continue;
            int nx = e.Block.X + dx;
            int ny = e.Block.Y + dy;
            int nz = e.Block.Z + dz;
            string neighbor = Context.World.GetBlockAsync(nx, ny, nz).GetAwaiter().GetResult();
            if (neighbor.Equals(e.BlockType, StringComparison.OrdinalIgnoreCase))
            {
                Context.World.BreakBlockNaturally(nx, ny, nz, e.Player.HeldItem);
                Context.World.SpawnParticle(nx + 0.5, ny + 0.5, nz + 0.5, "minecraft:happy_villager", 4);
                count++;
                if (count >= 24) break;
            }
        }

        if (count > 0)
        {
            Context.Players.SendActionBar(e.Player.Uuid, $"§a⛏ VeinMiner: §f+{count} extra blokken!");
        }
    }
}
