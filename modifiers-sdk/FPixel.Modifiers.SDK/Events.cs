namespace FPixel.Modifiers.SDK;

public abstract class ModifierEvent
{
    public string WorldId { get; set; } = string.Empty;
    public bool Cancel { get; set; }
}

public sealed class TickEvent : ModifierEvent
{
    public long Tick { get; set; }
}

public sealed class PlayerJoinEvent : ModifierEvent
{
    public PlayerInfo Player { get; set; } = new();
}

public sealed class PlayerQuitEvent : ModifierEvent
{
    public PlayerInfo Player { get; set; } = new();
}

public sealed class BlockBreakEvent : ModifierEvent
{
    public PlayerInfo Player { get; set; } = new();
    public BlockPos Block { get; set; } = new("world", 0, 0, 0);
    public string BlockType { get; set; } = "minecraft:stone";
}

public sealed class BlockPlaceEvent : ModifierEvent
{
    public PlayerInfo Player { get; set; } = new();
    public BlockPos Block { get; set; } = new("world", 0, 0, 0);
    public string BlockType { get; set; } = "minecraft:stone";
}

public sealed class PlayerInteractEvent : ModifierEvent
{
    public PlayerInfo Player { get; set; } = new();
    public string Action { get; set; } = "RIGHT_CLICK_AIR"; // LEFT_CLICK_BLOCK, RIGHT_CLICK_BLOCK, RIGHT_CLICK_AIR
    public BlockPos? ClickedBlock { get; set; }
    public string? ClickedBlockType { get; set; }
    public string ItemType { get; set; } = "minecraft:air";
}

public sealed class EntityDamageEvent : ModifierEvent
{
    public PlayerInfo? VictimPlayer { get; set; }
    public PlayerInfo? AttackerPlayer { get; set; }
    public string VictimType { get; set; } = "minecraft:player";
    public double Damage { get; set; }
    public string Cause { get; set; } = "ENTITY_ATTACK";
}

public sealed class PlayerChatEvent : ModifierEvent
{
    public PlayerInfo Player { get; set; } = new();
    public string Message { get; set; } = string.Empty;
}

public sealed class ModifierCommandEvent : ModifierEvent
{
    public PlayerInfo Player { get; set; } = new();
    public string Command { get; set; } = string.Empty;
    public string[] Args { get; set; } = Array.Empty<string>();
}

public sealed class FormResponseEvent : ModifierEvent
{
    public PlayerInfo Player { get; set; } = new();
    public string FormId { get; set; } = string.Empty;
    public string? SelectedButtonId { get; set; }
    public bool Closed { get; set; }
}
