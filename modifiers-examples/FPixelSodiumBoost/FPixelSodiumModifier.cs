using FPixel.Modifiers.SDK;

namespace FPixel.Modifiers.Sodium;

public sealed class FPixelSodiumModifier : FPixelModifierBase
{
    public override void OnPlayerJoin(PlayerJoinEvent e)
    {
        ApplyBalancedProfile(e.Player.Uuid, silent: true);
        Context.Players.SendActionBar(e.Player.Uuid, "§a⚡ Sodium FPS Boost actief (Balanced)");
    }

    public override void OnCommand(ModifierCommandEvent e)
    {
        if (!e.Command.Equals("sodium", StringComparison.OrdinalIgnoreCase) &&
            !e.Command.Equals("fps", StringComparison.OrdinalIgnoreCase))
            return;

        var form = new FormDefinition
        {
            FormId = "fpixel_sodium_menu",
            Title = "FPixel Sodium FPS Boost",
            Content = "Kies een client-side performance profiel (geïnspireerd door Sodium):",
            Buttons = new List<FormButton>
            {
                new("profile_ultra", "Ultra FPS (Max Performance)", "minecraft:sugar", "Minimale particles, korte entity distance, snelle wolken"),
                new("profile_balanced", "Balanced (Aanbevolen)", "minecraft:emerald", "Gebalanceerde graphics + hoge FPS"),
                new("profile_fancy", "Quality (Mooie Graphics)", "minecraft:diamond", "Volledige particles & entity distance")
            }
        };
        Context.Players.ShowForm(e.Player.Uuid, form);
    }

    public override void OnFormResponse(FormResponseEvent e)
    {
        if (e.FormId != "fpixel_sodium_menu" || e.Closed || string.IsNullOrEmpty(e.SelectedButtonId)) return;

        switch (e.SelectedButtonId)
        {
            case "profile_ultra":
                Context.Players.SetClientOption("particles", "MINIMAL");
                Context.Players.SetClientOption("clouds", "FAST");
                Context.Players.SetClientOption("entityDistance", "0.5");
                Context.Players.SetClientOption("graphics", "FAST");
                Context.Players.SetClientOption("maxFps", "260");
                Context.Players.SendMessage(e.Player.Uuid, "§a⚡ [Sodium] §fProfiel ingesteld op §eUltra FPS§f!");
                break;

            case "profile_balanced":
                ApplyBalancedProfile(e.Player.Uuid, silent: false);
                break;

            case "profile_fancy":
                Context.Players.SetClientOption("particles", "ALL");
                Context.Players.SetClientOption("clouds", "FANCY");
                Context.Players.SetClientOption("entityDistance", "1.0");
                Context.Players.SetClientOption("graphics", "FANCY");
                Context.Players.SendMessage(e.Player.Uuid, "§b✦ [Sodium] §fProfiel ingesteld op §eQuality§f!");
                break;
        }
    }

    private void ApplyBalancedProfile(string uuid, bool silent)
    {
        Context.Players.SetClientOption("particles", "DECREASED");
        Context.Players.SetClientOption("clouds", "FAST");
        Context.Players.SetClientOption("entityDistance", "0.75");
        Context.Players.SetClientOption("maxFps", "260");
        if (!silent)
        {
            Context.Players.SendMessage(uuid, "§a⚡ [Sodium] §fProfiel ingesteld op §eBalanced§f!");
        }
    }
}
