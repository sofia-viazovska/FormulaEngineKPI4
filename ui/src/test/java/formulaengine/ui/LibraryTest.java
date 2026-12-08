package formulaengine.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Папка книг: імена файлів, збереження після кожної зміни, перевідкриття, м'яке видалення. */
class LibraryTest {

    @TempDir
    Path folder;

    private Library library;

    @BeforeEach
    void setUp() throws IOException {
        library = new Library(folder);
    }

    @Test
    void anEmptyFolderIsSeededWithTwoReadyBooksOnlyOnce() throws IOException {
        library.seedIfEmpty();
        assertThat(library.list()).hasSize(2);
        library.delete("Бюджет");
        library.seedIfEmpty();
        assertThat(library.list()).hasSize(1);
    }

    @Test
    void everyChangeIsWrittenToTheFileAndSurvivesReopeningWithVersions() throws IOException {
        library.create("Тест", Library.Kind.BUDGET);
        library.api("Тест").handle("PUT", "/api/cell", Map.of("sheet", "Бюджет", "addr", "D1"), "Привіт".getBytes(StandardCharsets.UTF_8));
        Library reopened = new Library(folder);
        String state = new String(reopened.api("Тест").handle("GET", "/api/state", Map.of(), new byte[0]).body(), StandardCharsets.UTF_8);
        assertThat(state).contains("\"a\":\"D1\",\"input\":\"Привіт\"", "\"name\":\"Початковий бюджет\"");
        assertThat(state).contains("\"canUndo\":false");
    }

    @Test
    void aRequestThatChangesNothingDoesNotRewriteTheFile() throws IOException {
        library.create("Тест", Library.Kind.BLANK);
        Path file = folder.resolve("Тест.json");
        Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(1_000));
        library.api("Тест").handle("GET", "/api/state", Map.of(), new byte[0]);
        assertThat(Files.getLastModifiedTime(file).toMillis()).isEqualTo(1_000);
    }

    @Test
    void aBlankBookHasOneSheetSoTheEditorAlwaysHasSomethingToShow() throws IOException {
        library.create("Нова", Library.Kind.BLANK);
        assertThat(library.list().toString()).contains("sheets=1", "cells=0");
    }

    @Test
    void namesMustBeSafeFileNames() {
        for (String bad : new String[] {"", "../x", "a/b", "a\\b", ".hidden", " x", "x.json", "a".repeat(61), "x:y"}) {
            assertThat(Library.validName(bad)).as(bad).isFalse();
            assertThatThrownBy(() -> library.create(bad, Library.Kind.BLANK)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(Library.validName("Продажі 2026_Q4-a")).isTrue();
        assertThat(Library.validName(null)).isFalse();
    }

    @Test
    void creatingOrRenamingOntoAnExistingNameIsRefusedAndKeepsBothBooks() throws IOException {
        library.create("A", Library.Kind.BLANK);
        library.create("B", Library.Kind.BUDGET);
        assertThatThrownBy(() -> library.create("A", Library.Kind.BUDGET)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> library.rename("A", "B")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> library.rename("Z", "Q")).isInstanceOf(Library.NoSuchBookException.class);
        assertThat(library.list()).hasSize(2);
    }

    @Test
    void renamingKeepsTheContentAndTheOldNameDisappears() throws IOException {
        library.create("Old", Library.Kind.BUDGET);
        library.api("Old");
        library.rename("Old", "New");
        assertThat(library.list().toString()).contains("name=New", "formulas=4").doesNotContain("Old");
        assertThatThrownBy(() -> library.api("Old")).isInstanceOf(Library.NoSuchBookException.class);
    }

    @Test
    void deletingMovesTheFileToTrashInsteadOfErasingIt() throws IOException {
        library.create("Gone", Library.Kind.BLANK);
        library.delete("Gone");
        assertThat(folder.resolve("Gone.json")).doesNotExist();
        try (var trash = Files.list(folder.resolve(".trash"))) {
            assertThat(trash).hasSize(1);
        }
        assertThat(library.list()).isEmpty();
    }

    @Test
    void aDamagedFileIsListedWithAnErrorInsteadOfBreakingTheList() throws IOException {
        library.create("Good", Library.Kind.BLANK);
        Files.writeString(folder.resolve("Bad.json"), "not a workbook");
        assertThat(library.list().toString()).contains("name=Bad", "error=").contains("name=Good", "sheets=1");
        assertThatThrownBy(() -> library.api("Bad")).isInstanceOf(formulaengine.persist.SnapshotFormatException.class);
    }

    @Test
    void filesWithUnsafeNamesOrOtherExtensionsAreIgnored() throws IOException {
        Files.writeString(folder.resolve("notes.txt"), "x");
        Files.writeString(folder.resolve(".hidden.json"), "x");
        Files.createDirectory(folder.resolve("dir.json"));
        assertThat(library.list()).isEmpty();
    }

    @Test
    void theKindIsParsedFromTheRequestAndUnknownKindsAreRefused() {
        assertThat(Library.Kind.of(null)).isEqualTo(Library.Kind.BLANK);
        assertThat(Library.Kind.of("budget")).isEqualTo(Library.Kind.BUDGET);
        assertThat(Library.Kind.of("showcase")).isEqualTo(Library.Kind.SHOWCASE);
        assertThatThrownBy(() -> Library.Kind.of("zzz")).isInstanceOf(IllegalArgumentException.class);
    }
}
