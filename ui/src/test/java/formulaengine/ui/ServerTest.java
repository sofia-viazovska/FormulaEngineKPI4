package formulaengine.ui;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Справжній HTTP-сервер на вільному порту: сторінка, статичні файли, API по мережі, захист від виходу з каталогу. */
class ServerTest {

    @TempDir
    Path folder;

    private Server server;
    private final HttpClient client = HttpClient.newHttpClient();
    private static final String BOOK = "/api/b/%D0%91%D1%8E%D0%B4%D0%B6%D0%B5%D1%82";

    @BeforeEach
    void start() throws IOException {
        Library library = new Library(folder);
        library.create("Бюджет", Library.Kind.BUDGET);
        server = new Server(library, 0);
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    private HttpResponse<String> request(String method, String path, String body) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + path))
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void theStartPageAndItsScriptAndStylesAreServedWithTheRightTypes() throws Exception {
        HttpResponse<String> page = request("GET", "/", "");
        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.headers().firstValue("Content-Type")).contains("text/html; charset=utf-8");
        assertThat(page.body()).contains("<title>Formula Engine — книги</title>");
        assertThat(request("GET", "/book.html", "").body()).contains("id=\"grid\"");
        assertThat(request("GET", "/app.js", "").headers().firstValue("Content-Type")).contains("text/javascript; charset=utf-8");
        assertThat(request("GET", "/style.css", "").headers().firstValue("Content-Type")).contains("text/css; charset=utf-8");
    }

    @Test
    void theApiWorksOverHttpIncludingAUtf8BodyAndEncodedQuery() throws Exception {
        HttpResponse<String> put = request("PUT", BOOK + "/cell?sheet=%D0%91%D1%8E%D0%B4%D0%B6%D0%B5%D1%82&addr=D1", "Привіт");
        assertThat(put.statusCode()).isEqualTo(200);
        assertThat(put.body()).contains("\"a\":\"D1\",\"input\":\"Привіт\"");
        assertThat(request("GET", BOOK + "/state", "").body()).contains("Привіт");
        assertThat(Files.readString(folder.resolve("Бюджет.json"))).contains("Привіт");
    }

    @Test
    void anErrorIsAnHttpErrorWithAJsonReason() throws Exception {
        HttpResponse<String> bad = request("PUT", BOOK + "/cell?sheet=Бюджет&addr=!!", "x");
        assertThat(bad.statusCode()).isEqualTo(400);
        assertThat(bad.body()).contains("\"ok\":false");
        assertThat(request("GET", "/api/nothing", "").statusCode()).isEqualTo(404);
        assertThat(request("GET", BOOK + "/nothing", "").statusCode()).isEqualTo(404);
        assertThat(request("GET", "/api/b/%D0%9D%D0%B5%D0%BC%D0%B0/state", "").statusCode()).isEqualTo(404);
        assertThat(request("GET", "/api/b/x", "").statusCode()).isEqualTo(404);
    }

    @Test
    void theBookListCanCreateRenameAndDeleteBooksOverHttp() throws Exception {
        assertThat(request("GET", "/api/books", "").body()).contains("\"name\":\"Бюджет\"", "\"sheets\":1", "\"formulas\":4");
        assertThat(request("POST", "/api/books?name=%D0%9D%D0%BE%D0%B2%D0%B0&kind=blank", "").body()).contains("\"name\":\"Нова\"");
        assertThat(request("POST", "/api/books?name=%D0%9D%D0%BE%D0%B2%D0%B0", "").statusCode()).isEqualTo(400);
        assertThat(request("POST", "/api/books/rename?from=%D0%9D%D0%BE%D0%B2%D0%B0&to=Two", "").body()).contains("\"name\":\"Two\"").doesNotContain("Нова");
        assertThat(request("POST", "/api/books/delete?name=Two", "").body()).doesNotContain("Two");
        assertThat(folder.resolve(".trash")).isDirectoryContaining("glob:**Two-*.json");
        assertThat(request("POST", "/api/books/delete?name=Two", "").statusCode()).isEqualTo(404);
        assertThat(request("POST", "/api/books?name=..%2Fx", "").statusCode()).isEqualTo(400);
        assertThat(request("POST", "/api/books", "").statusCode()).isEqualTo(400);
        assertThat(request("POST", "/api/books/unknown", "").statusCode()).isEqualTo(404);
    }

    @Test
    void anExportedBookCanBeImportedAsANewOne() throws Exception {
        String exported = request("GET", BOOK + "/export", "").body();
        assertThat(request("POST", "/api/books/import?name=Copy", exported).body()).contains("\"name\":\"Copy\"");
        assertThat(request("POST", "/api/books/import?name=Bad", "not json").statusCode()).isEqualTo(409);
        assertThat(folder.resolve("Bad.json")).doesNotExist();
    }

    @Test
    void onlyTheThreeKnownFileTypesAreServedAndNothingOutsideTheWebFolder() throws Exception {
        assertThat(request("GET", "/nothing.html", "").statusCode()).isEqualTo(404);
        assertThat(request("GET", "/pom.xml", "").statusCode()).isEqualTo(404);
        assertThat(request("GET", "/..%2Fserver.class", "").statusCode()).isEqualTo(404);
        assertThat(request("GET", "/web/index.html", "").statusCode()).isEqualTo(404);
    }

    @Test
    void aHeadRequestGetsTheHeadersWithoutABody() throws Exception {
        HttpResponse<String> head = request("HEAD", "/", "");
        assertThat(head.statusCode()).isEqualTo(200);
        assertThat(head.body()).isEmpty();
    }

    @Test
    void queryParametersAreDecodedAndAllowEmptyAndBareNames() {
        assertThat(Server.parseQuery(null)).isEmpty();
        assertThat(Server.parseQuery("")).isEmpty();
        assertThat(Server.parseQuery("a=1&b=%D1%82&c&d=")).containsExactlyInAnyOrderEntriesOf(Map.of("a", "1", "b", "т", "c", "", "d", ""));
    }

    @Test
    void jsonEscapesControlCharactersQuotesAndBackslashes() {
        assertThat(Json.write(Map.of("k", "a\"b\\c\nd\te\rf\u0001"))).isEqualTo("{\"k\":\"a\\\"b\\\\c\\nd\\te\\rf\\u0001\"}");
        assertThat(Json.write(List.of(1, 2L, 1.5, true, "x"))).isEqualTo("[1,2,1.5,true,\"x\"]");
        assertThat(Json.write(java.util.Arrays.asList("a", null))).isEqualTo("[\"a\",null]");
    }
}
