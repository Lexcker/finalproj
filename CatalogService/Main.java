import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public class Main {
    record Item(int id, String name, int price) {
        String toJson() {
            return String.format("{\"id\":%d,\"name\":\"%s\",\"price\":%d}", id, escape(name), price);
        }
    }

    static final Map<Integer, Item> ITEMS = new ConcurrentHashMap<>();
    static final AtomicInteger SEQ = new AtomicInteger(1);

    public static void main(String[] args) throws IOException {
        ITEMS.put(1, new Item(1, "Кофе", 250));
        ITEMS.put(2, new Item(2, "Сэндвич", 400));
        SEQ.set(3);

        HttpServer server = HttpServer.create(new InetSocketAddress(8081), 0);
        server.createContext("/items", Main::handleItems);
        server.start();
        System.out.println("CatalogService запущен на порту 8081");
    }

    static void handleItems(HttpExchange ex) throws IOException {
        String method = ex.getRequestMethod();
        String path = ex.getRequestURI().getPath();

        if ("GET".equals(method) && "/items".equals(path)) {
            StringBuilder sb = new StringBuilder("[");
            boolean first = true;
            for (Item item : ITEMS.values()) {
                if (!first) sb.append(",");
                sb.append(item.toJson());
                first = false;
            }
            sb.append("]");
            sendJson(ex, 200, sb.toString());
            return;
        }

        if ("GET".equals(method) && path.startsWith("/items/")) {
            String rawId = path.substring("/items/".length());
            try {
                int id = Integer.parseInt(rawId);
                Item item = ITEMS.get(id);
                if (item == null) {
                    sendJson(ex, 404, "{\"error\":\"Товар не найден\"}");
                } else {
                    sendJson(ex, 200, item.toJson());
                }
            } catch (NumberFormatException e) {
                sendJson(ex, 400, "{\"error\":\"Некорректный id\"}");
            }
            return;
        }

        if ("POST".equals(method) && "/items".equals(path)) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String name = extractString(body, "name", "Новый товар");
            int price = extractInt(body, "price", 100);
            int id = SEQ.getAndIncrement();
            Item item = new Item(id, name, price);
            ITEMS.put(id, item);
            sendJson(ex, 201, item.toJson());
            return;
        }

        sendJson(ex, 404, "{\"error\":\"Не найдено\"}");
    }

    static String extractString(String json, String key, String fallback) {
        String pattern = "\"" + key + "\"";
        int idx = json.indexOf(pattern);
        if (idx == -1) return fallback;
        int colon = json.indexOf(":", idx + pattern.length());
        if (colon == -1) return fallback;
        int q1 = json.indexOf("\"", colon + 1);
        if (q1 == -1) return fallback;
        int q2 = json.indexOf("\"", q1 + 1);
        if (q2 == -1) return fallback;
        return json.substring(q1 + 1, q2);
    }

    static int extractInt(String json, String key, int fallback) {
        String pattern = "\"" + key + "\"";
        int idx = json.indexOf(pattern);
        if (idx == -1) return fallback;
        int colon = json.indexOf(":", idx + pattern.length());
        if (colon == -1) return fallback;
        String tail = json.substring(colon + 1).replaceAll("[^0-9-].*", "").trim();
        try {
            return Integer.parseInt(tail);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

        static String escape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') {
                sb.append("\\\\");
            } else if (c == '"') {
                sb.append("\\\"");
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    static void sendJson(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}

