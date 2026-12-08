package formulaengine.ui;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Відповідь API: код, тип вмісту, тіло й додаткові заголовки. */
record Response(int status, String contentType, byte[] body, Map<String, String> headers) {

    static Response json(int status, Object value) {
        return new Response(status, "application/json; charset=utf-8", Json.write(value).getBytes(StandardCharsets.UTF_8), Map.of());
    }

    static Response error(int status, String message) {
        return json(status, Json.object("ok", false, "error", message));
    }
}
