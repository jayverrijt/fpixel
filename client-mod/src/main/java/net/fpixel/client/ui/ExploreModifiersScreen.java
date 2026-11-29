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
import java.util.ArrayList;
import java.util.List;

/**
 * In-game FPixel Loader screen featuring:
 * - exploreModifiers tab (live catalog from FPixel Portal)
 * - WebBrowser launcher for the web exploreModifiers tab
 * - Local world modifier management (Add / Remove; updates handled centrally)
 */
public class ExploreModifiersScreen extends Screen {
    private final Screen parent;
    private final LocalModifierManager manager;
    private final LocalBridgeServer bridgeServer;
    private final HttpClient http = HttpClient.newHttpClient();

    private String activeTab = "exploreModifiers";
    private String selectedWorldId;
    private String statusMessage = "Klaar";
    private EditBox searchBox;
    private List<JsonObject> catalog = new ArrayList<>();

    public ExploreModifiersScreen(Screen parent, LocalModifierManager manager, LocalBridgeServer bridgeServer) {
        super(Component.literal("FPixel Loader — exploreModifiers"));
        this.parent = parent;
        this.manager = manager;
        this.bridgeServer = bridgeServer;
        this.selectedWorldId = manager.getActiveWorldId() != null ? manager.getActiveWorldId() : "default_local";
    }

    @Override
    protected void init() {
        this.clearWidgets();

        this.addRenderableWidget(Button.builder(Component.literal("exploreModifiers"), b -> {
            activeTab = "exploreModifiers";
            init();
        }).bounds(20, 18, 130, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("Lokale Werelden"), b -> {
            activeTab = "worlds";
            init();
        }).bounds(156, 18, 120, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("WebBrowser (exploreModifiers)"), b -> {
            EmbeddedBrowserWindow.openExploreModifiers(manager.getPortalUrl(), bridgeServer.getBridgeUrl());
            statusMessage = "WebBrowser geopend op exploreModifiers tab!";
        }).bounds(282, 18, 190, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("Sluiten"), b -> onClose())
                .bounds(this.width - 80, 18, 60, 20).build());

        if (activeTab.equals("exploreModifiers")) {
            searchBox = new EditBox(this.font, 20, 48, 220, 18, Component.literal("Zoek..."));
            searchBox.setHint(Component.literal("Zoek C# modifier..."));
            this.addRenderableWidget(searchBox);

            this.addRenderableWidget(Button.builder(Component.literal("Ververs"), b -> fetchCatalogAsync())
                    .bounds(248, 47, 70, 20).build());

            if (catalog.isEmpty()) {
                fetchCatalogAsync();
            }

            List<String> installed = manager.getWorldModifiers(selectedWorldId);
            String query = searchBox.getValue() != null ? searchBox.getValue().toLowerCase().trim() : "";

            int y = 78;
            for (JsonObject mod : catalog) {
                if (y > this.height - 46) break;
                String id = mod.has("id") ? mod.get("id").getAsString() : "";
                String name = mod.has("name") ? mod.get("name").getAsString() : id;
                if (!query.isBlank() && !name.toLowerCase().contains(query) && !id.toLowerCase().contains(query)) {
                    continue;
                }

                boolean isInstalled = installed.stream().anyMatch(x -> x.equalsIgnoreCase(id));
                String btnLabel = isInstalled ? "Verwijderen" : "Toevoegen (" + selectedWorldId + ")";

                this.addRenderableWidget(Button.builder(Component.literal(btnLabel), b -> {
                    if (isInstalled) {
                        manager.removeFromWorld(selectedWorldId, id);
                        statusMessage = name + " verwijderd uit " + selectedWorldId;
                    } else {
                        boolean ok = manager.installToWorld(selectedWorldId, id);
                        statusMessage = ok ? name + " toegevoegd aan " + selectedWorldId + "!" : "Download mislukt (draait web portal?)";
                    }
                    init();
                }).bounds(this.width - 190, y, 170, 20).build());

                y += 30;
            }
        } else {
            List<String> worlds = manager.getLocalWorldIds();
            if (worlds.isEmpty()) worlds = List.of("default_local");

            int wx = 20;
            for (String w : worlds) {
                this.addRenderableWidget(Button.builder(Component.literal(w), b -> {
                    selectedWorldId = w;
                    init();
                }).bounds(wx, 50, 120, 20).build());
                wx += 126;
                if (wx > this.width - 140) break;
            }

            List<String> installed = manager.getWorldModifiers(selectedWorldId);
            int y = 84;
            for (String modId : installed) {
                if (y > this.height - 46) break;
                this.addRenderableWidget(Button.builder(Component.literal("Verwijderen"), b -> {
                    manager.removeFromWorld(selectedWorldId, modId);
                    statusMessage = modId + " verwijderd uit " + selectedWorldId;
                    init();
                }).bounds(this.width - 130, y, 110, 20).build());
                y += 26;
            }
        }
    }

    private void fetchCatalogAsync() {
        statusMessage = "Modifiers ophalen voor Java 26.3...";
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(manager.getPortalUrl() + "/api/client/compat?platform=java&version=26.3"))
                .GET()
                .build();
        http.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
            if (err != null || resp.statusCode() != 200) {
                statusMessage = "Offline / Portal niet bereikbaar (" + manager.getPortalUrl() + ")";
                return;
            }
            try {
                JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
                List<JsonObject> loaded = new ArrayList<>();
                if (root.has("modifiers") && root.get("modifiers").isJsonArray()) {
                    JsonArray arr = root.getAsJsonArray("modifiers");
                    for (JsonElement el : arr) {
                        if (el.isJsonObject()) loaded.add(el.getAsJsonObject());
                    }
                }
                if (this.minecraft != null) {
                    this.minecraft.execute(() -> {
                        this.catalog = loaded;
                        this.statusMessage = loaded.size() + " C# modifiers geladen (Bedrock & Java)";
                        this.init();
                    });
                }
            } catch (Exception e) {
                statusMessage = "Fout bij parsen catalogus.";
            }
        });
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);

        if (activeTab.equals("exploreModifiers")) {
            String query = (searchBox != null && searchBox.getValue() != null) ? searchBox.getValue().toLowerCase().trim() : "";
            int y = 82;
            for (JsonObject mod : catalog) {
                if (y > this.height - 46) break;
                String id = mod.has("id") ? mod.get("id").getAsString() : "";
                String name = mod.has("name") ? mod.get("name").getAsString() : id;
                String ver = mod.has("version") ? mod.get("version").getAsString() : "1.0.0";
                String scope = mod.has("scope") ? mod.get("scope").getAsString().toUpperCase() : "BOTH";
                String desc = mod.has("description") ? mod.get("description").getAsString() : "";
                if (!query.isBlank() && !name.toLowerCase().contains(query) && !id.toLowerCase().contains(query)) {
                    continue;
                }
                graphics.text(this.font, name + " (v" + ver + ") [" + scope + " | Bedrock & Java]", 20, y, 0xFFFFFFFF);
                graphics.text(this.font, desc.length() > 68 ? desc.substring(0, 68) + "..." : desc, 20, y + 11, 0xFF94A3B8);
                y += 30;
            }
        } else {
            graphics.text(this.font, "Geïnstalleerde modifiers voor wereld: " + selectedWorldId, 20, 74, 0xFFFFD700);
            int y = 88;
            for (String modId : manager.getWorldModifiers(selectedWorldId)) {
                if (y > this.height - 46) break;
                graphics.text(this.font, "• " + modId, 24, y, 0xFF34D399);
                y += 26;
            }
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
