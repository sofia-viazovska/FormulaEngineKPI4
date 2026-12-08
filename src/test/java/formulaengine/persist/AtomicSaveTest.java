package formulaengine.persist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import formulaengine.workbook.Workbook;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * FI-08: модель збою при записі файлу. Запис обривається на кожному байті (і викидом винятку, і {@link Error});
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

    // DEV-55: Збереження файлу: модель збою
    @Test
    void savingOverAFileKeepsItsPermissions() throws IOException {
        assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"), "POSIX permissions only");
        Path file = dir.resolve("book.json");
        Files.writeString(file, "old");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwxr-x---")); // не збігається з правами нового файлу за жодної звичайної umask
        sample("1").saveToFile(file);
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("rwxr-x---");
    }

    // DEV-55: Збереження файлу: модель збою
    @Test
    void savingThroughASymbolicLinkChangesTheTargetAndKeepsTheLink() throws IOException {
        Path target = dir.resolve("target.json");
        Path link = dir.resolve("link.json");
        Files.writeString(target, "old");
        try {
            Files.createSymbolicLink(link, target);
        } catch (UnsupportedOperationException | IOException cannotLink) {
            assumeTrue(false, "символьні посилання недоступні");
        }
        sample("1").saveToFile(link);
        assertThat(Files.isSymbolicLink(link)).as("посилання лишилося посиланням").isTrue();
        assertThat(Files.readString(target)).as("змінився цільовий файл").isNotEqualTo("old").contains("\"1\"");
    }

    // DEV-55: Збереження файлу: модель збою
    @Test
    void aNewFileGetsTheDefaultPermissionsOfTheDirectory() throws IOException {
        assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"), "POSIX permissions only");
        Path plain = Files.createFile(dir.resolve("plain.json"));
        Path saved = dir.resolve("saved.json");
        sample("1").saveToFile(saved);
        assertThat(Files.getPosixFilePermissions(saved)).isEqualTo(Files.getPosixFilePermissions(plain));
    }

    // DEV-55: Збереження файлу: модель збою
    @Test
    void savingThroughADanglingSymbolicLinkCreatesTheTargetAndKeepsTheLink() throws IOException {
        Path wanted = dir.resolve("wanted.json");
        Path link = dir.resolve("saved.json");
        try {
            Files.createSymbolicLink(link, wanted);
        } catch (UnsupportedOperationException | IOException cannotLink) {
            assumeTrue(false, "символьні посилання недоступні");
        }
        sample("1").saveToFile(link);
        assertThat(Files.isSymbolicLink(link)).isTrue();
        assertThat(Files.readString(wanted)).contains("\"1\"");
    }

    // DEV-55: Збереження файлу: модель збою
    @Test
    void aChainOfSymbolicLinksIsFollowedAndALoopIsAnError() throws IOException {
        Path real = dir.resolve("real.json");
        Path middle = dir.resolve("middle.json");
        Path outer = dir.resolve("outer.json");
        Path loopA = dir.resolve("a.json");
        Path loopB = dir.resolve("b.json");
        try {
            Files.createSymbolicLink(middle, real);
            Files.createSymbolicLink(outer, middle);
            Files.createSymbolicLink(loopA, loopB);
            Files.createSymbolicLink(loopB, loopA);
        } catch (UnsupportedOperationException | IOException cannotLink) {
            assumeTrue(false, "символьні посилання недоступні");
        }
        sample("1").saveToFile(outer);
        assertThat(Files.readString(real)).contains("\"1\"");
        assertThatThrownBy(() -> sample("1").saveToFile(loopA)).isInstanceOf(IOException.class);
    }

    // DEV-55: Збереження файлу: модель збою
    @Test
    void aTargetWithTheLongestNameTheFileSystemAllowsCanBeSaved() throws IOException {
        Path file = dir.resolve("x".repeat(255));
        try {
            Files.createFile(file);
        } catch (IOException tooLong) {
            assumeTrue(false, "файлова система не приймає імен у 255 байтів");
        }
        sample("1").saveToFile(file);
        assertThat(Files.readString(file)).contains("\"1\"");
        assertThat(filesInDirectory()).containsExactly(file.getFileName().toString());
    }

    @Test
    void savingInsideATransactionIsRefusedBeforeAnyFileWorkEvenForAMissingDirectory() {
        Workbook book = sample("1");
        Path file = dir.resolve("missing").resolve("book.json");
        assertThatThrownBy(() -> book.transaction("t", () -> {
            try {
                book.saveToFile(file);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        })).isInstanceOf(IllegalStateException.class);
    }

    // DEV-55: Збереження файлу: модель збою
    @Test
    void contentIsForcedToDiskWithItsMetadataBeforeTheTargetIsReplaced() throws IOException {
        Path file = dir.resolve("book.json");
        Files.writeString(file, "old");
        List<String> seen = new java.util.ArrayList<>();
        AtomicFile.write(file, out -> out.write("new".getBytes()), (channel, metadata) -> {
            seen.add("metadata=" + metadata + " target=" + readUnchecked(file) + " temporary=" + channel.size());
            channel.force(metadata);
        });
        assertThat(seen).containsExactly("metadata=true target=old temporary=3");
        assertThat(Files.readString(file)).isEqualTo("new");
    }

    private static String readUnchecked(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    // DEV-55: Збереження файлу: модель збою
    @Test
    void aChainOfFortyLinksIsFollowedAndFortyOneIsRefused() throws IOException {
        Path real = dir.resolve("real.json");
        Files.writeString(real, "old");
        Path previous = real;
        Path last40 = null;
        try {
            for (int i = 1; i <= 41; i++) {
                Path link = dir.resolve("link" + i);
                Files.createSymbolicLink(link, previous.getFileName());
                previous = link;
                if (i == 40) {
                    last40 = link;
                }
            }
        } catch (UnsupportedOperationException | IOException cannotLink) {
            assumeTrue(false, "символьні посилання недоступні");
        }
        sample("1").saveToFile(last40);
        assertThat(Files.readString(real)).contains("\"1\"");
        Path tooMany = previous;
        assertThatThrownBy(() -> sample("2").saveToFile(tooMany)).isInstanceOf(IOException.class).hasMessageContaining("symbolic links");
        assertThat(Files.readString(real)).contains("\"1\"");
    }

    // DEV-55: Збереження файлу: модель збою
    @Test
    void aFileSystemWithoutPosixPermissionsIsWrittenAsOftenAsNeeded() throws IOException {
        Path zip = dir.resolve("archive.zip");
        try (java.nio.file.FileSystem fs = java.nio.file.FileSystems.newFileSystem(zip, java.util.Map.of("create", "true"))) {
            Path inside = fs.getPath("/book.json");
            sample("1").saveToFile(inside);
            sample("2").saveToFile(inside);
            assertThat(Files.readString(inside)).contains("\"2\"");
        }
    }
}
