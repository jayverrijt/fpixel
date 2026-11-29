using System.Collections.Concurrent;
using System.Text.Json;
using FPixel.Modifiers.SDK;

namespace FPixel.Modifiers.Host;

public sealed class HostContext : IModifierContext, IWorldApi, IPlayerApi, IModifierLogger, IModifierStorage
{
    private readonly Action<HostAction> _enqueueAction;
    private readonly Action<string, string, string, string> _logAction;
    private readonly Func<string, string, int, int, int, Task<string>> _getBlockFunc;
    private readonly Func<string, int, int, int, int, Task<Dictionary<(int X, int Y, int Z), string>>> _getChunkFunc;
    private readonly string _storageFile;
    private readonly ConcurrentDictionary<string, string> _storageData = new();

    public string WorldId { get; }
    public string ModifierId { get; }
    public IWorldApi World => this;
    public IPlayerApi Players => this;
    public IModifierLogger Logger => this;
    public IModifierStorage Storage => this;

    public HostContext(
        string worldId,
        string modifierId,
        string storageDir,
        Action<HostAction> enqueueAction,
        Action<string, string, string, string> logAction,
        Func<string, string, int, int, int, Task<string>> getBlockFunc,
        Func<string, int, int, int, int, Task<Dictionary<(int X, int Y, int Z), string>>> getChunkFunc)
    {
        WorldId = worldId;
        ModifierId = modifierId;
        _enqueueAction = enqueueAction;
        _logAction = logAction;
        _getBlockFunc = getBlockFunc;
        _getChunkFunc = getChunkFunc;

        Directory.CreateDirectory(storageDir);
        _storageFile = Path.Combine(storageDir, $"{Sanitize(worldId)}_{Sanitize(modifierId)}.json");
        LoadStorage();
    }

    private static string Sanitize(string input) =>
        string.Join("_", input.Split(Path.GetInvalidFileNameChars()));

    private void LoadStorage()
    {
        if (!File.Exists(_storageFile)) return;
        try
        {
            var json = File.ReadAllText(_storageFile);
            var dict = JsonSerializer.Deserialize<Dictionary<string, string>>(json);
            if (dict != null)
            {
                foreach (var kv in dict) _storageData[kv.Key] = kv.Value;
            }
        }
        catch { }
    }

    private void SaveStorage()
    {
        try
        {
            var json = JsonSerializer.Serialize(_storageData.ToDictionary(k => k.Key, v => v.Value));
            File.WriteAllText(_storageFile, json);
        }
        catch { }
    }

    private void Emit(string action, Dictionary<string, object?> parameters)
    {
        _enqueueAction(new HostAction
        {
            Action = action,
            WorldId = WorldId,
            Params = parameters
        });
    }

    // IWorldApi
    public void SetBlock(int x, int y, int z, string blockType) =>
        Emit("setBlock", new() { ["x"] = x, ["y"] = y, ["z"] = z, ["blockType"] = blockType });

    public void BreakBlockNaturally(int x, int y, int z, string? toolItem = null) =>
        Emit("breakBlockNaturally", new() { ["x"] = x, ["y"] = y, ["z"] = z, ["toolItem"] = toolItem });

    public Task<string> GetBlockAsync(int x, int y, int z) =>
        _getBlockFunc(WorldId, ModifierId, x, y, z);

    public Task<Dictionary<(int X, int Y, int Z), string>> GetChunkNonAirBlocksAsync(int chunkX, int chunkZ, int minY, int maxY) =>
        _getChunkFunc(WorldId, chunkX, chunkZ, minY, maxY);

    public void SpawnEntity(double x, double y, double z, string entityType) =>
        Emit("spawnEntity", new() { ["x"] = x, ["y"] = y, ["z"] = z, ["entityType"] = entityType });

    public void DropItem(double x, double y, double z, string itemType, int amount = 1) =>
        Emit("dropItem", new() { ["x"] = x, ["y"] = y, ["z"] = z, ["itemType"] = itemType, ["amount"] = amount });

    public void StrikeLightning(double x, double y, double z, bool effectOnly = false) =>
        Emit("strikeLightning", new() { ["x"] = x, ["y"] = y, ["z"] = z, ["effectOnly"] = effectOnly });

