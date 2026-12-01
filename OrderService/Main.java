import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;

public class Main {
    static final HttpClient HTTP = HttpClient.newHttpClient();

    static String dbUrl() {
        return env("DB_URL", "jdbc:postgresql://postgres:5432/orders_db");
    }

    static String dbUser() {
        return env("DB_USER", "postgres");
    }

    static String dbPassword() {
        return env("DB_PASSWORD", "postgres");
    }

    static String catalogUrl() {
        return env("CATALOG_URL", "http://catalog-service:8081");
    }

    static String notificationUrl() {
        return env("NOTIFICATION_URL", "http://notification-service:8083");
    }

    static String env(String key, String fallback) {
        String val = System.getenv(key);
        return (val == null || val.isBlank()) ? fallback : val;
    }

    public static void main(String[] args) throws Exception {
        Class.forName("org.postgresql.Driver");
        initDatabaseWithRetry();

        HttpServer server = HttpServer.create(new InetSocketAddress(8082), 0);
        server.createContext("/orders", Main::handleOrders);
        server.start();
        System.out.println("OrderService запущен на порту 8082");
    }

    static void initDatabaseWithRetry() throws InterruptedException {
        String sql = """
            CREATE TABLE IF NOT EXISTS orders (
                id SERIAL PRIMARY KEY,
                item_id INT NOT NULL,
                item_name TEXT NOT NULL,
                quantity INT NOT NULL,
                total_price INT NOT NULL
            )
            """;
        for (int attempt = 1; attempt <= 20; attempt++) {
            try (Connection conn = DriverManager.getConnection(dbUrl(), dbUser(), dbPassword());
                 Statement st = conn.createStatement()) {
                st.execute(sql);
                System.out.println("Подключение к PostgreSQL установлено, таблица orders готова");
                return;
            } catch (SQLException e) {
                System.out.println("Ожидание PostgreSQL (попытка " + attempt + "/20)...");
                Thread.sleep(2000);
            }
        }
        throw new RuntimeException("Не удалось подключиться к PostgreSQL");
    }

    static void handleOrders(HttpExchange ex) throws IOException {
        String method = ex.getRequestMethod();
        String path = ex.getRequestURI().getPath();

        if (!"/orders".equals(path)) {
            sendJson(ex, 404, "{\"error\":\"Не найдено\"}");
            return;
        }

        if ("GET".equals(method)) {
            try (Connection conn = DriverManager.getConnection(dbUrl(), dbUser(), dbPassword());
                 Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT id, item_id, item_name, quantity, total_price FROM orders ORDER BY id")) {
                StringBuilder sb = new StringBuilder("[");
                boolean first = true;
                while (rs.next()) {
                    if (!first) sb.append(",");
                    sb.append(String.format(Locale.ROOT,
                            "{\"id\":%d,\"itemId\":%d,\"itemName\":\"%s\",\"quantity\":%d,\"totalPrice\":%d}",
                            rs.getInt("id"),
                            rs.getInt("item_id"),
                            escape(rs.getString("item_name")),
                            rs.getInt("quantity"),
                            rs.getInt("total_price")));
                    first = false;


}
                sb.append("]");
                sendJson(ex, 200, sb.toString());
            } catch (SQLException e) {
                sendJson(ex, 500, "{\"error\":\"Ошибка чтения из БД: " + escape(e.getMessage()) + "\"}");
            }
            return;
        }

        if ("POST".equals(method)) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            int itemId = extractInt(body, "itemId", 1);
            int quantity = Math.max(1, extractInt(body, "quantity", 1));

            try {
                HttpRequest getItemReq = HttpRequest.newBuilder()
                        .uri(URI.create(catalogUrl() + "/items/" + itemId))
                        .GET()
                        .build();
                HttpResponse<String> itemResp = HTTP.send(getItemReq, HttpResponse.BodyHandlers.ofString());

                if (itemResp.statusCode() == 404) {
                    sendJson(ex, 404, "{\"error\":\"Товар с таким id не найден в CatalogService\"}");
                    return;
                }
                if (itemResp.statusCode() != 200) {
                    sendJson(ex, 502, "{\"error\":\"Ошибка обращения к CatalogService\"}");
                    return;
                }

                String itemName = extractString(itemResp.body(), "name", "Товар #" + itemId);
                int itemPrice = extractInt(itemResp.body(), "price", 100);
                int totalPrice = itemPrice * quantity;

                int orderId;
                String insertSql = "INSERT INTO orders (item_id, item_name, quantity, total_price) VALUES (?, ?, ?, ?) RETURNING id";
                try (Connection conn = DriverManager.getConnection(dbUrl(), dbUser(), dbPassword());
                     PreparedStatement ps = conn.prepareStatement(insertSql)) {
                    ps.setInt(1, itemId);
                    ps.setString(2, itemName);
                    ps.setInt(3, quantity);
                    ps.setInt(4, totalPrice);
                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        orderId = rs.getInt(1);
                    }
                }

                String notifMsg = "Оформлен заказ #" + orderId + ": " + itemName + " x" + quantity + " на сумму " + totalPrice + " руб.";
                String notifJson = "{\"message\":\"" + escape(notifMsg) + "\"}";
                HttpRequest sendNotifReq = HttpRequest.newBuilder()
                        .uri(URI.create(notificationUrl() + "/notifications"))
                        .header("Content-Type", "application/json; charset=utf-8")
                        .POST(HttpRequest.BodyPublishers.ofString(notifJson, StandardCharsets.UTF_8))
                        .build();
                HTTP.send(sendNotifReq, HttpResponse.BodyHandlers.ofString());

                String resultJson = String.format(Locale.ROOT,
                        "{\"id\":%d,\"itemId\":%d,\"itemName\":\"%s\",\"quantity\":%d,\"totalPrice\":%d,\"status\":\"CREATED\"}",
                        orderId, itemId, escape(itemName), quantity, totalPrice);
                sendJson(ex, 201, resultJson);
            } catch (Exception e) {
                sendJson(ex, 500, "{\"error\":\"Ошибка при создании заказа: " + escape(e.getMessage()) + "\"}");
            }
            return;
        }

        sendJson(ex, 405, "{\"error\":\"Метод не поддерживается\"}");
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

    static int


extractInt(String json, String key, int fallback) {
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
