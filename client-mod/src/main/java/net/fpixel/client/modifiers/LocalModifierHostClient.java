package net.fpixel.client.modifiers;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Out-of-process .NET C# Modifier Host client for the local Fabric Client Mod.
 * Speaks the exact same NDJSON protocol as the Paper server's ModifierHostClient.
 */
public class LocalModifierHostClient {
    public interface BlockQueryHandler {
        String getBlock(String worldId, int x, int y, int z);
    }

    public interface ChunkQueryHandler {
        String getChunkNonAir(String worldId, int chunkX, int chunkZ, int minY, int maxY);
    }

    private final Logger logger;
    private final File hostDll;
    private final File localDotnetDir;
    private final Gson gson = new Gson();
    private final Map<String, CompletableFuture<JsonObject>> pending = new ConcurrentHashMap<>();
    private final BlockQueryHandler blockQueryHandler;
    private final ChunkQueryHandler chunkQueryHandler;

    private Process process;
    private BufferedWriter writer;
    private Thread readerThread;
    private volatile boolean running = false;
    private volatile boolean installingRuntime = false;
    private volatile String statusText = "Starting...";

    public LocalModifierHostClient(Logger logger, File hostDll, File localDotnetDir, BlockQueryHandler blockQueryHandler, ChunkQueryHandler chunkQueryHandler) {
        this.logger = logger;
        this.hostDll = hostDll;
        this.localDotnetDir = localDotnetDir;
        this.blockQueryHandler = blockQueryHandler;
        this.chunkQueryHandler = chunkQueryHandler;
    }

    public String getStatusText() {
        return statusText;
    }

    public boolean isInstallingRuntime() {
        return installingRuntime;
    }

    public synchronized boolean start() {
        if (running && process != null && process.isAlive()) return true;
        if (hostDll == null || !hostDll.exists()) {
            statusText = "Host DLL missing";
            logger.warn("[FPixel Loader] C# Modifier Host DLL not found at {}", hostDll != null ? hostDll.getAbsolutePath() : "null");
            return false;
        }

        String dotnetBin = findDotnet10Binary();
        if (dotnetBin == null) {
            triggerAutoInstallDotnet10();
            return false;
        }

        try {
            ProcessBuilder pb = new ProcessBuilder(dotnetBin, "exec", hostDll.getAbsolutePath());
            process = pb.start();
            writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
            running = true;

            readerThread = new Thread(this::readLoop, "FPixel-Client-CSharp-Host");
            readerThread.setDaemon(true);
            readerThread.start();

            JsonObject resp = sendRequest(buildReq("ping")).get(4, TimeUnit.SECONDS);
            boolean ok = resp.has("ok") && resp.get("ok").getAsBoolean();
            statusText = ok ? "Online" : "Offline";
            return ok;
        } catch (Exception e) {
            statusText = "Offline (" + e.getMessage() + ")";
            logger.warn("[FPixel Loader] Failed to start C# Modifier Host: {}", e.getMessage());
            stop();
            return false;
        }
    }

