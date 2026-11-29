using System.Text.Json;
using System.Text.Json.Serialization;

namespace FPixel.Modifiers.Host;

public sealed class HostRequest
{
    [JsonPropertyName("type")]
    public string Type { get; set; } = string.Empty;

    [JsonPropertyName("requestId")]
    public string RequestId { get; set; } = string.Empty;

    [JsonPropertyName("worldId")]
    public string WorldId { get; set; } = string.Empty;

    [JsonPropertyName("modifierId")]
    public string ModifierId { get; set; } = string.Empty;

    [JsonPropertyName("packagePath")]
    public string PackagePath { get; set; } = string.Empty;

    [JsonPropertyName("storageDir")]
    public string StorageDir { get; set; } = string.Empty;

    [JsonPropertyName("eventType")]
    public string EventType { get; set; } = string.Empty;

    [JsonPropertyName("payload")]
    public JsonElement Payload { get; set; }

    [JsonPropertyName("result")]
    public string? Result { get; set; }
}

public sealed class HostResponse
{
    [JsonPropertyName("type")]
    public string Type { get; set; } = "response";

    [JsonPropertyName("requestId")]
    public string RequestId { get; set; } = string.Empty;

    [JsonPropertyName("ok")]
    public bool Ok { get; set; } = true;

    [JsonPropertyName("cancel")]
    public bool Cancel { get; set; }

    [JsonPropertyName("actions")]
    public List<HostAction> Actions { get; set; } = new();

    [JsonPropertyName("error")]
    public string? Error { get; set; }
}

public sealed class HostAction
{
    [JsonPropertyName("action")]
    public string Action { get; set; } = string.Empty;

    [JsonPropertyName("worldId")]
    public string WorldId { get; set; } = string.Empty;

    [JsonPropertyName("params")]
    public Dictionary<string, object?> Params { get; set; } = new();
}
