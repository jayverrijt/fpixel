using System.Text.Json.Serialization;

namespace FPixel.Modifiers.SDK;

public sealed class ModifierManifest
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = string.Empty;

    [JsonPropertyName("name")]
    public string Name { get; set; } = string.Empty;

    [JsonPropertyName("version")]
    public string Version { get; set; } = "1.0.0";

    [JsonPropertyName("author")]
    public string Author { get; set; } = "Community";

    [JsonPropertyName("description")]
    public string Description { get; set; } = string.Empty;

    [JsonPropertyName("entryAssembly")]
    public string EntryAssembly { get; set; } = string.Empty;

    [JsonPropertyName("entryType")]
    public string EntryType { get; set; } = string.Empty;

    [JsonPropertyName("bedrockCompatible")]
    public bool BedrockCompatible { get; set; } = true;

    [JsonPropertyName("javaCompatible")]
    public bool JavaCompatible { get; set; } = true;

    [JsonPropertyName("categories")]
    public List<string> Categories { get; set; } = new() { "Gameplay" };

    [JsonPropertyName("scope")]
    public string Scope { get; set; } = "both"; // "client", "server", "both"

    [JsonPropertyName("targetVersion")]
    public string TargetVersion { get; set; } = "26.3";

    [JsonPropertyName("minSdkVersion")]
    public string MinSdkVersion { get; set; } = "1.0.0";
}

public record BlockPos(string World, int X, int Y, int Z);

public record Location(string World, double X, double Y, double Z, float Yaw = 0f, float Pitch = 0f);

public enum PlatformClient
{
    Java,
    Bedrock
}

public sealed class PlayerInfo
{
    public string Uuid { get; set; } = string.Empty;
    public string Name { get; set; } = string.Empty;
    public bool IsBedrock { get; set; }
    public PlatformClient Platform => IsBedrock ? PlatformClient.Bedrock : PlatformClient.Java;
    public Location Location { get; set; } = new("world", 0, 64, 0);
    public double Health { get; set; } = 20.0;
    public int FoodLevel { get; set; } = 20;
    public string GameMode { get; set; } = "SURVIVAL";
    public bool IsSneaking { get; set; }
    public string HeldItem { get; set; } = "minecraft:air";
}

/// <summary>
/// Cross-platform interactive menu/form definition.
/// Renders as a Cumulus SimpleForm on Bedrock and a Chest Inventory GUI on Java.
/// </summary>
public sealed class FormDefinition
{
    public string FormId { get; set; } = Guid.NewGuid().ToString("N");
    public string Title { get; set; } = "Modifier Menu";
    public string Content { get; set; } = string.Empty;
    public List<FormButton> Buttons { get; set; } = new();
}

public sealed class FormButton
{
    public string Id { get; set; } = string.Empty;
    public string Text { get; set; } = string.Empty;
    public string IconMaterial { get; set; } = "minecraft:paper";
    public List<string> Lore { get; set; } = new();

    public FormButton() { }

    public FormButton(string id, string text, string iconMaterial = "minecraft:paper", params string[] lore)
    {
        Id = id;
        Text = text;
        IconMaterial = iconMaterial;
        Lore = lore.ToList();
    }
}
