package formulaengine.ui;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import formulaengine.workbook.Sheet;
import formulaengine.workbook.Workbook;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Запускає CRUD-інтерфейс: {@code java -cp ... formulaengine.ui.Server [порт [папка]]}; за замовчуванням порт 8080 і папка
 * {@code workbooks}. Слухає лише 127.0.0.1. Запити обробляються в одному потоці (виконавець за замовчуванням), бо бібліотека
 * не потокобезпечна.
 */
public final class Server {

    private static final Map<String, String> TYPES = Map.of(
            "html", "text/html; charset=utf-8", "js", "text/javascript; charset=utf-8", "css", "text/css; charset=utf-8");

    private static final String BOOK_PREFIX = "/api/b/";

    /** Найбільше тіло запиту: знімок книги з імпорту; більше — 413, а не читання в пам'ять без меж. */
    static final int MAX_BODY_BYTES = 8 * 1024 * 1024;

    private final Library library;
    private final HttpServer http;

    private final int maxBody;

    Server(Library library, int port) throws IOException {
        this(library, port, MAX_BODY_BYTES);
    }

    Server(Library library, int port, int maxBody) throws IOException {
        this.library = library;
        this.maxBody = maxBody;
        this.http = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        http.createContext("/", this::handle);
    }

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        Library library = new Library(java.nio.file.Path.of(args.length > 1 ? args[1] : "workbooks"));
        library.seedIfEmpty();
        Server server = new Server(library, port);
        server.http.start();
        System.out.println("Formula Engine UI: http://127.0.0.1:" + port + "/");
    }

    int port() {
        return http.getAddress().getPort();
    }

    void start() {
        http.start();
    }

    void stop() {
        http.stop(0);
    }

    /** Невеликий бюджет, щоб було що показати: числа, формули між клітинками, SUMIF і текст. */
    static Workbook demo() {
        Workbook book = new Workbook();
        Sheet sheet = book.addSheet("Бюджет");
        book.transaction("Початкові дані", () -> fill(sheet));
        book.versions().save("Початковий бюджет");
        return book;
    }

    private static void fill(Sheet sheet) {
        String[][] rows = {
                {"Стаття", "Категорія", "Сума"},
                {"Оренда", "житло", "12000"},
                {"Продукти", "їжа", "8500"},
                {"Транспорт", "дорога", "1800"},
                {"Кафе", "їжа", "2400"},
                {"Інтернет", "житло", "350"}};
        for (int r = 0; r < rows.length; r++) {
            for (int c = 0; c < rows[r].length; c++) {
                sheet.setCell(new formulaengine.ref.CellAddress(c + 1, r + 1), rows[r][c]);
            }
        }
        sheet.setCell("E1", "Разом");
        sheet.setCell("F1", "=SUM([.C2:.C6])");
        sheet.setCell("E2", "Їжа");
        sheet.setCell("F2", "=SUMIF([.B2:.B6];\"їжа\";[.C2:.C6])");
        sheet.setCell("E3", "Частка їжі");
        sheet.setCell("F3", "=ROUND([.F2]/[.F1]*100;1)&\"%\"");
        sheet.setCell("E4", "Середнє");
        sheet.setCell("F4", "=ROUND(AVERAGE([.C2:.C6]);2)");
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            Response response = foreignOrigin(exchange) ? Response.error(403, "forbidden: foreign Host or Origin")
                    : path.startsWith("/api/") ? api(exchange, path) : resource(path);
            exchange.getResponseHeaders().set("Content-Type", response.contentType());
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            response.headers().forEach((name, value) -> exchange.getResponseHeaders().set(name, value));
            byte[] body = exchange.getRequestMethod().equals("HEAD") ? new byte[0] : response.body();
            exchange.sendResponseHeaders(response.status(), body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            }
        }
    }

    /**
     * Сервер слухає лише 127.0.0.1, та цього мало: чужа сторінка в браузері користувача може слати запити на 127.0.0.1 (CSRF) або
     * підмінити ім'я хоста на адресу сервера (DNS rebinding). Тому {@code Host} має бути адресою цього сервера, а {@code Origin},
     * якщо він є, — його ж походженням.
     */
    private boolean foreignOrigin(HttpExchange exchange) {
        int port = port();
        java.util.List<String> hosts = java.util.List.of("127.0.0.1:" + port, "localhost:" + port);
        String host = exchange.getRequestHeaders().getFirst("Host");
        if (host == null || !hosts.contains(host.toLowerCase(java.util.Locale.ROOT))) {
            return true;
        }
        String origin = exchange.getRequestHeaders().getFirst("Origin");
        return origin != null && hosts.stream().noneMatch(h -> origin.equalsIgnoreCase("http://" + h));
    }

    private Response api(HttpExchange exchange, String path) throws IOException {
        String declared = exchange.getRequestHeaders().getFirst("Content-Length");
        if (declared != null && declared.matches("\\d+") && (declared.length() > 9 || Long.parseLong(declared) > maxBody)) {
            return Response.error(413, "request body is larger than " + maxBody + " bytes");
        }
        byte[] body = exchange.getRequestBody().readNBytes(maxBody + 1);
        if (body.length > maxBody) {
            return Response.error(413, "request body is larger than " + maxBody + " bytes");
        }
        String method = exchange.getRequestMethod();
        Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
        try {
            if (path.startsWith(BOOK_PREFIX)) {
                String rest = path.substring(BOOK_PREFIX.length());
                int slash = rest.indexOf('/');
                if (slash > 0) {
                    return library.api(rest.substring(0, slash)).handle(method, "/api" + rest.substring(slash), query, body);
                }
                return Response.error(404, "unknown endpoint: " + method + " " + path);
            }
            return books(method, path, query, body);
        } catch (Library.NoSuchBookException e) {
            return Response.error(404, e.getMessage());
        } catch (IllegalArgumentException e) {
            return Response.error(400, e.getMessage());
        } catch (IOException | RuntimeException e) {
            return Response.error(409, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    /** Операції над самою папкою книг: список, створення, імпорт, перейменування, видалення. */
    private Response books(String method, String path, Map<String, String> query, byte[] body) throws IOException {
        switch (method + " " + path) {
            case "GET /api/books" -> {
                return Response.json(200, Json.object("ok", true, "books", library.list()));
            }
            case "POST /api/books" -> library.create(name(query, "name"), Library.Kind.of(query.get("kind")));
            case "POST /api/books/import" -> library.importAs(name(query, "name"), body);
            case "POST /api/books/rename" -> library.rename(name(query, "from"), name(query, "to"));
            case "POST /api/books/delete" -> library.delete(name(query, "name"));
            default -> {
                return Response.error(404, "unknown endpoint: " + method + " " + path);
            }
        }
        return Response.json(200, Json.object("ok", true, "books", library.list()));
    }

    private static String name(Map<String, String> query, String key) {
        String value = query.get(key);
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException("missing parameter: " + key);
        }
        return value;
    }

    static Map<String, String> parseQuery(String raw) {
        Map<String, String> query = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return query;
        }
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            String name = eq < 0 ? pair : pair.substring(0, eq);
            String value = eq < 0 ? "" : pair.substring(eq + 1);
            query.put(URLDecoder.decode(name, StandardCharsets.UTF_8), URLDecoder.decode(value, StandardCharsets.UTF_8));
        }
        return query;
    }

    private static Response resource(String path) throws IOException {
        String file = path.equals("/") ? "index.html" : path.substring(1);
        String extension = file.substring(file.lastIndexOf('.') + 1);
        if (file.contains("..") || file.contains("/") || !TYPES.containsKey(extension)) {
            return Response.error(404, "not found");
        }
        try (InputStream in = Server.class.getResourceAsStream("/web/" + file)) {
            if (in == null) {
                return Response.error(404, "not found");
            }
            return new Response(200, TYPES.get(extension), in.readAllBytes(), Map.of());
        }
    }
}
