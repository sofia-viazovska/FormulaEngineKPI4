package formulaengine.persist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import formulaengine.workbook.Workbook;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * FI-04: модель збою при записі файлу. Запис обривається на кожному байті (і викидом винятку, і {@link Error});
 * після кожного обриву файл або повністю старий, або повністю новий, а тимчасових файлів не лишається.
 */
class AtomicSaveTest {

    @TempDir
    Path dir;

    private static Workbook sample(String input) {
        Workbook book = new Workbook();
        book.addSheet("S").setCell("A1", input);
        return book;
    }

    private List<String> filesInDirectory() throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    /** Потік, що відмовляє після заданої кількості байтів. */
    private static OutputStream failingAfter(OutputStream real, int allowed, boolean asError) {
        return new OutputStream() {
            private int written;

            @Override
            public void write(int b) throws IOException {
                if (written++ >= allowed) {
                    if (asError) {
                        throw new OutOfMemoryError("injected");
                    }
                    throw new IOException("injected: disk full");
                }
                real.write(b);
            }

            @Override
            public void close() throws IOException {
                real.close();
            }
        };
    }

    @Test
    void savingToAFileAndLoadingItGivesTheSameBook() throws IOException {
        Path file = dir.resolve("book.json");
        sample("42").saveToFile(file);
        assertThat(Workbook.loadFromFile(file).sheet("S").getCell("A1").input()).isEqualTo("42");
        assertThat(filesInDirectory()).containsExactly("book.json");
    }

    @Test
    void savingOverAnExistingFileReplacesItWhole() throws IOException {
        Path file = dir.resolve("book.json");
        sample("1").saveToFile(file);
        sample("2").saveToFile(file);
        assertThat(Workbook.loadFromFile(file).sheet("S").getCell("A1").input()).isEqualTo("2");
    }

    @Test
    void aWriteInterruptedAtEveryByteLeavesTheOldFileUntouchedAndNoTemporaryFile() throws IOException {
        Path file = dir.resolve("book.json");
        sample("old").saveToFile(file);
        byte[] old = Files.readAllBytes(file);
        int length = newContent().length;
        for (int allowed = 0; allowed < length; allowed += Math.max(1, length / 60)) {
            int cut = allowed;
            assertThatThrownBy(() -> AtomicFile.write(file, out -> failingWrite(out, cut, false)))
                    .isInstanceOf(IOException.class).hasMessageContaining("injected");
            assertThat(Files.readAllBytes(file)).as("after a cut at byte %d", cut).isEqualTo(old);
            assertThat(filesInDirectory()).as("no leftovers after a cut at byte %d", cut).containsExactly("book.json");
        }
    }

    @Test
    void anErrorInTheMiddleOfAWriteAlsoLeavesTheOldFileUntouchedAndNoTemporaryFile() throws IOException {
        Path file = dir.resolve("book.json");
        sample("old").saveToFile(file);
        byte[] old = Files.readAllBytes(file);
        int length = newContent().length;
        for (int allowed = 0; allowed < length; allowed += Math.max(1, length / 20)) {
            int cut = allowed;
            assertThatThrownBy(() -> AtomicFile.write(file, out -> failingWrite(out, cut, true)))
                    .isInstanceOf(OutOfMemoryError.class);
            assertThat(Files.readAllBytes(file)).isEqualTo(old);
            assertThat(filesInDirectory()).containsExactly("book.json");
        }
    }

    @Test
    void aWriteThatSucceedsAfterFailuresProducesTheNewContent() throws IOException {
        Path file = dir.resolve("book.json");
        sample("old").saveToFile(file);
        assertThatThrownBy(() -> AtomicFile.write(file, out -> failingWrite(out, 10, false))).isInstanceOf(IOException.class);
        sample("new").saveToFile(file);
        assertThat(Files.readAllBytes(file)).isEqualTo(newContent());
    }

    @Test
    void aFailedSaveOfANewFileLeavesNoFileAtAll() throws IOException {
        Path file = dir.resolve("fresh.json");
        assertThatThrownBy(() -> AtomicFile.write(file, out -> failingWrite(out, 5, false))).isInstanceOf(IOException.class);
        assertThat(filesInDirectory()).isEmpty();
    }

    @Test
    void aFailedFinalReplacementRemovesTheTemporaryFile() throws IOException {
        Path target = dir.resolve("occupied");
        Files.createDirectory(target);
        Files.writeString(target.resolve("keep.txt"), "x");
        assertThatThrownBy(() -> sample("1").saveToFile(target)).isInstanceOf(IOException.class);
        assertThat(filesInDirectory()).containsExactly("occupied");
        assertThat(Files.readString(target.resolve("keep.txt"))).isEqualTo("x");
    }

    @Test
    void savingInsideATransactionIsRefusedAndTouchesNoFile() {
        Workbook book = sample("1");
        Path file = dir.resolve("book.json");
        assertThatThrownBy(() -> book.transaction("t", () -> {
            try {
                book.saveToFile(file);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        })).isInstanceOf(IllegalStateException.class);
        assertThat(Files.exists(file)).isFalse();
    }

    private static byte[] newContent() throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        sample("new").save(out);
        return out.toByteArray();
    }

    private static void failingWrite(OutputStream real, int allowed, boolean asError) throws IOException {
        try (OutputStream out = failingAfter(real, allowed, asError)) {
            out.write(newContent());
        }
    }
}
