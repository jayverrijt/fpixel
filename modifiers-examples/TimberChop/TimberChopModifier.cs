using FPixel.Modifiers.SDK;

namespace FPixel.Modifiers.Examples;

public sealed class TimberChopModifier : FPixelModifierBase
{
    private static readonly HashSet<string> Logs = new(StringComparer.OrdinalIgnoreCase)
    {
        "minecraft:oak_log", "minecraft:spruce_log", "minecraft:birch_log",
        "minecraft:jungle_log", "minecraft:acacia_log", "minecraft:dark_oak_log",
        "minecraft:mangrove_log", "minecraft:cherry_log", "minecraft:pale_oak_log",
        "minecraft:crimson_stem", "minecraft:warped_stem"
    };

    public override void OnBlockBreak(BlockBreakEvent e)
    {
        if (!Logs.Contains(e.BlockType)) return;
        if (!e.Player.HeldItem.EndsWith("_axe", StringComparison.OrdinalIgnoreCase)) return;

        int felled = 0;
        for (int dy = 1; dy <= 16; dy++)
        {
            int ny = e.Block.Y + dy;
            string above = Context.World.GetBlockAsync(e.Block.X, ny, e.Block.Z).GetAwaiter().GetResult();
            if (!above.Equals(e.BlockType, StringComparison.OrdinalIgnoreCase)) break;

            Context.World.BreakBlockNaturally(e.Block.X, ny, e.Block.Z, e.Player.HeldItem);
            Context.World.SpawnParticle(e.Block.X + 0.5, ny + 0.5, e.Block.Z + 0.5, "minecraft:cloud", 3);
            felled++;
        }

        if (felled > 0)
        {
            Context.Players.PlaySound(e.Player.Uuid, "minecraft:block.wood.break", 1.0f, 0.8f);
            Context.Players.SendActionBar(e.Player.Uuid, $"§6🪓 Timber! §f+{felled} stammen omgehakt");
        }
    }
}
