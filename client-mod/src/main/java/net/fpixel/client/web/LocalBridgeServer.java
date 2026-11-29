package net.fpixel.client.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.fpixel.client.modifiers.LocalModifierManager;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Local loopback HTTP bridge (127.0.0.1) allowing the WebBrowser's exploreModifiers tab
 * to 1-click install or remove C# modifiers directly into the local Client Mod.
 */
public class LocalBridgeServer {
    private final Logger logger;
    private final LocalModifierManager manager;
    private HttpServer server;
    private int port;

    public LocalBridgeServer(Logger logger, LocalModifierManager manager) {
        this.logger = logger;
        this.manager = manager;
    }

    public void start() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            port = server.getAddress().getPort();

            server.createContext("/install", exchange -> {
                addCors(exchange);
                Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
                String modId = params.get("id");
                String worldId = params.get("world");

                if (modId == null || modId.isBlank()) {
                    sendJson(exchange, 400, "{\"success\":false,\"error\":\"Missing id\"}");
                    return;
                }
                boolean ok = (worldId != null && !worldId.isBlank())
                        ? manager.installToWorld(worldId, modId)
                        : manager.installToClientInstance(modId);
                if (ok) {
                    sendJson(exchange, 200, "{\"success\":true,\"id\":\"" + escape(modId) + "\"}");
                } else {
                    sendJson(exchange, 500, "{\"success\":false,\"error\":\"Download or install failed\"}");
                }
            });

            server.createContext("/remove", exchange -> {
                addCors(exchange);
                Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
                String modId = params.get("id");
                String worldId = params.get("world");
                boolean ok = modId != null && ((worldId != null && !worldId.isBlank())
                        ? manager.removeFromWorld(worldId, modId)
                        : manager.removeFromClientInstance(modId));
                sendJson(exchange, 200, "{\"success\":" + ok + "}");
            });

            server.createContext("/status", exchange -> {
                addCors(exchange);
                sendJson(exchange, 200, "{\"ok\":true,\"hostRunning\":" + manager.isHostRunning() + "}");
            });

            server.setExecutor(null);
            server.start();
            logger.info("[FPixel Client] LocalBridgeServer listening on http://127.0.0.1:{}", port);
        } catch (IOException e) {
            logger.warn("[FPixel Client] Could not start LocalBridgeServer: {}", e.getMessage());
        }
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    public String getBridgeUrl() {
        return "http://127.0.0.1:" + port;
    }

    private void addCors(HttpExchange ex) {
        ex.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
        ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
    }

    private void sendJson(HttpExchange ex, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private Map<String, String> parseQuery(String query) {
        Map<String, String> map = new HashMap<>();
        if (query == null) return map;
        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length == 2) {
                map.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                        URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
            }
        }
        return map;
    }

    private String escape(String s) {
        return s.replace("\"", "\\\"");
    }
}
