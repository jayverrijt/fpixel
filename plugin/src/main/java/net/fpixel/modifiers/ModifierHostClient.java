package net.fpixel.modifiers;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * Manages the out-of-process .NET C# Modifier Host (FPixel.Modifiers.Host.dll)
 * over NDJSON stdin/stdout.
 */
public class ModifierHostClient {
    public interface BlockQueryHandler {
        String getBlock(String worldId, int x, int y, int z);
    }

    public interface ChunkQueryHandler {
        String getChunkNonAir(String worldId, int chunkX, int chunkZ, int minY, int maxY);
    }

    private final Logger logger;
    private final File hostDll;
    private final Gson gson = new Gson();
    private final Map<String, CompletableFuture<JsonObject>> pending = new ConcurrentHashMap<>();
    private final BlockQueryHandler blockQueryHandler;
    private final ChunkQueryHandler chunkQueryHandler;
    private final Consumer<String> logConsumer;

    private Process process;
    private BufferedWriter writer;
    private Thread readerThread;
    private volatile boolean running = false;

    public ModifierHostClient(Logger logger, File hostDll, BlockQueryHandler blockQueryHandler, Consumer<String> logConsumer) {
        this(logger, hostDll, blockQueryHandler, null, logConsumer);
    }

    public ModifierHostClient(Logger logger, File hostDll, BlockQueryHandler blockQueryHandler, ChunkQueryHandler chunkQueryHandler, Consumer<String> logConsumer) {
        this.logger = logger;
        this.hostDll = hostDll;
        this.blockQueryHandler = blockQueryHandler;
        this.chunkQueryHandler = chunkQueryHandler;
        this.logConsumer = logConsumer;
    }

    public synchronized boolean start() {
        if (running && process != null && process.isAlive()) return true;
        if (hostDll == null || !hostDll.exists()) {
            logger.warning("[Modifiers] C# Host DLL not found at: " + (hostDll != null ? hostDll.getAbsolutePath() : "null"));
            return false;
        }

        try {
            String dotnetBin = findDotnetBinary();
            ProcessBuilder pb = new ProcessBuilder(dotnetBin, "exec", hostDll.getAbsolutePath());
            pb.redirectErrorStream(false);
            process = pb.start();
            writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
            running = true;

            readerThread = new Thread(this::readLoop, "FPixel-CSharp-ModifierHost");
            readerThread.setDaemon(true);
            readerThread.start();

            JsonObject pingResp = sendRequest(buildReq("ping")).get(4, TimeUnit.SECONDS);
            boolean ok = pingResp.has("ok") && pingResp.get("ok").getAsBoolean();
            if (ok) {
                logger.info("[Modifiers] Connected to FPixel.Modifiers.Host (.NET C# Runtime)");
            }
            return ok;
        } catch (Exception e) {
            logger.warning("[Modifiers] Could not start C# Modifier Host: " + e.getMessage());
            stop();
            return false;
        }
    }

    private String findDotnetBinary() {
        for (String candidate : new String[]{"/usr/local/dotnet/dotnet", "/usr/local/bin/dotnet", "/usr/bin/dotnet", "/opt/homebrew/bin/dotnet", "dotnet"}) {
            if (candidate.equals("dotnet") || new File(candidate).canExecute()) {
                return candidate;
            }
        }
        return "dotnet";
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
            f.completeExceptionally(new IllegalStateException("Modifier host stopped"));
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
            return CompletableFuture.failedFuture(new IllegalStateException("C# Modifier Host is not running"));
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
                            CompletableFuture<JsonObject> future = pending.remove(reqId);
                            if (future != null) {
                                future.complete(msg);
                            }
                        }
                        case "query" -> handleQuery(msg);
                        case "log" -> {
                            String level = msg.has("level") ? msg.get("level").getAsString() : "INFO";
                            String modId = msg.has("modifierId") ? msg.get("modifierId").getAsString() : "Host";
                            String text = msg.has("message") ? msg.get("message").getAsString() : "";
                            if (logConsumer != null) {
                                logConsumer.accept("[" + level + "][" + modId + "] " + text);
                            }
                        }
                    }
                } catch (Exception e) {
                    logger.warning("[Modifiers] Failed to parse host output: " + e.getMessage());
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
            int x = msg.get("x").getAsInt();
            int y = msg.get("y").getAsInt();
            int z = msg.get("z").getAsInt();
            result = blockQueryHandler.getBlock(worldId, x, y, z);
        } else if ("getChunkNonAir".equals(method) && chunkQueryHandler != null) {
            int cx = msg.get("chunkX").getAsInt();
            int cz = msg.get("chunkZ").getAsInt();
            int minY = msg.get("minY").getAsInt();
            int maxY = msg.get("maxY").getAsInt();
            result = chunkQueryHandler.getChunkNonAir(worldId, cx, cz, minY, maxY);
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
