using FPixel.Modifiers.SDK;

namespace FPixel.Modifiers.Examples;

public sealed class WelcomeStarterModifier : FPixelModifierBase
{
    public override void OnPlayerJoin(PlayerJoinEvent e)
    {
        string platformTag = e.Player.IsBedrock ? "§bBedrock" : "§aJava";
        Context.Players.SendTitle(e.Player.Uuid, "§6§lWelkom!", $"§7Je speelt op {platformTag} §8• §e/mod starter", 10, 50, 15);
        Context.Players.SendMessage(e.Player.Uuid, $"§6[WelcomeStarter] §eWelkom {e.Player.Name}! Typ §b/mod starter §eom je starter menu te openen.");
    }

    public override void OnCommand(ModifierCommandEvent e)
    {
        if (!e.Command.Equals("starter", StringComparison.OrdinalIgnoreCase)) return;

        var form = new FormDefinition
        {
            FormId = "welcome_starter_menu",
            Title = "Starter Kit Menu",
            Content = "Kies een starter kit (werkt op zowel Bedrock als Java!):",
            Buttons = new List<FormButton>
            {
                new("kit_miner", "Miner Kit", "minecraft:iron_pickaxe", "1x Iron Pickaxe, 16x Torch"),
                new("kit_explorer", "Explorer Kit", "minecraft:feather", "1x Feather, 8x Cooked Beef"),
                new("kit_speed", "Speed Boost", "minecraft:sugar", "Speed II voor 60 seconden")
            }
        };

        Context.Players.ShowForm(e.Player.Uuid, form);
    }

    public override void OnFormResponse(FormResponseEvent e)
    {
        if (e.FormId != "welcome_starter_menu" || e.Closed || string.IsNullOrEmpty(e.SelectedButtonId)) return;

        switch (e.SelectedButtonId)
        {
            case "kit_miner":
                Context.Players.GiveItem(e.Player.Uuid, "minecraft:iron_pickaxe", 1, "§bStarter Pickaxe");
                Context.Players.GiveItem(e.Player.Uuid, "minecraft:torch", 16);
                Context.Players.SendMessage(e.Player.Uuid, "§aJe hebt de Miner Kit ontvangen!");
                break;

            case "kit_explorer":
                Context.Players.GiveItem(e.Player.Uuid, "minecraft:feather", 1, "§bBoost Feather");
                Context.Players.GiveItem(e.Player.Uuid, "minecraft:cooked_beef", 8);
                Context.Players.SendMessage(e.Player.Uuid, "§aJe hebt de Explorer Kit ontvangen!");
                break;

            case "kit_speed":
                Context.Players.ApplyEffect(e.Player.Uuid, "SPEED", 1200, 1);
                Context.Players.SendMessage(e.Player.Uuid, "§bSpeed II geactiveerd voor 60 seconden!");
                break;
        }
    }
}
