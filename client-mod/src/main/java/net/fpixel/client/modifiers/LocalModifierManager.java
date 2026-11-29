package net.fpixel.client.modifiers;

import com.google.gson.*;
import net.fpixel.client.ui.ModifierFormScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class LocalModifierManager {
    public static final String CLIENT_INSTANCE_ID = "__client_instance__";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Logger logger;
    private final Path baseDir;
    private final Path packagesDir;
    private final Path worldsDir;
    private final Path storageDir;
    private final String portalUrl;
    private final HttpClient http = HttpClient.newHttpClient();
    private final Set<String> breakGuard = ConcurrentHashMap.newKeySet();

    private LocalModifierHostClient hostClient;
    private MinecraftServer activeServer;
    private String activeWorldId;

    public LocalModifierManager(Logger logger, Path gameDir, String portalUrl) {
        this.logger = logger;
        this.portalUrl = portalUrl.endsWith("/") ? portalUrl.substring(0, portalUrl.length() - 1) : portalUrl;
        this.baseDir = gameDir.resolve("fpixel-modifiers");
        this.packagesDir = baseDir.resolve("packages");
        this.worldsDir = baseDir.resolve("worlds");
        this.storageDir = baseDir.resolve("storage");

        try {
            Files.createDirectories(packagesDir);
            Files.createDirectories(worldsDir);
            Files.createDirectories(storageDir);
        } catch (IOException e) {
            logger.error("[FPixel Loader] Failed to create modifier directories", e);
        }

        File hostDll = findHostDll(gameDir);
        File localDotnetDir = baseDir.resolve("dotnet").toFile();
        this.hostClient = new LocalModifierHostClient(logger, hostDll, localDotnetDir, this::handleBlockQuery, this::handleChunkQuery);
        if (this.hostClient.start()) {
            for (String modId : getClientInstanceModifiers()) {
                loadIntoHost(CLIENT_INSTANCE_ID, modId);
            }
        }
    }

    public String getHostStatusText() {
        return hostClient != null ? hostClient.getStatusText() : "Offline";
    }

    private File findHostDll(Path gameDir) {
        Path hostDir = baseDir.resolve("host");
        Path local = hostDir.resolve("FPixel.Modifiers.Host.dll");
        // Always refresh bundled Host & SDK DLLs so updates in the JAR take effect immediately
        extractBundledHost(hostDir);
        if (Files.exists(local)) return local.toFile();

        Path cur = gameDir.toAbsolutePath();
        for (int i = 0; i < 4 && cur != null; i++) {
            Path candidate = cur.resolve("modifiers-host/FPixel.Modifiers.Host/bin/Release/net10.0/FPixel.Modifiers.Host.dll");
            if (Files.exists(candidate)) return candidate.toFile();
            cur = cur.getParent();
        }
        return local.toFile();
    }

    private void extractBundledHost(Path hostDir) {
        String[] files = {
                "FPixel.Modifiers.Host.dll",
                "FPixel.Modifiers.Host.deps.json",
                "FPixel.Modifiers.Host.runtimeconfig.json",
                "FPixel.Modifiers.SDK.dll"
        };
        try {
            Files.createDirectories(hostDir);
            for (String f : files) {
                try (InputStream is = LocalModifierManager.class.getResourceAsStream("/fpixel-host/" + f)) {
                    if (is != null) {
                        Files.copy(is, hostDir.resolve(f), StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            }
            logger.info("[FPixel Loader] Extracted bundled C# Modifier Host to {}", hostDir);
        } catch (IOException e) {
            logger.warn("[FPixel Loader] Could not extract bundled C# Modifier Host: {}", e.getMessage());
        }
    }

    public String getPortalUrl() { return portalUrl; }
    public boolean isHostRunning() { return hostClient != null && hostClient.isRunning(); }
    public void shutdown() { if (hostClient != null) hostClient.stop(); }

    public void onServerStarted(MinecraftServer server) {
        this.activeServer = server;
        this.activeWorldId = sanitizeWorldId(server.getWorldData().getLevelName());
        if (!isHostRunning()) hostClient.start();
        for (String modId : getClientInstanceModifiers()) {
            loadIntoHost(activeWorldId, modId);
        }
    }

    public void onServerStopping() {
        if (activeWorldId != null && isHostRunning()) {
            for (String modId : getWorldModifiers(activeWorldId)) {
                hostClient.unloadModifier(activeWorldId, modId);
            }
        }
        this.activeServer = null;
        this.activeWorldId = null;
    }

    public String getActiveWorldId() { return activeWorldId; }

    public List<String> getLocalWorldIds() {
        List<String> result = new ArrayList<>();
        if (activeWorldId != null) result.add(activeWorldId);
        try (var stream = Files.list(worldsDir)) {
            stream.filter(p -> p.toString().endsWith(".json"))
                    .map(p -> p.getFileName().toString().replace(".json", ""))
                    .filter(id -> !result.contains(id))
                    .forEach(result::add);
        } catch (IOException ignored) {}
        return result;
    }

    public List<String> getWorldModifiers(String worldId) {
        if (worldId == null || worldId.isBlank()) return new ArrayList<>();
        Path file = worldsDir.resolve(sanitizeWorldId(worldId) + ".json");
        if (!Files.exists(file)) return new ArrayList<>();
        try {
            JsonObject obj = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            List<String> list = new ArrayList<>();
            if (obj.has("installedModifiers") && obj.get("installedModifiers").isJsonArray()) {
                for (JsonElement el : obj.getAsJsonArray("installedModifiers")) {
                    list.add(el.getAsString());
                }
            }
            return list;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private void saveWorldModifiers(String worldId, List<String> mods) {
        Path file = worldsDir.resolve(sanitizeWorldId(worldId) + ".json");
        JsonObject obj = new JsonObject();
        obj.addProperty("worldId", worldId);
        JsonArray arr = new JsonArray();
        mods.forEach(arr::add);
        obj.add("installedModifiers", arr);
        try {
            Files.writeString(file, GSON.toJson(obj));
        } catch (IOException e) {
            logger.error("[FPixel Loader] Failed saving world modifiers", e);
        }
    }

    public List<JsonObject> getBuiltinClientCatalog() {
        List<JsonObject> list = new ArrayList<>();
        list.add(makeCatalogEntry(
                "fpixel-fill",
                "FPixel Fill Command",
                "1.0.0",
                "Jay_V0",
                "both",
                "Chunk fill: /frun fill <startY> <endY> [blok] [all|safe|oneside] & /frun undo."
        ));
        list.add(makeCatalogEntry(
                "fpixel-empty",
                "FPixel Empty Command",
                "1.0.0",
                "Jay_V0",
                "both",
                "Chunk empty: /frun empty [startY endY] [all|liquid] (zonder Y = hele chunk)."
        ));
        list.add(makeCatalogEntry(
                "fpixel-sodium-boost",
                "FPixel Sodium FPS Boost",
                "1.0.0",
                "FPixelTeam",
                "client",
                "Client-sided Sodium-stijl FPS & render optimalisaties: particles, clouds, entity distance & /fpixelclient sodium."
        ));
        list.add(makeCatalogEntry(
                "fpixel-essential-suite",
                "FPixel Essential QoL & Social",
                "1.0.0",
                "FPixelTeam",
                "client",
                "Client-sided Essential-stijl features: Fullbright/Gamma, FOV Zoom & /fpixelclient essential."
        ));
        return list;
    }

    private static JsonObject makeCatalogEntry(String id, String name, String version, String author, String scope, String desc) {
        JsonObject obj = new JsonObject();
        obj.addProperty("id", id);
        obj.addProperty("name", name);
        obj.addProperty("version", version);
        obj.addProperty("author", author);
        obj.addProperty("scope", scope);
        obj.addProperty("targetVersion", "26.3");
        obj.addProperty("description", desc);
        return obj;
    }

    public List<String> getClientInstanceModifiers() {
        return getWorldModifiers(CLIENT_INSTANCE_ID);
    }

    public boolean installToClientInstance(String modifierId) {
        if (!downloadPackageIfNeeded(modifierId)) return false;
        List<String> mods = getClientInstanceModifiers();
        if (mods.stream().noneMatch(m -> m.equalsIgnoreCase(modifierId))) {
            mods.add(modifierId);
            saveWorldModifiers(CLIENT_INSTANCE_ID, mods);
        }
        if (isHostRunning()) {
            loadIntoHost(CLIENT_INSTANCE_ID, modifierId);
            if (activeWorldId != null) {
                loadIntoHost(activeWorldId, modifierId);
            }
        }
        return true;
    }

    public boolean removeFromClientInstance(String modifierId) {
        List<String> mods = getClientInstanceModifiers();
        boolean removed = mods.removeIf(m -> m.equalsIgnoreCase(modifierId));
        if (removed) {
            saveWorldModifiers(CLIENT_INSTANCE_ID, mods);
        }
        if (activeWorldId != null) {
            removeFromWorld(activeWorldId, modifierId);
        }
        if (isHostRunning()) {
            hostClient.unloadModifier(CLIENT_INSTANCE_ID, modifierId);
            if (activeWorldId != null) {
                hostClient.unloadModifier(activeWorldId, modifierId);
            }
        }
        return removed;
    }

    public void syncUpdatesFromCatalog(List<JsonObject> remoteCatalog) {
        List<String> installed = getClientInstanceModifiers();
        if (installed.isEmpty() || remoteCatalog == null) return;
        for (JsonObject mod : remoteCatalog) {
            String id = mod.has("id") ? mod.get("id").getAsString() : "";
            String remoteVer = mod.has("version") ? mod.get("version").getAsString() : "";
            if (id.isBlank() || remoteVer.isBlank()) continue;
            if (installed.stream().noneMatch(m -> m.equalsIgnoreCase(id))) continue;

            Path verFile = packagesDir.resolve(id.toLowerCase() + ".version");
            String localVer = Files.exists(verFile) ? safeRead(verFile).trim() : "";
            if (!remoteVer.equals(localVer)) {
                if (downloadPackage(id, true)) {
                    try { Files.writeString(verFile, remoteVer); } catch (IOException ignored) {}
                    if (isHostRunning()) {
                        loadIntoHost(CLIENT_INSTANCE_ID, id);
                    }
                    logger.info("[FPixel Loader] Auto-updated modifier {} -> v{} (no loader rebuild needed)", id, remoteVer);
                }
            }
        }
    }

    private static String safeRead(Path p) {
        try { return Files.readString(p); } catch (IOException e) { return ""; }
    }

    public boolean downloadPackageIfNeeded(String modifierId) {
        return downloadPackage(modifierId, false);
    }

    public boolean downloadPackage(String modifierId, boolean forceRemote) {
        String safeId = modifierId.toLowerCase().replaceAll("[^a-z0-9-_]", "");
        Path target = packagesDir.resolve(safeId + ".fpmod");
        if (!forceRemote && Files.exists(target)) return true;

        if (!forceRemote) {
            try (InputStream is = LocalModifierManager.class.getResourceAsStream("/fpixel-packages/" + safeId + ".fpmod")) {
                if (is != null) {
                    Files.copy(is, target, StandardCopyOption.REPLACE_EXISTING);
                    return true;
                }
            } catch (IOException ignored) {}
        }

        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(portalUrl + "/api/modifiers/" + safeId + "/download"))
                    .GET()
                    .build();
            HttpResponse<byte[]> resp = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (resp.statusCode() == 200 && resp.body().length > 0) {
                Files.write(target, resp.body());
                return true;
            }
        } catch (Exception e) {
            logger.warn("[FPixel Loader] Download failed for {}: {}", safeId, e.getMessage());
        }
        return Files.exists(target);
    }

    public boolean installToWorld(String worldId, String modifierId) {
        if (worldId == null || worldId.isBlank()) return false;
        if (!downloadPackageIfNeeded(modifierId)) return false;

        List<String> mods = getWorldModifiers(worldId);
        if (mods.stream().noneMatch(m -> m.equalsIgnoreCase(modifierId))) {
            mods.add(modifierId);
            saveWorldModifiers(worldId, mods);
        }
        if (worldId.equals(activeWorldId) && isHostRunning()) {
            loadIntoHost(worldId, modifierId);
        }
        return true;
    }

    public boolean removeFromWorld(String worldId, String modifierId) {
        if (worldId == null || worldId.isBlank()) return false;
        List<String> mods = getWorldModifiers(worldId);
        boolean removed = mods.removeIf(m -> m.equalsIgnoreCase(modifierId));
        if (removed) {
            saveWorldModifiers(worldId, mods);
            if (worldId.equals(activeWorldId) && isHostRunning()) {
                hostClient.unloadModifier(worldId, modifierId);
            }
        }
        return removed;
    }

    private void loadIntoHost(String worldId, String modifierId) {
        Path pkg = packagesDir.resolve(modifierId.toLowerCase() + ".fpmod");
        if (!Files.exists(pkg)) return;
        hostClient.loadModifier(worldId, modifierId, pkg.toAbsolutePath().toString(), storageDir.toAbsolutePath().toString());
    }

    private String sanitizeWorldId(String name) {
        return name.replaceAll("[^a-zA-Z0-9_-]", "_");
    }

    // ==================== Event Dispatching ====================

    public void dispatchPlayerJoin(ServerPlayer player) {
        if (activeWorldId == null || !isHostRunning()) return;
        JsonObject payload = new JsonObject();
        payload.add("Player", serializePlayer(player));
        dispatchAsync("PlayerJoin", payload);
    }

    public boolean dispatchBlockBreak(ServerPlayer player, ServerLevel world, BlockPos pos) {
        if (activeWorldId == null || !isHostRunning()) return false;
        String key = pos.getX() + "," + pos.getY() + "," + pos.getZ();
        if (breakGuard.contains(key)) return false;

        JsonObject payload = new JsonObject();
        payload.add("Player", serializePlayer(player));
        payload.add("Block", serializeBlockPos(activeWorldId, pos));
        Identifier id = BuiltInRegistries.BLOCK.getKey(world.getBlockState(pos).getBlock());
        payload.addProperty("BlockType", id.toString());
        return dispatchSync("BlockBreak", payload);
    }

    public boolean dispatchInteract(ServerPlayer player, String action, BlockPos clickedPos, ServerLevel world, ItemStack item) {
        if (activeWorldId == null || !isHostRunning()) return false;
        JsonObject payload = new JsonObject();
        payload.add("Player", serializePlayer(player));
        payload.addProperty("Action", action);
        if (clickedPos != null) {
            payload.add("ClickedBlock", serializeBlockPos(activeWorldId, clickedPos));
            payload.addProperty("ClickedBlockType", BuiltInRegistries.BLOCK.getKey(world.getBlockState(clickedPos).getBlock()).toString());
        }
        payload.addProperty("ItemType", item != null && !item.isEmpty() ? BuiltInRegistries.ITEM.getKey(item.getItem()).toString() : "minecraft:air");
        return dispatchSync("PlayerInteract", payload);
    }

    public void dispatchCommand(ServerPlayer player, String cmd, String[] args) {
        if (activeWorldId == null) return;
        if (!isHostRunning()) {
            player.sendSystemMessage(Component.literal("§c[FPixel Loader] C# Modifier Host is niet actief (controleer .NET 10 installatie)."), false);
            return;
        }
        if (getClientInstanceModifiers().isEmpty()) {
            player.sendSystemMessage(Component.literal("§e[FPixel Loader] Geen modifiers geïnstalleerd! Open §bOptions -> FPixel Modifiers §eom modifiers toe te voegen."), false);
            return;
        }
        JsonObject payload = new JsonObject();
        payload.add("Player", serializePlayer(player));
        payload.addProperty("Command", cmd);
        JsonArray arr = new JsonArray();
        for (String a : args) arr.add(a);
        payload.add("Args", arr);
        dispatchAsync("Command", payload);
    }

    public void dispatchClientJoin() {
        if (!isHostRunning() || getClientInstanceModifiers().isEmpty()) return;
        var cp = Minecraft.getInstance().player;
        if (cp == null) return;
        JsonObject payload = new JsonObject();
        payload.add("Player", serializeLocalClientPlayer(cp));
        hostClient.dispatchEvent(CLIENT_INSTANCE_ID, "PlayerJoin", payload).whenComplete((resp, err) -> {
            if (err == null && resp != null && resp.has("actions")) {
                Minecraft.getInstance().execute(() -> executeClientOnlyActions(resp.getAsJsonArray("actions")));
            }
        });
    }

    public void dispatchClientCommand(String cmd, String[] args) {
        if (!isHostRunning()) return;
        var cp = Minecraft.getInstance().player;
        if (cp == null) return;
        JsonObject payload = new JsonObject();
        payload.add("Player", serializeLocalClientPlayer(cp));
        payload.addProperty("Command", cmd);
        JsonArray arr = new JsonArray();
        for (String a : args) arr.add(a);
        payload.add("Args", arr);
        hostClient.dispatchEvent(CLIENT_INSTANCE_ID, "Command", payload).whenComplete((resp, err) -> {
            if (err == null && resp != null && resp.has("actions")) {
                Minecraft.getInstance().execute(() -> executeClientOnlyActions(resp.getAsJsonArray("actions")));
            }
        });
    }

    private JsonObject serializeLocalClientPlayer(net.minecraft.client.player.LocalPlayer p) {
        JsonObject obj = new JsonObject();
        obj.addProperty("Uuid", p.getStringUUID());
        obj.addProperty("Name", p.getName().getString());
        obj.addProperty("IsBedrock", false);
        JsonObject loc = new JsonObject();
        loc.addProperty("World", CLIENT_INSTANCE_ID);
        loc.addProperty("X", p.getX());
        loc.addProperty("Y", p.getY());
        loc.addProperty("Z", p.getZ());
        loc.addProperty("Yaw", p.getYRot());
        loc.addProperty("Pitch", p.getXRot());
        obj.add("Location", loc);
        return obj;
    }

    private void executeClientOnlyActions(JsonArray actions) {
        if (actions == null) return;
        var cp = Minecraft.getInstance().player;
        for (JsonElement el : actions) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            String action = obj.has("action") ? obj.get("action").getAsString() : "";
            JsonObject p = obj.has("params") && obj.get("params").isJsonObject()
                    ? obj.getAsJsonObject("params") : new JsonObject();
            switch (action) {
                case "sendMessage" -> {
                    if (cp != null) cp.sendSystemMessage(Component.literal(getString(p, "message", "")));
                }
                case "sendActionBar" -> {
                    if (cp != null) cp.sendOverlayMessage(Component.literal(getString(p, "message", "")));
                }
                case "showForm" -> {
                    if (p.has("form") && p.get("form").isJsonObject()) {
                        Minecraft.getInstance().setScreenAndShow(new ModifierFormScreen(this, p.getAsJsonObject("form")));
                    }
                }
                case "setClientOption" -> applyClientOption(getString(p, "option", ""), getString(p, "value", ""));
            }
        }
    }

    public void sendFormResponse(String formId, String selectedButtonId, boolean closed) {
        if (!isHostRunning()) return;
        if (activeServer != null && activeWorldId != null) {
            ServerPlayer player = activeServer.getPlayerList().getPlayers().stream().findFirst().orElse(null);
            if (player != null) {
                JsonObject payload = new JsonObject();
                payload.add("Player", serializePlayer(player));
                payload.addProperty("FormId", formId);
                if (selectedButtonId != null) payload.addProperty("SelectedButtonId", selectedButtonId);
                payload.addProperty("Closed", closed);
                dispatchAsync("FormResponse", payload);
            }
        }
        var cp = Minecraft.getInstance().player;
        if (cp != null) {
            JsonObject payload = new JsonObject();
            payload.add("Player", serializeLocalClientPlayer(cp));
            payload.addProperty("FormId", formId);
            if (selectedButtonId != null) payload.addProperty("SelectedButtonId", selectedButtonId);
            payload.addProperty("Closed", closed);
            hostClient.dispatchEvent(CLIENT_INSTANCE_ID, "FormResponse", payload).whenComplete((resp, err) -> {
                if (err == null && resp != null && resp.has("actions")) {
                    Minecraft.getInstance().execute(() -> executeClientOnlyActions(resp.getAsJsonArray("actions")));
                }
            });
        }
    }

    private boolean dispatchSync(String eventType, JsonObject payload) {
        try {
            JsonObject resp = hostClient.dispatchEvent(activeWorldId, eventType, payload).get(800, TimeUnit.MILLISECONDS);
            if (resp != null && resp.has("actions")) {
                executeActions(resp.getAsJsonArray("actions"));
            }
            return resp != null && resp.has("cancel") && resp.get("cancel").getAsBoolean();
        } catch (Exception e) {
            return false;
        }
    }

    private void dispatchAsync(String eventType, JsonObject payload) {
        hostClient.dispatchEvent(activeWorldId, eventType, payload).whenComplete((resp, err) -> {
            if (err != null) {
                logger.warn("[FPixel Loader] Async event {} failed: {}", eventType, err.getMessage());
                return;
            }
            if (resp != null && resp.has("actions") && activeServer != null) {
                activeServer.execute(() -> executeActions(resp.getAsJsonArray("actions")));
            }
        });
    }

    private String handleBlockQuery(String worldId, int x, int y, int z) {
        if (activeServer == null) return "minecraft:air";
        ServerLevel world = activeServer.overworld();
        if (world == null) return "minecraft:air";
        if (activeServer.isSameThread()) {
            return BuiltInRegistries.BLOCK.getKey(world.getBlockState(new BlockPos(x, y, z)).getBlock()).toString();
        }
        try {
            return activeServer.submit(() ->
                    BuiltInRegistries.BLOCK.getKey(world.getBlockState(new BlockPos(x, y, z)).getBlock()).toString()
            ).get(2, TimeUnit.SECONDS);
        } catch (Exception e) {
            return "minecraft:air";
        }
    }

    private String handleChunkQuery(String worldId, int chunkX, int chunkZ, int minY, int maxY) {
        if (activeServer == null) return "";
        ServerLevel world = activeServer.overworld();
        if (world == null) return "";

        java.util.function.Supplier<String> task = () -> {
            StringBuilder sb = new StringBuilder();
            int clampedMin = Math.max(world.getMinY(), minY);
            int clampedMax = Math.min(world.getMaxY(), maxY);
            int minX = chunkX << 4;
            int minZ = chunkZ << 4;
            for (int x = minX; x < minX + 16; x++) {
                for (int z = minZ; z < minZ + 16; z++) {
                    for (int y = clampedMin; y <= clampedMax; y++) {
                        var state = world.getBlockState(new BlockPos(x, y, z));
                        if (!state.isAir()) {
                            sb.append(x).append(',').append(y).append(',').append(z)
                                    .append('=').append(BuiltInRegistries.BLOCK.getKey(state.getBlock())).append(';');
                        }
                    }
                }
            }
            return sb.toString();
        };

        if (activeServer.isSameThread()) {
            return task.get();
        }
        try {
            return activeServer.submit(task).get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            return "";
        }
    }

    private void executeActions(JsonArray actions) {
        if (actions == null || activeServer == null) return;
        ServerLevel world = activeServer.overworld();
        for (JsonElement el : actions) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            String action = obj.has("action") ? obj.get("action").getAsString() : "";
            JsonObject p = obj.has("params") && obj.get("params").isJsonObject()
                    ? obj.getAsJsonObject("params") : new JsonObject();
            try {
                executeSingleAction(action, world, p);
            } catch (Exception e) {
                logger.warn("[FPixel Loader] Action {} failed: {}", action, e.getMessage());
            }
        }
    }

    private void executeSingleAction(String action, ServerLevel world, JsonObject p) {
        switch (action) {
            case "sendMessage" -> {
                ServerPlayer pl = getPlayer(p);
                if (pl != null) pl.sendSystemMessage(Component.literal(getString(p, "message", "")), false);
            }
            case "broadcastMessage" -> {
                String msg = getString(p, "message", "");
                activeServer.getPlayerList().broadcastSystemMessage(Component.literal(msg), false);
            }
            case "sendActionBar" -> {
                ServerPlayer pl = getPlayer(p);
                if (pl != null) pl.sendSystemMessage(Component.literal(getString(p, "message", "")), true);
            }
            case "sendTitle" -> {
                ServerPlayer pl = getPlayer(p);
                if (pl != null) {
                    pl.connection.send(new ClientboundSetTitleTextPacket(Component.literal(getString(p, "title", ""))));
                    pl.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(getString(p, "subtitle", ""))));
                }
            }
            case "showForm" -> {
                if (p.has("form") && p.get("form").isJsonObject()) {
                    JsonObject form = p.getAsJsonObject("form");
                    Minecraft.getInstance().execute(() ->
                            Minecraft.getInstance().setScreenAndShow(new ModifierFormScreen(this, form)));
                }
            }
            case "giveItem" -> {
                ServerPlayer pl = getPlayer(p);
                if (pl != null) {
                    Identifier id = Identifier.tryParse(getString(p, "itemType", "minecraft:stone"));
                    Item item = id != null ? BuiltInRegistries.ITEM.getValue(id) : Items.STONE;
                    pl.getInventory().add(new ItemStack(item, getInt(p, "amount", 1)));
                }
            }
            case "teleport" -> {
                ServerPlayer pl = getPlayer(p);
                if (pl != null && world != null) {
                    pl.teleportTo(world, getDouble(p, "x", 0), getDouble(p, "y", 64), getDouble(p, "z", 0),
                            Set.of(), pl.getYRot(), pl.getXRot(), false);
                }
            }
            case "applyEffect" -> {
                ServerPlayer pl = getPlayer(p);
                if (pl != null) {
                    String eff = getString(p, "effectType", "SPEED").toUpperCase();
                    var effect = eff.equals("SPEED") ? MobEffects.SPEED : MobEffects.HASTE;
                    pl.addEffect(new MobEffectInstance(effect, getInt(p, "duration", 100), getInt(p, "amplifier", 0)));
                }
            }
            case "setVelocity" -> {
                ServerPlayer pl = getPlayer(p);
                if (pl != null) {
                    pl.setDeltaMovement(getDouble(p, "vx", 0), getDouble(p, "vy", 0), getDouble(p, "vz", 0));
                    pl.needsSync = true;
                }
            }
            case "playPlayerSound" -> {
                ServerPlayer pl = getPlayer(p);
                if (pl != null && world != null) {
                    Identifier id = Identifier.tryParse(getString(p, "sound", "minecraft:entity.experience_orb.pickup"));
                    SoundEvent ev = id != null ? BuiltInRegistries.SOUND_EVENT.getValue(id) : null;
                    if (ev != null) {
                        world.playSound(null, pl.blockPosition(), ev, SoundSource.PLAYERS,
                                (float) getDouble(p, "volume", 1.0), (float) getDouble(p, "pitch", 1.0));
                    }
                }
            }
            case "spawnParticle" -> {
                if (world != null) {
                    world.sendParticles(ParticleTypes.CLOUD,
                            getDouble(p, "x", 0), getDouble(p, "y", 64), getDouble(p, "z", 0),
                            getInt(p, "count", 10), getDouble(p, "offsetX", 0.2),
                            getDouble(p, "offsetY", 0.2), getDouble(p, "offsetZ", 0.2), 0.02);
                }
            }
            case "setBlock" -> {
                if (world != null) {
                    Identifier id = Identifier.tryParse(getString(p, "blockType", "minecraft:air"));
                    Block block = id != null ? BuiltInRegistries.BLOCK.getValue(id) : Blocks.AIR;
                    world.setBlockAndUpdate(new BlockPos(getInt(p, "x", 0), getInt(p, "y", 64), getInt(p, "z", 0)), block.defaultBlockState());
                }
            }
            case "breakBlockNaturally" -> {
                if (world != null) {
                    int x = getInt(p, "x", 0), y = getInt(p, "y", 64), z = getInt(p, "z", 0);
                    String key = x + "," + y + "," + z;
                    breakGuard.add(key);
                    try {
                        world.destroyBlock(new BlockPos(x, y, z), true);
                    } finally {
                        breakGuard.remove(key);
                    }
                }
            }
            case "spawnEntity" -> {
                if (world != null) {
                    Identifier id = Identifier.tryParse(getString(p, "entityType", "minecraft:pig"));
                    EntityType<?> type = id != null ? BuiltInRegistries.ENTITY_TYPE.getValue(id) : null;
                    if (type != null) {
                        var ent = type.create(world, EntitySpawnReason.COMMAND);
                        if (ent != null) {
                            ent.snapTo(getDouble(p, "x", 0), getDouble(p, "y", 64), getDouble(p, "z", 0), 0, 0);
                            world.addFreshEntity(ent);
                        }
                    }
                }
            }
            case "setTime" -> {
                if (world != null) {
                    try {
                        world.getClass().getMethod("setDayTime", long.class).invoke(world, p.get("time").getAsLong());
                    } catch (Exception ignored) {}
                }
            }
            case "setGameMode" -> {
                ServerPlayer pl = getPlayer(p);
                if (pl != null) {
                    String gm = getString(p, "gameMode", "SURVIVAL").toUpperCase();
                    GameType mode = switch (gm) {
                        case "CREATIVE" -> GameType.CREATIVE;
                        case "ADVENTURE" -> GameType.ADVENTURE;
                        case "SPECTATOR" -> GameType.SPECTATOR;
                        default -> GameType.SURVIVAL;
                    };
                    pl.setGameMode(mode);
                }
            }
            case "setClientOption" -> {
                String opt = getString(p, "option", "");
                String val = getString(p, "value", "");
                Minecraft.getInstance().execute(() -> applyClientOption(opt, val));
            }
        }
    }

    private void applyClientOption(String opt, String val) {
        var opts = Minecraft.getInstance().options;
        if (opts == null) return;
        try {
            switch (opt) {
                case "fov" -> opts.fov().set((int) Double.parseDouble(val));
                case "gamma" -> opts.gamma().set(Double.parseDouble(val));
                case "maxFps" -> opts.framerateLimit().set((int) Double.parseDouble(val));
                case "entityDistance" -> opts.entityDistanceScaling().set(Double.parseDouble(val));
                default -> logger.info("[FPixel Loader] Applied client optimization {}={}", opt, val);
            }
        } catch (Exception e) {
            logger.debug("[FPixel Loader] Option {}={} skipped: {}", opt, val, e.getMessage());
        }
    }

    private JsonObject serializePlayer(ServerPlayer p) {
        JsonObject obj = new JsonObject();
        obj.addProperty("Uuid", p.getStringUUID());
        obj.addProperty("Name", p.getName().getString());
        obj.addProperty("IsBedrock", false);

        JsonObject loc = new JsonObject();
        loc.addProperty("World", activeWorldId != null ? activeWorldId : "local");
        loc.addProperty("X", p.getX());
        loc.addProperty("Y", p.getY());
        loc.addProperty("Z", p.getZ());
        loc.addProperty("Yaw", p.getYRot());
        loc.addProperty("Pitch", p.getXRot());
        obj.add("Location", loc);

        obj.addProperty("Health", p.getHealth());
        obj.addProperty("FoodLevel", p.getFoodData().getFoodLevel());
        obj.addProperty("GameMode", p.gameMode.getGameModeForPlayer().getName().toUpperCase());
        obj.addProperty("IsSneaking", p.isShiftKeyDown());
        ItemStack hand = p.getMainHandItem();
        obj.addProperty("HeldItem", hand.isEmpty() ? "minecraft:air" : BuiltInRegistries.ITEM.getKey(hand.getItem()).toString());
        return obj;
    }

    private JsonObject serializeBlockPos(String worldId, BlockPos pos) {
        JsonObject obj = new JsonObject();
        obj.addProperty("World", worldId);
        obj.addProperty("X", pos.getX());
        obj.addProperty("Y", pos.getY());
        obj.addProperty("Z", pos.getZ());
        return obj;
    }

    private ServerPlayer getPlayer(JsonObject p) {
        if (activeServer == null) return null;
        String uuidStr = getString(p, "playerUuid", null);
        if (uuidStr == null) return null;
        try {
            return activeServer.getPlayerList().getPlayer(UUID.fromString(uuidStr));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String getString(JsonObject obj, String key, String def) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString() : def;
    }

    private static int getInt(JsonObject obj, String key, int def) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsInt() : def;
    }

    private static double getDouble(JsonObject obj, String key, double def) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsDouble() : def;
    }
}
