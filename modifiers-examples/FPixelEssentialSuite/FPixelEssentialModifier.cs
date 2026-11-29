using FPixel.Modifiers.SDK;

namespace FPixel.Modifiers.Essential;

public sealed class FPixelEssentialModifier : FPixelModifierBase
{
    public override void OnPlayerJoin(PlayerJoinEvent e)
    {
        Context.Players.SendMessage(e.Player.Uuid, "§b[Essential] §fClient QoL actief! Typ §e/mod essential §fvoor Zoom, Fullbright & Coördinaten.");
    }

    public override void OnCommand(ModifierCommandEvent e)
    {
        if (e.Command.Equals("zoom", StringComparison.OrdinalIgnoreCase))
        {
            Context.Players.SetClientOption("fov", "30");
            Context.Players.SendActionBar(e.Player.Uuid, "§b🔍 Zoom geactiveerd (typ /mod zoomreset voor normaal)");
            return;
        }
        if (e.Command.Equals("zoomreset", StringComparison.OrdinalIgnoreCase))
        {
            Context.Players.SetClientOption("fov", "70");
            Context.Players.SendActionBar(e.Player.Uuid, "§7🔍 Zoom hersteld");
            return;
        }
        if (!e.Command.Equals("essential", StringComparison.OrdinalIgnoreCase)) return;

        var form = new FormDefinition
        {
            FormId = "fpixel_essential_menu",
            Title = "FPixel Essential QoL",
            Content = "Client-side Essential functies & optimalisaties:",
            Buttons = new List<FormButton>
            {
                new("toggle_fullbright", "Fullbright (Max Gamma)", "minecraft:glowstone", "Verlicht donkere grotten direct"),
                new("toggle_normal_gamma", "Normale Helderheid", "minecraft:lantern", "Zet helderheid terug naar standaard"),
                new("toggle_zoom", "Zoom Toggle (FOV 30)", "minecraft:spyglass", "Zoom in zoals OptiFine/Essential"),
                new("reset_fov", "Normale FOV (70)", "minecraft:glass", "Herstel FOV naar 70")
            }
        };
        Context.Players.ShowForm(e.Player.Uuid, form);
    }

    public override void OnFormResponse(FormResponseEvent e)
    {
        if (e.FormId != "fpixel_essential_menu" || e.Closed || string.IsNullOrEmpty(e.SelectedButtonId)) return;

        switch (e.SelectedButtonId)
        {
            case "toggle_fullbright":
                Context.Players.SetClientOption("gamma", "5.0");
                Context.Players.SendMessage(e.Player.Uuid, "§e☀ [Essential] §fFullbright geactiveerd!");
                break;
            case "toggle_normal_gamma":
                Context.Players.SetClientOption("gamma", "1.0");
                Context.Players.SendMessage(e.Player.Uuid, "§7☀ [Essential] §fNormale helderheid hersteld.");
                break;
            case "toggle_zoom":
                Context.Players.SetClientOption("fov", "30");
                Context.Players.SendMessage(e.Player.Uuid, "§b🔍 [Essential] §fZoom (FOV 30) actief!");
                break;
            case "reset_fov":
                Context.Players.SetClientOption("fov", "70");
                Context.Players.SendMessage(e.Player.Uuid, "§7🔍 [Essential] §fFOV hersteld naar 70.");
                break;
        }
    }
}
