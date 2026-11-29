using System.Collections.Concurrent;
using System.IO.Compression;
using System.Reflection;
using System.Text.Json;
using FPixel.Modifiers.SDK;

namespace FPixel.Modifiers.Host;

public static class Program
{
    private sealed class LoadedModifier
    {
        public string WorldId { get; init; } = string.Empty;
        public string ModifierId { get; init; } = string.Empty;
        public ModifierManifest Manifest { get; init; } = new();
        public ModifierLoadContext LoadContext { get; init; } = null!;
        public IFPixelModifier Instance { get; init; } = null!;
        public HostContext Context { get; init; } = null!;
        public string? TempExtractDir { get; init; }
    }

    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNameCaseInsensitive = true
    };

    private static readonly object WriteLock = new();
    private static readonly ConcurrentDictionary<string, ConcurrentDictionary<string, LoadedModifier>> WorldModifiers = new(StringComparer.OrdinalIgnoreCase);
    private static readonly ConcurrentDictionary<string, TaskCompletionSource<string>> PendingQueries = new();

    // Thread-local action collector during synchronous event handling
    private static readonly AsyncLocal<List<HostAction>?> CurrentActions = new();

    public static async Task Main(string[] args)
    {
        Console.InputEncoding = System.Text.Encoding.UTF8;
        Console.OutputEncoding = System.Text.Encoding.UTF8;

        EmitLog("INFO", "", "Host", "FPixel.Modifiers.Host started (.NET " + Environment.Version + ")");

        var queue = System.Threading.Channels.Channel.CreateUnbounded<HostRequest>();
        var workerTask = Task.Run(async () =>
        {
            await foreach (var req in queue.Reader.ReadAllAsync())
            {
                HandleRequest(req);
            }
        });

        string? line;
        while ((line = await Console.In.ReadLineAsync()) != null)
        {
            if (string.IsNullOrWhiteSpace(line)) continue;
            HostRequest? req;
            try
            {
                req = JsonSerializer.Deserialize<HostRequest>(line, JsonOptions);
                if (req == null) continue;
            }
            catch (Exception ex)
            {
                EmitLog("ERROR", "", "Host", "Invalid JSON request: " + ex.Message);
                continue;
            }

            if (req.Type == "queryResult")
            {
                if (PendingQueries.TryRemove(req.RequestId, out var tcs))
                {
                    tcs.TrySetResult(req.Result ?? "minecraft:air");
                }
                continue;
            }

            await queue.Writer.WriteAsync(req);
        }

        queue.Writer.Complete();
        await workerTask;

        // Unload all on exit
        foreach (var worldEntry in WorldModifiers.Values)
        {
            foreach (var mod in worldEntry.Values)
            {
                TryDisable(mod);
            }
        }
    }

    private static void HandleRequest(HostRequest req)
    {
        var actions = new List<HostAction>();
        CurrentActions.Value = actions;

        try
        {
            switch (req.Type)
            {
                case "ping":
                    WriteResponse(new HostResponse { RequestId = req.RequestId, Ok = true });
                    break;

                case "load":
                    HandleLoad(req, actions);
                    break;

                case "unload":
                    HandleUnload(req, actions);
                    break;

                case "event":
                    HandleEvent(req, actions);
                    break;

                default:
                    WriteResponse(new HostResponse
                    {
                        RequestId = req.RequestId,
                        Ok = false,
                        Error = "Unknown request type: " + req.Type
                    });
                    break;
            }
        }
        catch (Exception ex)
        {
            WriteResponse(new HostResponse
            {
                RequestId = req.RequestId,
                Ok = false,
                Actions = actions,
                Error = ex.ToString()
            });
        }
        finally
        {
            CurrentActions.Value = null;
        }
    }

    private static void HandleLoad(HostRequest req, List<HostAction> actions)
    {
        var worldMap = WorldModifiers.GetOrAdd(req.WorldId, _ => new ConcurrentDictionary<string, LoadedModifier>(StringComparer.OrdinalIgnoreCase));
        if (worldMap.TryRemove(req.ModifierId, out var existing))
        {
            TryDisable(existing);
        }

        string packagePath = req.PackagePath;
        if (!File.Exists(packagePath) && !Directory.Exists(packagePath))
        {
            WriteResponse(new HostResponse
            {
                RequestId = req.RequestId,
                Ok = false,
                Error = $"Modifier package not found: {packagePath}"
            });
            return;
        }

        string? tempExtractDir = null;
        string assemblyPath;
        ModifierManifest manifest;

        if (packagePath.EndsWith(".fpmod", StringComparison.OrdinalIgnoreCase) ||
            packagePath.EndsWith(".zip", StringComparison.OrdinalIgnoreCase))
        {
            tempExtractDir = Path.Combine(Path.GetTempPath(), "fpixel-mod-" + Guid.NewGuid().ToString("N"));
            Directory.CreateDirectory(tempExtractDir);
            ZipFile.ExtractToDirectory(packagePath, tempExtractDir);

            string manifestFile = Path.Combine(tempExtractDir, "modifier.json");
            manifest = File.Exists(manifestFile)
                ? JsonSerializer.Deserialize<ModifierManifest>(File.ReadAllText(manifestFile), JsonOptions) ?? new ModifierManifest()
                : new ModifierManifest { Id = req.ModifierId, Name = req.ModifierId };

            if (!string.IsNullOrWhiteSpace(manifest.EntryAssembly))
            {
                assemblyPath = Path.Combine(tempExtractDir, manifest.EntryAssembly);
            }
            else
            {
                assemblyPath = Directory.GetFiles(tempExtractDir, "*.dll")
                    .FirstOrDefault(f => !Path.GetFileName(f).Equals("FPixel.Modifiers.SDK.dll", StringComparison.OrdinalIgnoreCase))
                    ?? throw new FileNotFoundException("No modifier .dll found inside .fpmod archive.");
            }
        }
        else if (Directory.Exists(packagePath))
        {
            string manifestFile = Path.Combine(packagePath, "modifier.json");
            manifest = File.Exists(manifestFile)
                ? JsonSerializer.Deserialize<ModifierManifest>(File.ReadAllText(manifestFile), JsonOptions) ?? new ModifierManifest()
                : new ModifierManifest { Id = req.ModifierId, Name = req.ModifierId };

            assemblyPath = !string.IsNullOrWhiteSpace(manifest.EntryAssembly)
                ? Path.Combine(packagePath, manifest.EntryAssembly)
                : Directory.GetFiles(packagePath, "*.dll")
                    .FirstOrDefault(f => !Path.GetFileName(f).Equals("FPixel.Modifiers.SDK.dll", StringComparison.OrdinalIgnoreCase))
                    ?? throw new FileNotFoundException("No modifier .dll found in directory.");
        }
        else
        {
            // Direct .dll path
            assemblyPath = packagePath;
            string dir = Path.GetDirectoryName(assemblyPath) ?? ".";
            string manifestFile = Path.Combine(dir, "modifier.json");
            manifest = File.Exists(manifestFile)
                ? JsonSerializer.Deserialize<ModifierManifest>(File.ReadAllText(manifestFile), JsonOptions) ?? new ModifierManifest()
                : new ModifierManifest { Id = req.ModifierId, Name = Path.GetFileNameWithoutExtension(assemblyPath) };
        }

        var loadContext = new ModifierLoadContext(assemblyPath);
        Assembly asm = loadContext.LoadFromAssemblyPath(Path.GetFullPath(assemblyPath));

        Type? modType = null;
        if (!string.IsNullOrWhiteSpace(manifest.EntryType))
        {
            modType = asm.GetType(manifest.EntryType);
        }

        modType ??= asm.GetTypes()
            .FirstOrDefault(t => typeof(IFPixelModifier).IsAssignableFrom(t) && !t.IsAbstract && !t.IsInterface);

        if (modType == null)
        {
            loadContext.Unload();
            throw new InvalidOperationException($"No IFPixelModifier implementation found in {assemblyPath}");
        }

        var instance = (IFPixelModifier)(Activator.CreateInstance(modType)
            ?? throw new InvalidOperationException($"Failed to instantiate {modType.FullName}"));

        string storageDir = string.IsNullOrWhiteSpace(req.StorageDir)
            ? Path.Combine(Path.GetTempPath(), "fpixel-mod-storage")
            : req.StorageDir;

        var hostContext = new HostContext(
            req.WorldId,
            req.ModifierId,
            storageDir,
            action => CurrentActions.Value?.Add(action),
            EmitLog,
            QueryBlockAsync,
            QueryChunkNonAirAsync
        );

        instance.OnEnable(hostContext);

        worldMap[req.ModifierId] = new LoadedModifier
        {
            WorldId = req.WorldId,
            ModifierId = req.ModifierId,
            Manifest = manifest,
            LoadContext = loadContext,
            Instance = instance,
            Context = hostContext,
            TempExtractDir = tempExtractDir
        };

        EmitLog("INFO", req.WorldId, req.ModifierId, $"Loaded C# modifier '{manifest.Name}' v{manifest.Version}");

        WriteResponse(new HostResponse
        {
            RequestId = req.RequestId,
            Ok = true,
            Actions = actions
        });
    }

    private static void HandleUnload(HostRequest req, List<HostAction> actions)
    {
        if (WorldModifiers.TryGetValue(req.WorldId, out var worldMap) &&
            worldMap.TryRemove(req.ModifierId, out var mod))
        {
            TryDisable(mod);
            EmitLog("INFO", req.WorldId, req.ModifierId, "Unloaded modifier");
        }

        WriteResponse(new HostResponse
        {
            RequestId = req.RequestId,
            Ok = true,
            Actions = actions
        });
    }

    private static void HandleEvent(HostRequest req, List<HostAction> actions)
    {
        if (!WorldModifiers.TryGetValue(req.WorldId, out var worldMap) || worldMap.IsEmpty)
        {
            WriteResponse(new HostResponse { RequestId = req.RequestId, Ok = true });
            return;
        }

        bool cancelled = false;
        foreach (var mod in worldMap.Values)
        {
            try
            {
                switch (req.EventType)
                {
                    case "Tick":
                        var tickEv = req.Payload.Deserialize<TickEvent>(JsonOptions) ?? new TickEvent();
                        tickEv.WorldId = req.WorldId;
                        mod.Instance.OnTick(tickEv);
                        if (tickEv.Cancel) cancelled = true;
                        break;

                    case "PlayerJoin":
                        var joinEv = req.Payload.Deserialize<PlayerJoinEvent>(JsonOptions) ?? new PlayerJoinEvent();
                        joinEv.WorldId = req.WorldId;
                        mod.Instance.OnPlayerJoin(joinEv);
                        if (joinEv.Cancel) cancelled = true;
                        break;

                    case "PlayerQuit":
                        var quitEv = req.Payload.Deserialize<PlayerQuitEvent>(JsonOptions) ?? new PlayerQuitEvent();
                        quitEv.WorldId = req.WorldId;
                        mod.Instance.OnPlayerQuit(quitEv);
                        if (quitEv.Cancel) cancelled = true;
                        break;

                    case "BlockBreak":
                        var breakEv = req.Payload.Deserialize<BlockBreakEvent>(JsonOptions) ?? new BlockBreakEvent();
                        breakEv.WorldId = req.WorldId;
                        mod.Instance.OnBlockBreak(breakEv);
                        if (breakEv.Cancel) cancelled = true;
                        break;

                    case "BlockPlace":
                        var placeEv = req.Payload.Deserialize<BlockPlaceEvent>(JsonOptions) ?? new BlockPlaceEvent();
                        placeEv.WorldId = req.WorldId;
                        mod.Instance.OnBlockPlace(placeEv);
                        if (placeEv.Cancel) cancelled = true;
                        break;

                    case "PlayerInteract":
                        var interactEv = req.Payload.Deserialize<PlayerInteractEvent>(JsonOptions) ?? new PlayerInteractEvent();
                        interactEv.WorldId = req.WorldId;
                        mod.Instance.OnPlayerInteract(interactEv);
                        if (interactEv.Cancel) cancelled = true;
                        break;

                    case "EntityDamage":
                        var dmgEv = req.Payload.Deserialize<EntityDamageEvent>(JsonOptions) ?? new EntityDamageEvent();
                        dmgEv.WorldId = req.WorldId;
                        mod.Instance.OnEntityDamage(dmgEv);
                        if (dmgEv.Cancel) cancelled = true;
                        break;

                    case "PlayerChat":
                        var chatEv = req.Payload.Deserialize<PlayerChatEvent>(JsonOptions) ?? new PlayerChatEvent();
                        chatEv.WorldId = req.WorldId;
                        mod.Instance.OnPlayerChat(chatEv);
                        if (chatEv.Cancel) cancelled = true;
                        break;

                    case "Command":
                        var cmdEv = req.Payload.Deserialize<ModifierCommandEvent>(JsonOptions) ?? new ModifierCommandEvent();
                        cmdEv.WorldId = req.WorldId;
                        mod.Instance.OnCommand(cmdEv);
                        if (cmdEv.Cancel) cancelled = true;
                        break;

                    case "FormResponse":
                        var formEv = req.Payload.Deserialize<FormResponseEvent>(JsonOptions) ?? new FormResponseEvent();
                        formEv.WorldId = req.WorldId;
                        mod.Instance.OnFormResponse(formEv);
                        break;
                }
            }
            catch (Exception ex)
            {
                EmitLog("ERROR", req.WorldId, mod.ModifierId, $"Error in {req.EventType}: {ex.Message}");
            }
        }

        WriteResponse(new HostResponse
        {
            RequestId = req.RequestId,
            Ok = true,
            Cancel = cancelled,
            Actions = actions
        });
    }

    private static async Task<string> QueryBlockAsync(string worldId, string modifierId, int x, int y, int z)
    {
        string queryId = Guid.NewGuid().ToString("N");
        var tcs = new TaskCompletionSource<string>(TaskCreationOptions.RunContinuationsAsynchronously);
        PendingQueries[queryId] = tcs;

        var msg = JsonSerializer.Serialize(new
        {
            type = "query",
            requestId = queryId,
            worldId,
            method = "getBlock",
            x,
            y,
            z
        });

        lock (WriteLock)
        {
            Console.Out.WriteLine(msg);
            Console.Out.Flush();
        }

        using var cts = new CancellationTokenSource(TimeSpan.FromSeconds(3));
        cts.Token.Register(() => tcs.TrySetResult("minecraft:air"));
        return await tcs.Task;
    }

    private static async Task<Dictionary<(int X, int Y, int Z), string>> QueryChunkNonAirAsync(string worldId, int chunkX, int chunkZ, int minY, int maxY)
    {
        string queryId = Guid.NewGuid().ToString("N");
        var tcs = new TaskCompletionSource<string>(TaskCreationOptions.RunContinuationsAsynchronously);
        PendingQueries[queryId] = tcs;

        var msg = JsonSerializer.Serialize(new
        {
            type = "query",
            requestId = queryId,
            worldId,
            method = "getChunkNonAir",
            chunkX,
            chunkZ,
            minY,
            maxY
        });

        lock (WriteLock)
        {
            Console.Out.WriteLine(msg);
            Console.Out.Flush();
        }

        using var cts = new CancellationTokenSource(TimeSpan.FromSeconds(5));
        cts.Token.Register(() => tcs.TrySetResult(string.Empty));
        string raw = await tcs.Task;

        var map = new Dictionary<(int X, int Y, int Z), string>();
        if (string.IsNullOrWhiteSpace(raw)) return map;

        foreach (string entry in raw.Split(';', StringSplitOptions.RemoveEmptyEntries))
        {
            int eq = entry.IndexOf('=');
            if (eq <= 0) continue;
            string[] coords = entry.Substring(0, eq).Split(',');
            if (coords.Length != 3) continue;
            if (int.TryParse(coords[0], out int x) &&
                int.TryParse(coords[1], out int y) &&
                int.TryParse(coords[2], out int z))
            {
                map[(x, y, z)] = entry.Substring(eq + 1);
            }
        }
        return map;
    }

    private static void TryDisable(LoadedModifier mod)
    {
        try { mod.Instance.OnDisable(); } catch { }
        try { mod.LoadContext.Unload(); } catch { }
        if (!string.IsNullOrEmpty(mod.TempExtractDir) && Directory.Exists(mod.TempExtractDir))
        {
            try { Directory.Delete(mod.TempExtractDir, true); } catch { }
        }
    }

    private static void WriteResponse(HostResponse resp)
    {
        string json = JsonSerializer.Serialize(resp);
        lock (WriteLock)
        {
            Console.Out.WriteLine(json);
            Console.Out.Flush();
        }
    }

    private static void EmitLog(string level, string worldId, string modifierId, string message)
    {
        string json = JsonSerializer.Serialize(new
        {
            type = "log",
            level,
            worldId,
            modifierId,
            message
        });
        lock (WriteLock)
        {
            Console.Out.WriteLine(json);
            Console.Out.Flush();
        }
    }
}
