package net.fpixel.client.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fpixel.client.modifiers.LocalModifierManager;
import net.fpixel.client.web.EmbeddedBrowserWindow;
import net.fpixel.client.web.LocalBridgeServer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * In-game FPixel Loader screen under Options -> FPixel Modifiers:
 * Manages Client-Sided modifiers installed on the user's Minecraft client instance
 * (works everywhere, both on FPixel and outside FPixel on any server or singleplayer).
 */
public class ExploreModifiersScreen extends Screen {
    private final Screen parent;
    private final LocalModifierManager manager;
    private final LocalBridgeServer bridgeServer;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();

    private String statusMessage = "Client Instance Modifiers (werkt overal, ook buiten FPixel)";
    private EditBox searchBox;
    private List<JsonObject> catalog;
    private boolean fetchedRemote = false;

    public ExploreModifiersScreen(Screen parent, LocalModifierManager manager, LocalBridgeServer bridgeServer) {
        super(Component.literal("FPixel Modifiers — Client Instance"));
        this.parent = parent;
        this.manager = manager;
        this.bridgeServer = bridgeServer;
        this.catalog = new ArrayList<>(manager.getBuiltinClientCatalog());
    }

    @Override
    protected void init() {
        this.clearWidgets();

        this.addRenderableWidget(Button.builder(Component.literal("WebBrowser (exploreModifiers)"), b -> {
            EmbeddedBrowserWindow.openExploreModifiers(manager.getPortalUrl(), bridgeServer.getBridgeUrl());
            statusMessage = "WebBrowser geopend op exploreModifiers tab!";
        }).bounds(20, 18, 200, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("Ververs Catalogus"), b -> {
            fetchedRemote = false;
            fetchCatalogAsync();
        }).bounds(228, 18, 130, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("Sluiten"), b -> onClose())
                .bounds(this.width - 80, 18, 60, 20).build());

        String prevQuery = searchBox != null ? searchBox.getValue() : "";
        searchBox = new EditBox(this.font, 20, 46, 220, 18, Component.literal("Zoek..."));
        searchBox.setHint(Component.literal("Zoek client modifier..."));
        searchBox.setValue(prevQuery);
        this.addRenderableWidget(searchBox);

        if (!fetchedRemote) {
            fetchedRemote = true;
            fetchCatalogAsync();
        }

        List<String> installed = manager.getClientInstanceModifiers();
        String query = searchBox.getValue() != null ? searchBox.getValue().toLowerCase().trim() : "";

        int y = 76;
        for (JsonObject mod : catalog) {
            if (y > this.height - 46) break;
            String id = mod.has("id") ? mod.get("id").getAsString() : "";
            String name = mod.has("name") ? mod.get("name").getAsString() : id;
            if (!query.isBlank() && !name.toLowerCase().contains(query) && !id.toLowerCase().contains(query)) {
                continue;
            }

            boolean isInstalled = installed.stream().anyMatch(x -> x.equalsIgnoreCase(id));
            String btnLabel = isInstalled ? "Verwijderen (Client)" : "Installeren (Client)";

            this.addRenderableWidget(Button.builder(Component.literal(btnLabel), b -> {
                if (isInstalled) {
                    manager.removeFromClientInstance(id);
                    statusMessage = name + " verwijderd van je Client Instance.";
                } else {
                    boolean ok = manager.installToClientInstance(id);
                    statusMessage = ok ? name + " geïnstalleerd op je Client Instance!" : "Installatie mislukt.";
                }
                init();
            }).bounds(this.width - 175, y, 155, 20).build());

            y += 32;
        }
    }

    private void fetchCatalogAsync() {
        statusMessage = "Client modifiers ophalen van " + manager.getPortalUrl() + "...";
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(manager.getPortalUrl() + "/api/client/compat?platform=java&version=26.3&scope=client"))
                .timeout(Duration.ofSeconds(4))
                .GET()
                .build();
        http.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
            if (err != null || resp.statusCode() != 200) {
                if (this.minecraft != null) {
                    this.minecraft.execute(() -> statusMessage = "Ingebouwde client modifiers geladen (offline modus)");
                }
                return;
            }
            try {
                JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
                Map<String, JsonObject> merged = new LinkedHashMap<>();
                for (JsonObject b : manager.getBuiltinClientCatalog()) {
                    merged.put(b.get("id").getAsString().toLowerCase(), b);
                }
                if (root.has("modifiers") && root.get("modifiers").isJsonArray()) {
                    JsonArray arr = root.getAsJsonArray("modifiers");
                    for (JsonElement el : arr) {
                        if (el.isJsonObject()) {
                            JsonObject m = el.getAsJsonObject();
                            String id = m.has("id") ? m.get("id").getAsString().toLowerCase() : "";
                            if (!id.isBlank()) merged.put(id, m);
                        }
                    }
                }
                List<JsonObject> loaded = new ArrayList<>(merged.values());
                manager.syncUpdatesFromCatalog(loaded);
                if (this.minecraft != null) {
                    this.minecraft.execute(() -> {
                        this.catalog = loaded;
                        this.statusMessage = loaded.size() + " client modifiers beschikbaar (werkt ook buiten FPixel)";
                        this.init();
                    });
                }
            } catch (Exception e) {
                if (this.minecraft != null) {
                    this.minecraft.execute(() -> statusMessage = "Ingebouwde client modifiers geladen");
                }
            }
        });
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);

        String query = (searchBox != null && searchBox.getValue() != null) ? searchBox.getValue().toLowerCase().trim() : "";
        int y = 78;
        for (JsonObject mod : catalog) {
            if (y > this.height - 46) break;
            String id = mod.has("id") ? mod.get("id").getAsString() : "";
            String name = mod.has("name") ? mod.get("name").getAsString() : id;
            String ver = mod.has("version") ? mod.get("version").getAsString() : "1.0.0";
            String desc = mod.has("description") ? mod.get("description").getAsString() : "";
            if (!query.isBlank() && !name.toLowerCase().contains(query) && !id.toLowerCase().contains(query)) {
                continue;
            }
            graphics.text(this.font, name + " (v" + ver + ") [CLIENT INSTANCE]", 20, y, 0xFFFFFFFF);
            graphics.text(this.font, desc.length() > 64 ? desc.substring(0, 64) + "..." : desc, 20, y + 11, 0xFF94A3B8);
            y += 32;
        }

        graphics.text(this.font,
                "Status: " + statusMessage + " | C# Host: " + (manager.isHostRunning() ? "Online" : "Offline"),
                20, this.height - 20, 0xFFA7F3D0);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreenAndShow(parent);
        }
    }
}
