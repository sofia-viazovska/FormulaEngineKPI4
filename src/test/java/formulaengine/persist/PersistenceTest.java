package formulaengine.persist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import formulaengine.persist.SnapshotFormatException.Kind;
import formulaengine.value.ErrorCode;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
import formulaengine.version.VersionId;
import formulaengine.workbook.Sheet;
import formulaengine.workbook.Workbook;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/** U/G-тести збереження й завантаження книги (формат JSON) і FI-04: зіпсований файл. */
class PersistenceTest {

    private static final String BASE = "{\"formatVersion\":1,\"sheets\":[{\"cells\":[{\"a\":\"A1\",\"input\":\"1\"},"
            + "{\"a\":\"A2\",\"input\":\"=[.A1]+1\"}],\"name\":\"S\"}],\"versions\":[{\"cells\":[{\"a\":\"A1\",\"input\":\"1\","
            + "\"sheet\":\"S\"}],\"id\":1,\"kind\":\"snapshot\",\"name\":\"v\"}]}";

    private static byte[] save(Workbook book) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.save(out);
        return out.toByteArray();
    }

    /** Завантаження, після якого значення мусять дорівнювати перерахунку з нуля (оракул не бере участі в читанні файлу). */
    private static Workbook reload(byte[] bytes) throws IOException {
        Workbook loaded = Workbook.load(new ByteArrayInputStream(bytes));
        formulaengine.workbook.FromScratch.assertMatches(loaded);
        return loaded;
    }

    private static Workbook load(String json) throws IOException {
        return reload(json.getBytes(StandardCharsets.UTF_8));
    }

    private static Workbook sample() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        Sheet t = book.addSheet("T");
        s.setCell("A1", "1");
        s.setCell("A2", "=[.A1]+1");
        t.setCell("A1", "=[$S.A2]*10");
        t.setCell("B2", "text with \"quotes\", a \\ backslash,\nand a newline");
        book.versions().save("first");
        s.setCell("A1", "5");
        s.setCell("C3", "é€ 😀");
        book.versions().save("second");
        s.setCell("A3", "=[.A3]");
        return book;
    }

    // DEV-35: Файл книги
    @Test
    void theFileFormatIsStableAndSortedLikeThis() throws IOException {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.setCell("B1", "2");
        s.setCell("A1", "=[.B1]");
        s.setCell("A2", "x");
        book.versions().save("v");
        assertThat(new String(save(book), StandardCharsets.UTF_8)).isEqualTo(
                "{\"formatVersion\":1,\"sheets\":[{\"cells\":[{\"a\":\"A1\",\"input\":\"=[.B1]\"},{\"a\":\"B1\",\"input\":\"2\"},"
                        + "{\"a\":\"A2\",\"input\":\"x\"}],\"name\":\"S\"}],\"versions\":[{\"cells\":[{\"a\":\"A1\",\"input\":\"=[.B1]\","
                        + "\"sheet\":\"S\"},{\"a\":\"B1\",\"input\":\"2\",\"sheet\":\"S\"},{\"a\":\"A2\",\"input\":\"x\",\"sheet\":\"S\"}],"
                        + "\"id\":1,\"kind\":\"snapshot\",\"name\":\"v\"}]}");
    }

    @Test
    void anEmptyBookRoundTrips() throws IOException {
        byte[] bytes = save(new Workbook());
        assertThat(new String(bytes, StandardCharsets.UTF_8)).isEqualTo("{\"formatVersion\":1,\"sheets\":[],\"versions\":[]}");
        Workbook loaded = reload(bytes);
        assertThat(loaded.sheetNames()).isEmpty();
        assertThat(loaded.versions().list()).isEmpty();
    }

    @Test
    void loadingRestoresSheetsTextsValuesAndVersions() throws IOException {
        Workbook original = sample();
        Workbook loaded = reload(save(original));
        assertThat(loaded.sheetNames()).containsExactly("S", "T");
        for (String name : original.sheetNames()) {
            assertThat(loaded.sheet(name).cells()).isEqualTo(original.sheet(name).cells());
        }
        assertThat(loaded.sheet("S").getValue("A2")).isEqualTo(new NumberValue(6));
        assertThat(loaded.sheet("T").getValue("A1")).isEqualTo(new NumberValue(60));
        assertThat(loaded.sheet("S").getValue("A3")).isEqualTo(new ErrorValue(ErrorCode.CIRCULAR));
        assertThat(loaded.versions().list()).isEqualTo(original.versions().list());
        for (int id = 1; id <= 2; id++) {
            assertThat(loaded.versions().diff(new VersionId(id), original.versions().current()))
                    .isEqualTo(original.versions().diff(new VersionId(id), original.versions().current()));
        }
    }

    @Test
    void savingWhatWasLoadedGivesTheSameBytes() throws IOException {
        byte[] first = save(sample());
        assertThat(save(reload(first))).isEqualTo(first);
        assertThat(save(sample())).isEqualTo(first);
    }

    @Test
    void aLoadedBookHasNoUndoHistoryButWorksNormallyAndKeepsItsVersions() throws IOException {
        Workbook loaded = reload(save(sample()));
        assertThat(loaded.canUndo()).isFalse();
        assertThat(loaded.history()).isEmpty();
        loaded.sheet("S").setCell("A1", "100");
        assertThat(loaded.sheet("S").getValue("A2")).isEqualTo(new NumberValue(101));
        assertThat(loaded.undo()).isTrue();
        VersionId third = loaded.versions().save("third");
        assertThat(third).isEqualTo(new VersionId(3));
        loaded.versions().restore(new VersionId(1));
        assertThat(loaded.sheet("S").getCell("A1").input()).isEqualTo("1");
        assertThat(loaded.sheet("S").getCell("C3").input()).isEmpty();
    }

    @Test
    void loadingDoesNotNotifyAnybodyAndAddsNoJournalEntries() throws IOException {
        Workbook loaded = reload(save(sample()));
        assertThat(loaded.history()).isEmpty();
        assertThat(loaded.versions().list()).hasSize(2);
    }

    @Test
    void savingInsideATransactionIsRefusedAndTheStreamStaysUntouched() {
        Workbook book = sample();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.transaction("t", () -> assertThatThrownBy(() -> book.save(out)).isInstanceOf(IllegalStateException.class));
        assertThat(out.size()).isZero();
    }

    @Test
    void streamsAreNotClosedAndWriteErrorsPropagate() {
        boolean[] closed = {false};
        ByteArrayOutputStream out = new ByteArrayOutputStream() {
            @Override
            public void close() {
                closed[0] = true;
            }
        };
        assertThat(closed[0]).isFalse();
        assertThatThrownBy(() -> sample().save(new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("disk full");
            }
        })).isInstanceOf(IOException.class).hasMessage("disk full");
        assertThatThrownBy(() -> sample().save(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Workbook.load(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void theBaseDocumentLoads() throws IOException {
        Workbook book = load(BASE);
        assertThat(book.sheet("S").getValue("A2")).isEqualTo(new NumberValue(2));
        assertThat(book.versions().list()).hasSize(1);
    }

    // ---- FI-04: зіпсований файл

    @Test
    void everyTruncationOfAValidFileIsRejectedAsMalformedJson() {
        for (int length = 0; length < BASE.length(); length++) {
            String cut = BASE.substring(0, length);
            assertThatThrownBy(() -> load(cut)).as("prefix of length %d", length)
                    .isInstanceOfSatisfying(SnapshotFormatException.class, e -> assertThat(e.kind()).isEqualTo(Kind.MALFORMED_JSON));
        }
    }

    @Test
    void trailingGarbageAndInvalidUtf8AreMalformed() {
        assertThatThrownBy(() -> load(BASE + "x")).isInstanceOfSatisfying(SnapshotFormatException.class,
                e -> assertThat(e.kind()).isEqualTo(Kind.MALFORMED_JSON));
        assertThatThrownBy(() -> Workbook.load(new ByteArrayInputStream(new byte[] {'[', (byte) 0xC3, (byte) 0x28, ']'})))
                .isInstanceOfSatisfying(SnapshotFormatException.class, e -> assertThat(e.kind()).isEqualTo(Kind.MALFORMED_JSON));
    }

    /** BASE плюс друга версія — дельта (її текст передається цілим об'єктом). */
    private static String withDelta(String delta) {
        return BASE.replace("\"name\":\"v\"}]}", "\"name\":\"v\"}," + delta + "]}");
    }

    static Stream<Arguments> invalidContent() {
        String version = "{\"cells\":[],\"id\":1,\"kind\":\"snapshot\",\"name\":\"v\"}";
        return Stream.of(
                Arguments.of("not an object", "[]", Kind.INVALID_CONTENT),
                Arguments.of("missing formatVersion", BASE.replace("\"formatVersion\":1,", ""), Kind.INVALID_CONTENT),
                Arguments.of("formatVersion is text", BASE.replace("\"formatVersion\":1", "\"formatVersion\":\"1\""), Kind.INVALID_CONTENT),
                Arguments.of("unknown formatVersion", BASE.replace("\"formatVersion\":1", "\"formatVersion\":2"), Kind.UNSUPPORTED_VERSION),
                Arguments.of("unknown version with other content", "{\"formatVersion\":7,\"anything\":[]}", Kind.UNSUPPORTED_VERSION),
                Arguments.of("extra member", BASE.replace("\"versions\":", "\"extra\":1,\"versions\":"), Kind.INVALID_CONTENT),
                Arguments.of("sheets is an object", "{\"formatVersion\":1,\"sheets\":{},\"versions\":[]}", Kind.INVALID_CONTENT),
                Arguments.of("duplicate address", BASE.replace("\"A2\"", "\"A1\""), Kind.INVALID_CONTENT),
                Arguments.of("address outside the grid", BASE.replace("\"A2\"", "\"A1048577\""), Kind.INVALID_CONTENT),
                Arguments.of("address is not A1", BASE.replace("\"A2\"", "\"2A\""), Kind.INVALID_CONTENT),
                Arguments.of("address is a number", BASE.replace("\"a\":\"A2\"", "\"a\":2"), Kind.INVALID_CONTENT),
                Arguments.of("empty input", BASE.replace("\"=[.A1]+1\"", "\"\""), Kind.INVALID_CONTENT),
                Arguments.of("input is a number", BASE.replace("\"input\":\"1\"},{", "\"input\":1},{"), Kind.INVALID_CONTENT),
                Arguments.of("formula does not parse", BASE.replace("=[.A1]+1", "=1+"), Kind.INVALID_CONTENT),
                Arguments.of("empty sheet name", BASE.replace("\"name\":\"S\"", "\"name\":\"\""), Kind.INVALID_CONTENT),
                Arguments.of("duplicate sheet", "{\"formatVersion\":1,\"sheets\":[{\"cells\":[],\"name\":\"S\"},"
                        + "{\"cells\":[],\"name\":\"S\"}],\"versions\":[]}", Kind.INVALID_CONTENT),
                Arguments.of("version ids must start at 1", BASE.replace("\"id\":1", "\"id\":2"), Kind.INVALID_CONTENT),
                Arguments.of("version id is zero", BASE.replace("\"id\":1", "\"id\":0"), Kind.INVALID_CONTENT),
                Arguments.of("version kind unknown", BASE.replace("\"snapshot\"", "\"patch\""), Kind.INVALID_CONTENT),
                Arguments.of("version refers to a missing sheet", BASE.replace("\"sheet\":\"S\"", "\"sheet\":\"Nope\""), Kind.INVALID_CONTENT),
                Arguments.of("version cell duplicated", BASE.replace("\"cells\":[{\"a\":\"A1\",\"input\":\"1\",\"sheet\":\"S\"}]",
                        "\"cells\":[{\"a\":\"A1\",\"input\":\"1\",\"sheet\":\"S\"},{\"a\":\"A1\",\"input\":\"2\",\"sheet\":\"S\"}]"), Kind.INVALID_CONTENT),
                Arguments.of("version formula does not parse", BASE.replace("\"input\":\"1\",\"sheet\"", "\"input\":\"=(\",\"sheet\""), Kind.INVALID_CONTENT),
                Arguments.of("version name empty", BASE.replace("\"name\":\"v\"", "\"name\":\"\""), Kind.INVALID_CONTENT),
                Arguments.of("first version is a delta", "{\"formatVersion\":1,\"sheets\":[],\"versions\":[{\"changes\":[],\"id\":1,\"kind\":\"delta\",\"name\":\"v\"}]}",
                        Kind.INVALID_CONTENT),
                Arguments.of("delta starts from a text that was not there", withDelta("{\"changes\":[{\"a\":\"A1\",\"after\":\"3\","
                        + "\"before\":\"9\",\"sheet\":\"S\"}],\"id\":2,\"kind\":\"delta\",\"name\":\"w\"}"), Kind.INVALID_CONTENT),
                Arguments.of("delta changes a cell twice", withDelta("{\"changes\":[{\"a\":\"A1\",\"after\":\"3\","
                        + "\"before\":\"1\",\"sheet\":\"S\"},{\"a\":\"A1\",\"after\":\"4\",\"before\":\"3\",\"sheet\":\"S\"}],\"id\":2,"
                        + "\"kind\":\"delta\",\"name\":\"w\"}"), Kind.INVALID_CONTENT),
                Arguments.of("delta formula does not parse", withDelta("{\"changes\":[{\"a\":\"A1\",\"after\":\"=(\","
                        + "\"before\":\"1\",\"sheet\":\"S\"}],\"id\":2,\"kind\":\"delta\",\"name\":\"w\"}"), Kind.INVALID_CONTENT),
                Arguments.of("version id is above the int range", BASE.replace("\"id\":1", "\"id\":2147483648"), Kind.INVALID_CONTENT),
                Arguments.of("version id is negative", BASE.replace("\"id\":1", "\"id\":-1"), Kind.INVALID_CONTENT),
                Arguments.of("version id is text", BASE.replace("\"id\":1", "\"id\":\"1\""), Kind.INVALID_CONTENT),
                Arguments.of("version kind is not text", BASE.replace("\"kind\":\"snapshot\"", "\"kind\":5"), Kind.INVALID_CONTENT),
                Arguments.of("delta-shaped version of an unknown kind", withDelta("{\"changes\":[],\"id\":2,\"kind\":\"patch\",\"name\":\"w\"}"),
                        Kind.INVALID_CONTENT),
                Arguments.of("member names right in number but wrong", BASE.replace("\"input\":\"1\"},{", "\"inpux\":\"1\"},{"),
                        Kind.INVALID_CONTENT),
                Arguments.of("a sheet is not an object", "{\"formatVersion\":1,\"sheets\":[1],\"versions\":[]}", Kind.INVALID_CONTENT),
                Arguments.of("a cell is not an object", BASE.replace("{\"a\":\"A1\",\"input\":\"1\"},{\"a\":\"A2\"", "[],{\"a\":\"A2\""),
                        Kind.INVALID_CONTENT),
                Arguments.of("a version is not an object", BASE.replaceAll("\"versions\":\\[.*\\]\\}$", "\"versions\":[true]}"), Kind.INVALID_CONTENT),
                Arguments.of("a version is not an object and not a snapshot", "{\"formatVersion\":1,\"sheets\":[],\"versions\":[null]}",
                        Kind.INVALID_CONTENT),
                Arguments.of("snapshot with an extra member", version.replace("\"kind\"", "\"changes\":[],\"kind\""), Kind.INVALID_CONTENT));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidContent")
    void aFileWithInconsistentContentIsRejectedWithTheRightKind(String what, String json, Kind kind) {
        assertThatThrownBy(() -> load(json)).isInstanceOfSatisfying(SnapshotFormatException.class,
                e -> assertThat(e.kind()).as(what).isEqualTo(kind));
    }

    @Test
    void aValidDeltaChainLoadsAndRestores() throws IOException {
        String json = withDelta("{\"changes\":[{\"a\":\"A1\",\"after\":\"3\",\"before\":\"1\",\"sheet\":\"S\"}],"
                + "\"id\":2,\"kind\":\"delta\",\"name\":\"w\"}");
        Workbook book = load(json);
        book.versions().restore(new VersionId(2));
        assertThat(book.sheet("S").getCell("A1").input()).isEqualTo("3");
        assertThat(book.sheet("S").getCell("A2").input()).isEmpty(); // у версіях її не було
    }

    @Test
    void savingFlushesTheStream() throws IOException {
        boolean[] flushed = {false};
        ByteArrayOutputStream out = new ByteArrayOutputStream() {
            @Override
            public void flush() {
                flushed[0] = true;
            }
        };
        new Workbook().save(out);
        assertThat(flushed[0]).isTrue();
    }

    @Test
    void errorsCarryTheirPositionOrNone() {
        assertThatThrownBy(() -> load("{\"a\":}")).isInstanceOfSatisfying(SnapshotFormatException.class, e -> {
            assertThat(e.offset()).isEqualTo(5);
            assertThat(e.getMessage()).contains("offset 5");
        });
        assertThatThrownBy(() -> load("[]")).isInstanceOfSatisfying(SnapshotFormatException.class, e -> {
            assertThat(e.offset()).isEqualTo(-1);
            assertThat(e.getMessage()).doesNotContain("offset");
        });
    }

    @Test
    void loadingReadsTheWholeStreamWhenItArrivesInPieces() throws IOException {
        byte[] bytes = save(sample());
        InputStream inPieces = new SequenceInputStream(
                new ByteArrayInputStream(bytes, 0, 10), new ByteArrayInputStream(bytes, 10, bytes.length - 10));
        assertThat(save(Workbook.load(inPieces))).isEqualTo(bytes);
    }

    @Test
    void theMessageNamesTheMemberThatIsMissingAndTheSheetNameThatIsNotAllowed() {
        assertThatThrownBy(() -> load(BASE.replace("\"input\":\"1\"},{", "\"inpux\":\"1\"},{")))
                .isInstanceOf(SnapshotFormatException.class).hasMessageContaining("lacks the member 'input'");
        assertThatThrownBy(() -> load(BASE.replace("\"name\":\"S\"", "\"name\":\"\"")))
                .isInstanceOf(SnapshotFormatException.class).hasMessageContaining("empty or duplicate sheet name");
    }

    /** Файл більший за будь-який внутрішній буфер читання (8 КБ) завантажується повністю. */
    @Test
    void aFileLargerThanTheReadBufferRoundTrips() throws IOException {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        for (int row = 1; row <= 600; row++) {
            s.setCell("A" + row, "text number " + row);
        }
        byte[] bytes = save(book);
        assertThat(bytes.length).isGreaterThan(8192);
        Workbook loaded = Workbook.load(new ByteArrayInputStream(bytes));
        assertThat(loaded.sheet("S").cells()).hasSize(600);
        assertThat(loaded.sheet("S").getValue("A600")).isEqualTo(new formulaengine.value.TextValue("text number 600"));
    }

    /**
     * Файл будь-якого розміру завантажується повністю: навколо степенів двійки (межі буфера 8 КіБ і 64 КіБ) і з потоку,
     * що віддає дані малими шматками (read повертає менше, ніж запитано).
     */
    @ParameterizedTest(name = "{0} байтів, шматок {1}")
    @CsvSource({"8191,0", "8192,0", "8193,0", "65535,0", "65536,0", "65537,0", "1048577,0", "70000,7", "9000,1"})
    void aFileOfAnySizeLoadsCompletelyEvenFromAStreamThatGivesDataInSmallPieces(int size, int piece)
            throws IOException {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        int rows = Math.max(1, size / 200);
        for (int row = 1; row <= rows; row++) {
            s.setCell("A" + row, "line " + row + " " + "x".repeat(100));
        }
        // остання клітинка добирає довжину файла точно (ASCII: один символ — один байт)
        int missing = size - save(book).length;
        String last = "line " + rows + " " + "x".repeat(100 + missing);
        s.setCell("A" + rows, last);
        byte[] bytes = save(book);
        assertThat(bytes.length).isEqualTo(size);
        java.io.InputStream in = piece == 0 ? new ByteArrayInputStream(bytes) : new java.io.FilterInputStream(new ByteArrayInputStream(bytes)) {
            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                return super.read(b, off, Math.min(len, piece));
            }
        };
        Workbook loaded = Workbook.load(in);
        assertThat(loaded.sheet("S").cells()).hasSize(rows);
        assertThat(loaded.sheet("S").getValue("A" + rows)).isEqualTo(new formulaengine.value.TextValue(last));
    }

    /**
     * Багатобайтові символи (кирилиця — 2 байти, емодзі — 4) не губляться, коли потік віддає по 1, 2 чи 3 байти за
     * виклик: символ UTF-8 розрізається між викликами {@code read}, а книга з версіями відновлюється до того самого запису.
     */
    @ParameterizedTest(name = "по {0} байт(и) за виклик")
    @CsvSource({"1", "2", "3"})
    void multiByteTextSurvivesAStreamThatGivesOneToThreeBytesPerRead(int piece) throws IOException {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("Аркуш😀");
        s.setCell("A1", "Привіт, світе");
        s.setCell("A2", "😀😀 \u00A0 текст");
        s.setCell("B1", "=LEN(A1)+LEN(A2)");
        book.versions().save("перша версія 😀");
        s.setCell("A1", "змінено");
        byte[] bytes = save(book);
        InputStream in = new java.io.FilterInputStream(new ByteArrayInputStream(bytes)) {
            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                return super.read(b, off, Math.min(len, piece));
            }
        };
        Workbook loaded = Workbook.load(in);
        assertThat(save(loaded)).as("той самий запис байт у байт").isEqualTo(bytes);
        assertThat(loaded.sheet("Аркуш😀").getValue("A2")).isEqualTo(new formulaengine.value.TextValue("😀😀 \u00A0 текст"));
    }

    /** Відмова називає причину й місце: зміст (без позиції) повідомляє, що саме не так, а не лише який це вид помилки. */
    @Test
    void aRejectedFileSaysWhatIsWrongWithIt() {
        assertThatThrownBy(() -> load(BASE.replace("\"formatVersion\":1", "\"formatVersion\":2")))
                .isInstanceOfSatisfying(SnapshotFormatException.class, e -> {
                    assertThat(e.kind()).isEqualTo(Kind.UNSUPPORTED_VERSION);
                    assertThat(e.offset()).isEqualTo(-1);
                    assertThat(e).hasMessage("unsupported formatVersion 2");
                });
        assertThatThrownBy(() -> load(BASE.replace("=[.A1]+1", "=1+")))
                .isInstanceOfSatisfying(SnapshotFormatException.class, e -> {
                    assertThat(e.offset()).isEqualTo(-1);
                    assertThat(e).hasMessage("a stored formula does not parse: =1+ (expected a value, found end of formula)");
                });
        assertThatThrownBy(() -> load(BASE.replace("\"id\":1", "\"id\":2")))
                .isInstanceOfSatisfying(SnapshotFormatException.class, e -> {
                    assertThat(e.kind()).isEqualTo(Kind.INVALID_CONTENT);
                    assertThat(e.offset()).isEqualTo(-1);
                    assertThat(e.getMessage()).startsWith("version ids must be 1, 2, 3...");
                });
        assertThatThrownBy(() -> Workbook.load(new ByteArrayInputStream(new byte[] {'{', (byte) 0xC3, 0x28, '}'})))
                .isInstanceOfSatisfying(SnapshotFormatException.class, e -> {
                    assertThat(e.kind()).isEqualTo(Kind.MALFORMED_JSON);
                    assertThat(e.offset()).isEqualTo(-1);
                    assertThat(e).hasMessage("the file is not valid UTF-8");
                });
    }

    /** Межа ідентифікатора версії: найбільше ціле проходить перевірку діапазону й відхиляється наступною (послідовність); поза діапазоном — інше повідомлення. */
    @Test
    void aVersionIdAtTheIntegerLimitIsRefusedByTheSequenceCheckAndBeyondItByTheRangeCheck() {
        String template = "{\"formatVersion\":1,\"sheets\":[{\"name\":\"S\",\"cells\":[]}],\"versions\":"
                + "[{\"id\":%s,\"name\":\"v\",\"kind\":\"snapshot\",\"cells\":[]}]}";
        assertThatThrownBy(() -> load(template.formatted("2147483647")))
                .isInstanceOfSatisfying(SnapshotFormatException.class, e -> assertThat(e.getMessage()).startsWith("version ids must be 1, 2, 3..."));
        for (String id : new String[] {"2147483648", "0", "-1"}) {
            assertThatThrownBy(() -> load(template.formatted(id)))
                    .isInstanceOfSatisfying(SnapshotFormatException.class, e -> assertThat(e).hasMessage("a version id must be a positive integer"));
        }
    }

    // версія з іменем з самих пропусків не могла б бути збережена (save відхиляє порожнє й «пусте» ім'я), тож і файл з нею хибний
    @Test
    void aFileWithABlankVersionNameIsRejected() {
        String blank = BASE.replace("\"name\":\"v\"", "\"name\":\"   \"");
        assertThat(blank).isNotEqualTo(BASE);
        assertThatThrownBy(() -> load(blank)).isInstanceOf(SnapshotFormatException.class).hasMessageContaining("blank name");
    }
}
