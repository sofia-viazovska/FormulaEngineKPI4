package formulaengine.ui;

import formulaengine.workbook.Workbook;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Книги в одній папці: кожна — файл {@code <назва>.json} у форматі бібліотеки. Назва файлу і є назвою книги, тому вона обмежена
 * безпечними символами (літери, цифри, пробіл, «-», «_»). Видалена книга не зникає, а переїжджає в підпапку {@code .trash}.
 * Відкриті книги тримаються в пам'яті; кожна зміна одразу записується у файл атомарно.
 */
final class Library {

    static final String EXTENSION = ".json";
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} _-]{0,59}");

    /** Книги, які створюються кнопкою «Нова книга». */
    enum Kind {
        BLANK, BUDGET, SHOWCASE;

        static Kind of(String text) {
            return switch (text == null ? "" : text) {
                case "budget" -> BUDGET;
                case "showcase" -> SHOWCASE;
                case "blank", "" -> BLANK;
                default -> throw new IllegalArgumentException("unknown kind: " + text);
            };
        }

        Workbook create() {
            return switch (this) {
                case BLANK -> blank();
                case BUDGET -> Server.demo();
                case SHOWCASE -> Showcase.book();
            };
        }
    }

    /** Книги немає в папці. */
    static final class NoSuchBookException extends RuntimeException {
        NoSuchBookException(String name) {
            super("no such book: " + name);
        }
    }

    private final Path directory;
    private final Map<String, Api> open = new HashMap<>();

    Library(Path directory) throws IOException {
        this.directory = directory;
        Files.createDirectories(directory);
    }

    /** Порожня книга з одним аркушем. */
    static Workbook blank() {
        Workbook book = new Workbook();
        book.addSheet("Аркуш1");
        return book;
    }

    /** Якщо папка порожня, кладе в неї дві готові книги, щоб домашня сторінка не була порожньою. */
    void seedIfEmpty() throws IOException {
        if (names().isEmpty()) {
            create("Продажі та підсумки", Kind.SHOWCASE);
            create("Бюджет", Kind.BUDGET);
        }
    }

    synchronized List<Object> list() {
        List<Object> books = new ArrayList<>();
        for (String name : names()) {
            Map<String, Object> entry = Json.object("name", name, "modified", modified(name));
            try {
                entry.putAll(api(name).summary());
            } catch (IOException | RuntimeException damaged) {
                entry.put("error", "файл пошкоджено або має невідомий формат");
            }
            books.add(entry);
        }
        return books;
    }

    synchronized Api api(String name) throws IOException {
        Path file = fileOf(name);
        if (!Files.isRegularFile(file)) {
            throw new NoSuchBookException(name);
        }
        Api api = open.get(name);
        if (api == null) {
            api = new Api(Workbook.loadFromFile(file), book -> book.saveToFile(file));
            open.put(name, api);
        }
        return api;
    }

    synchronized void create(String name, Kind kind) throws IOException {
        Path file = fileOf(name);
        if (Files.exists(file)) {
            throw new IllegalArgumentException("книга з такою назвою вже є: " + name);
        }
        kind.create().saveToFile(file);
    }

    /** Приймає файл, збережений кнопкою «Експорт JSON»: спершу перевіряє, що він читається, і лише потім записує. */
    synchronized void importAs(String name, byte[] content) throws IOException {
        Path file = fileOf(name);
        if (Files.exists(file)) {
            throw new IllegalArgumentException("книга з такою назвою вже є: " + name);
        }
        Workbook.load(new ByteArrayInputStream(content)).saveToFile(file);
    }

    synchronized void rename(String from, String to) throws IOException {
        Path source = fileOf(from);
        Path target = fileOf(to);
        if (!Files.isRegularFile(source)) {
            throw new NoSuchBookException(from);
        }
        if (Files.exists(target)) {
            throw new IllegalArgumentException("книга з такою назвою вже є: " + to);
        }
        Files.move(source, target);
        open.remove(from);
    }

    /** М'яке видалення: файл переїжджає в {@code .trash} з міткою часу, щоб його можна було повернути руками. */
    synchronized void delete(String name) throws IOException {
        Path file = fileOf(name);
        if (!Files.isRegularFile(file)) {
            throw new NoSuchBookException(name);
        }
        Path trash = Files.createDirectories(directory.resolve(".trash"));
        Files.move(file, trash.resolve(name + "-" + Instant.now().toEpochMilli() + EXTENSION), StandardCopyOption.ATOMIC_MOVE);
        open.remove(name);
    }

    static boolean validName(String name) {
        return name != null && NAME.matcher(name).matches();
    }

    private Path fileOf(String name) {
        if (!validName(name)) {
            throw new IllegalArgumentException("недопустима назва книги (літери, цифри, пробіл, «-», «_»; до 60 символів): " + name);
        }
        return directory.resolve(name + EXTENSION);
    }

    private List<String> names() {
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(Files::isRegularFile)
                    .map(file -> file.getFileName().toString())
                    .filter(file -> file.endsWith(EXTENSION))
                    .map(file -> file.substring(0, file.length() - EXTENSION.length()))
                    .filter(Library::validName)
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .toList();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private long modified(String name) {
        try {
            return Files.getLastModifiedTime(fileOf(name)).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }
}