    private void triggerAutoInstallDotnet10() {
        if (installingRuntime) return;
        installingRuntime = true;
        statusText = "Installing .NET 10 Runtime...";
        Thread installer = new Thread(() -> {
            try {
                logger.info("[FPixel Loader] .NET 10 Runtime not found. Auto-installing into {}...", localDotnetDir.getAbsolutePath());
                localDotnetDir.mkdirs();
                boolean isWindows = System.getProperty("os.name", "").toLowerCase().contains("win");
                Process p;
                if (isWindows) {
                    String dir = localDotnetDir.getAbsolutePath().replace("'", "''");
                    String psCmd = "$ProgressPreference='SilentlyContinue'; " +
                            "$s=Join-Path $env:TEMP 'fpixel-dotnet-install.ps1'; " +
                            "Invoke-WebRequest -UseBasicParsing -Uri 'https://dot.net/v1/dotnet-install.ps1' -OutFile $s; " +
                            "& $s -Channel 10.0 -Runtime dotnet -InstallDir '" + dir + "'";
                    p = new ProcessBuilder("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", psCmd)
                            .redirectErrorStream(true).start();
                } else {
                    String dir = localDotnetDir.getAbsolutePath().replace("\"", "\\\"");
                    String shCmd = "curl -sSL https://dot.net/v1/dotnet-install.sh | bash -s -- --channel 10.0 --runtime dotnet --install-dir \"" + dir + "\"";
                    p = new ProcessBuilder("bash", "-c", shCmd)
                            .redirectErrorStream(true).start();
                }
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    while (br.readLine() != null) { /* drain output */ }
                }
                int code = p.waitFor();
                installingRuntime = false;
                if (code == 0) {
                    logger.info("[FPixel Loader] .NET 10 Runtime installed successfully! Starting C# Host...");
                    start();
                } else {
                    statusText = ".NET 10 install failed (code " + code + ")";
                    logger.warn("[FPixel Loader] .NET 10 Runtime auto-install exited with code {}", code);
                }
            } catch (Exception e) {
                installingRuntime = false;
                statusText = ".NET 10 install failed";
                logger.warn("[FPixel Loader] .NET 10 Runtime auto-install error: {}", e.getMessage());
            }
        }, "FPixel-DotNet10-Installer");
        installer.setDaemon(true);
        installer.start();
    }

    private String findDotnet10Binary() {
        boolean isWindows = System.getProperty("os.name", "").toLowerCase().contains("win");
        String exeName = isWindows ? "dotnet.exe" : "dotnet";
        List<String> candidates = new ArrayList<>();
        if (localDotnetDir != null) {
            candidates.add(new File(localDotnetDir, exeName).getAbsolutePath());
        }
        String userHome = System.getProperty("user.home", "");
        if (!userHome.isBlank()) {
            candidates.add(new File(userHome, ".dotnet/" + exeName).getAbsolutePath());
        }
        if (isWindows) {
            candidates.add("C:\\Program Files\\dotnet\\dotnet.exe");
            String localAppData = System.getenv("LOCALAPPDATA");
            if (localAppData != null) {
                candidates.add(localAppData + "\\Microsoft\\dotnet\\dotnet.exe");
            }
        } else {
            candidates.add("/opt/homebrew/bin/dotnet");
            candidates.add("/usr/local/share/dotnet/dotnet");
            candidates.add("/usr/local/dotnet/dotnet");
            candidates.add("/usr/local/bin/dotnet");
            candidates.add("/usr/bin/dotnet");
        }
        candidates.add(exeName);

        for (String candidate : candidates) {
            File f = new File(candidate);
            if (!candidate.equals(exeName) && !f.canExecute()) continue;
            if (hasDotnet10Runtime(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private boolean hasDotnet10Runtime(String dotnetBin) {
        try {
            Process p = new ProcessBuilder(dotnetBin, "--list-runtimes").redirectErrorStream(true).start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.contains("Microsoft.NETCore.App 10.")) {
                        p.waitFor(3, TimeUnit.SECONDS);
                        return true;
                    }
                }
            }
            p.waitFor(3, TimeUnit.SECONDS);
        } catch (Exception ignored) {}
        return false;
    }

    public boolean isRunning() {
        return running && process != null && process.isAlive();
    }

    public synchronized void stop() {
        running = false;
        if (writer != null) {
            try { writer.close(); } catch (IOException ignored) {}
            writer = null;
        }
        if (process != null) {
            process.destroy();
            process = null;
        }
        for (CompletableFuture<JsonObject> f : pending.values()) {
            f.completeExceptionally(new IllegalStateException("Host stopped"));
        }
        pending.clear();
    }

    public CompletableFuture<JsonObject> loadModifier(String worldId, String modifierId, String packagePath, String storageDir) {
        JsonObject req = buildReq("load");
        req.addProperty("worldId", worldId);
        req.addProperty("modifierId", modifierId);
        req.addProperty("packagePath", packagePath);
        req.addProperty("storageDir", storageDir);
        return sendRequest(req);
    }

    public CompletableFuture<JsonObject> unloadModifier(String worldId, String modifierId) {
        JsonObject req = buildReq("unload");
        req.addProperty("worldId", worldId);
        req.addProperty("modifierId", modifierId);
        return sendRequest(req);
    }

    public CompletableFuture<JsonObject> dispatchEvent(String worldId, String eventType, JsonObject payload) {
        JsonObject req = buildReq("event");
        req.addProperty("worldId", worldId);
        req.addProperty("eventType", eventType);
        req.add("payload", payload);
        return sendRequest(req);
    }

    private JsonObject buildReq(String type) {
        JsonObject obj = new JsonObject();
        obj.addProperty("type", type);
        obj.addProperty("requestId", UUID.randomUUID().toString().replace("-", ""));
        return obj;
    }

    private CompletableFuture<JsonObject> sendRequest(JsonObject req) {
        if (!isRunning()) {
            return CompletableFuture.failedFuture(new IllegalStateException("C# Modifier Host not running"));
        }
        String reqId = req.get("requestId").getAsString();
        CompletableFuture<JsonObject> future = new CompletableFuture<>();
        pending.put(reqId, future);
        try {
            String json = gson.toJson(req);
            synchronized (this) {
                if (writer == null) {
                    pending.remove(reqId);
                    return CompletableFuture.failedFuture(new IllegalStateException("Writer closed"));
                }
                writer.write(json);
                writer.newLine();
                writer.flush();
            }
        } catch (IOException e) {
            pending.remove(reqId);
            future.completeExceptionally(e);
        }
        return future;
    }

    private void readLoop() {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while (running && (line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                try {
                    JsonObject msg = JsonParser.parseString(line).getAsJsonObject();
                    String type = msg.has("type") ? msg.get("type").getAsString() : "";
                    switch (type) {
                        case "response" -> {
                            String reqId = msg.get("requestId").getAsString();
                            CompletableFuture<JsonObject> f = pending.remove(reqId);
                            if (f != null) f.complete(msg);
                        }
                        case "query" -> handleQuery(msg);
                        case "log" -> logger.info("[C# Mod] {}", msg.has("message") ? msg.get("message").getAsString() : "");
                    }
                } catch (Exception e) {
                    logger.warn("[FPixel Client] Parse error: {}", e.getMessage());
                }
            }
        } catch (IOException ignored) {
        } finally {
            running = false;
        }
    }

    private void handleQuery(JsonObject msg) {
        String reqId = msg.get("requestId").getAsString();
        String method = msg.has("method") ? msg.get("method").getAsString() : "";
        String worldId = msg.has("worldId") ? msg.get("worldId").getAsString() : "";
        String result = "minecraft:air";
        if ("getBlock".equals(method) && blockQueryHandler != null) {
            result = blockQueryHandler.getBlock(worldId, msg.get("x").getAsInt(), msg.get("y").getAsInt(), msg.get("z").getAsInt());
        } else if ("getChunkNonAir".equals(method) && chunkQueryHandler != null) {
            result = chunkQueryHandler.getChunkNonAir(worldId, msg.get("chunkX").getAsInt(), msg.get("chunkZ").getAsInt(), msg.get("minY").getAsInt(), msg.get("maxY").getAsInt());
        }
        JsonObject reply = new JsonObject();
        reply.addProperty("type", "queryResult");
        reply.addProperty("requestId", reqId);
        reply.addProperty("result", result);
        try {
            synchronized (this) {
                if (writer != null) {
                    writer.write(gson.toJson(reply));
                    writer.newLine();
                    writer.flush();
                }
            }
        } catch (IOException ignored) {}
    }
}
