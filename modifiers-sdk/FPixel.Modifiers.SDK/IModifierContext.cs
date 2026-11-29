namespace FPixel.Modifiers.SDK;

/// <summary>
/// Cross-platform runtime context provided to every C# modifier instance.
/// All methods work seamlessly on both Paper (Java + Bedrock via Geyser/Floodgate) and Local Client Mod.
/// </summary>
public interface IModifierContext
{
    string WorldId { get; }
    string ModifierId { get; }
    IWorldApi World { get; }
    IPlayerApi Players { get; }
    IModifierLogger Logger { get; }
    IModifierStorage Storage { get; }
}

public interface IWorldApi
{
    void SetBlock(int x, int y, int z, string blockType);
    void BreakBlockNaturally(int x, int y, int z, string? toolItem = null);
    Task<string> GetBlockAsync(int x, int y, int z);
    Task<Dictionary<(int X, int Y, int Z), string>> GetChunkNonAirBlocksAsync(int chunkX, int chunkZ, int minY, int maxY);
    void SpawnEntity(double x, double y, double z, string entityType);
    void DropItem(double x, double y, double z, string itemType, int amount = 1);
    void StrikeLightning(double x, double y, double z, bool effectOnly = false);
    void CreateExplosion(double x, double y, double z, float power = 2.0f, bool setFire = false, bool breakBlocks = true);
    void PlaySound(double x, double y, double z, string sound, float volume = 1.0f, float pitch = 1.0f);
    void SpawnParticle(double x, double y, double z, string particle, int count = 10, double offsetX = 0.2, double offsetY = 0.2, double offsetZ = 0.2);
    void SetTime(long time);
    void BroadcastMessage(string message);
}

public interface IPlayerApi
{
    void SendMessage(string playerUuid, string message);
    void SendActionBar(string playerUuid, string message);
    void SendTitle(string playerUuid, string title, string subtitle = "", int fadeInTicks = 10, int stayTicks = 40, int fadeOutTicks = 10);
    void ShowForm(string playerUuid, FormDefinition form);
    void GiveItem(string playerUuid, string itemType, int amount = 1, string? displayName = null);
    void Teleport(string playerUuid, double x, double y, double z, float? yaw = null, float? pitch = null);
    void ApplyEffect(string playerUuid, string effectType, int durationTicks, int amplifier = 0);
    void SetVelocity(string playerUuid, double vx, double vy, double vz);
    void PlaySound(string playerUuid, string sound, float volume = 1.0f, float pitch = 1.0f);
    void SetGameMode(string playerUuid, string gameMode);
    void SetClientOption(string option, string value);
}

public interface IModifierLogger
{
    void Info(string message);
    void Warn(string message);
    void Error(string message);
}

public interface IModifierStorage
{
    string? Get(string key);
    void Set(string key, string value);
    void Remove(string key);
}