    public void CreateExplosion(double x, double y, double z, float power = 2.0f, bool setFire = false, bool breakBlocks = true) =>
        Emit("createExplosion", new() { ["x"] = x, ["y"] = y, ["z"] = z, ["power"] = power, ["setFire"] = setFire, ["breakBlocks"] = breakBlocks });

    public void PlaySound(double x, double y, double z, string sound, float volume = 1.0f, float pitch = 1.0f) =>
        Emit("playWorldSound", new() { ["x"] = x, ["y"] = y, ["z"] = z, ["sound"] = sound, ["volume"] = volume, ["pitch"] = pitch });

    public void SpawnParticle(double x, double y, double z, string particle, int count = 10, double offsetX = 0.2, double offsetY = 0.2, double offsetZ = 0.2) =>
        Emit("spawnParticle", new() { ["x"] = x, ["y"] = y, ["z"] = z, ["particle"] = particle, ["count"] = count, ["offsetX"] = offsetX, ["offsetY"] = offsetY, ["offsetZ"] = offsetZ });

    public void SetTime(long time) =>
        Emit("setTime", new() { ["time"] = time });

    public void BroadcastMessage(string message) =>
        Emit("broadcastMessage", new() { ["message"] = message });

    // IPlayerApi
    public void SendMessage(string playerUuid, string message) =>
        Emit("sendMessage", new() { ["playerUuid"] = playerUuid, ["message"] = message });

    public void SendActionBar(string playerUuid, string message) =>
        Emit("sendActionBar", new() { ["playerUuid"] = playerUuid, ["message"] = message });

    public void SendTitle(string playerUuid, string title, string subtitle = "", int fadeInTicks = 10, int stayTicks = 40, int fadeOutTicks = 10) =>
        Emit("sendTitle", new() { ["playerUuid"] = playerUuid, ["title"] = title, ["subtitle"] = subtitle, ["fadeIn"] = fadeInTicks, ["stay"] = stayTicks, ["fadeOut"] = fadeOutTicks });

    public void ShowForm(string playerUuid, FormDefinition form) =>
        Emit("showForm", new() { ["playerUuid"] = playerUuid, ["form"] = form });

    public void GiveItem(string playerUuid, string itemType, int amount = 1, string? displayName = null) =>
        Emit("giveItem", new() { ["playerUuid"] = playerUuid, ["itemType"] = itemType, ["amount"] = amount, ["displayName"] = displayName });

    public void Teleport(string playerUuid, double x, double y, double z, float? yaw = null, float? pitch = null) =>
        Emit("teleport", new() { ["playerUuid"] = playerUuid, ["x"] = x, ["y"] = y, ["z"] = z, ["yaw"] = yaw, ["pitch"] = pitch });

    public void ApplyEffect(string playerUuid, string effectType, int durationTicks, int amplifier = 0) =>
        Emit("applyEffect", new() { ["playerUuid"] = playerUuid, ["effectType"] = effectType, ["duration"] = durationTicks, ["amplifier"] = amplifier });

    public void SetVelocity(string playerUuid, double vx, double vy, double vz) =>
        Emit("setVelocity", new() { ["playerUuid"] = playerUuid, ["vx"] = vx, ["vy"] = vy, ["vz"] = vz });

    public void PlaySound(string playerUuid, string sound, float volume = 1.0f, float pitch = 1.0f) =>
        Emit("playPlayerSound", new() { ["playerUuid"] = playerUuid, ["sound"] = sound, ["volume"] = volume, ["pitch"] = pitch });

    public void SetGameMode(string playerUuid, string gameMode) =>
        Emit("setGameMode", new() { ["playerUuid"] = playerUuid, ["gameMode"] = gameMode });

    public void SetClientOption(string option, string value) =>
        Emit("setClientOption", new() { ["option"] = option, ["value"] = value });

    // IModifierLogger
    public void Info(string message) => _logAction("INFO", WorldId, ModifierId, message);
    public void Warn(string message) => _logAction("WARN", WorldId, ModifierId, message);
    public void Error(string message) => _logAction("ERROR", WorldId, ModifierId, message);

    // IModifierStorage
    public string? Get(string key) => _storageData.TryGetValue(key, out var val) ? val : null;
    public void Set(string key, string value)
    {
        _storageData[key] = value;
        SaveStorage();
    }
    public void Remove(string key)
    {
        _storageData.TryRemove(key, out _);
        SaveStorage();
    }
}
