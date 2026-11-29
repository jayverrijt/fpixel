using FPixel.Modifiers.SDK;

namespace FPixel.Modifiers.Examples;

public sealed class DoubleJumpModifier : FPixelModifierBase
{
    private readonly Dictionary<string, long> _cooldowns = new();

    public override void OnPlayerInteract(PlayerInteractEvent e)
    {
        if (!e.ItemType.Equals("minecraft:feather", StringComparison.OrdinalIgnoreCase)) return;
        if (!e.Action.StartsWith("RIGHT_CLICK", StringComparison.OrdinalIgnoreCase)) return;

        TriggerLeap(e.Player);
    }

    public override void OnCommand(ModifierCommandEvent e)
    {
        if (e.Command.Equals("jump", StringComparison.OrdinalIgnoreCase))
        {
            TriggerLeap(e.Player);
        }
    }

    private void TriggerLeap(PlayerInfo player)
    {
        long now = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        if (_cooldowns.TryGetValue(player.Uuid, out long last) && now - last < 1500)
        {
            Context.Players.SendActionBar(player.Uuid, "§c⏳ DoubleJump cooldown...");
            return;
        }
        _cooldowns[player.Uuid] = now;

        double yawRad = player.Location.Yaw * Math.PI / 180.0;
        double vx = -Math.Sin(yawRad) * 0.9;
        double vz = Math.Cos(yawRad) * 0.9;

        Context.Players.SetVelocity(player.Uuid, vx, 0.85, vz);
        Context.Players.PlaySound(player.Uuid, "minecraft:entity.ender_dragon.flap", 0.8f, 1.4f);
        Context.World.SpawnParticle(player.Location.X, player.Location.Y, player.Location.Z, "minecraft:cloud", 14, 0.3, 0.1, 0.3);
        Context.Players.SendActionBar(player.Uuid, "§b✦ Boost!");
    }
}
