import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

public class Main {
    record Notification(int id, String message) {
        String toJson() {
            return String.format("{\"id\":%d,\"message\":\"%s\"}", id, escape(message));
        }
    }

    static final List<Notification> LOGS = new CopyOnWriteArrayList<>();
    static final AtomicInteger SEQ = new AtomicInteger(1);

    public static void main(String[] args) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(8083), 0);
        server.createContext("/notifications", Main::handleNotifications);
        server.start();
        System.out.println("NotificationService запущен на порту 8083");
    }

    static void handleNotifications(HttpExchange ex) throws IOException {
        String method = ex.getRequestMethod();
        String path = ex.getRequestURI().getPath();

        if ("GET".equals(method) && "/notifications".equals(path)) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < LOGS.size(); i++) {
                if (i > 0) sb.append(",");
                sb.append(LOGS.get(i).toJson());
            }
            sb.append("]");
            sendJson(ex, 200, sb.toString());
            return;
        }

        if ("POST".equals(method) && "/notifications".equals(path)) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String msg = extractString(body, "message", "Получено уведомление о заказе");
            int id = SEQ.getAndIncrement();
            Notification n = new Notification(id, msg);
            LOGS.add(n);
            System.out.println("ОТПРАВЛЕНО УВЕДОМЛЕНИЕ #" + id + ": " + msg);
            sendJson(ex, 201, n.toJson());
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
