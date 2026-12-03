package formulaengine.persist;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;
import java.util.UUID;

/**
 * Запис файлу «все або нічого»: дані пишуться у тимчасовий файл поруч із цільовим, скидаються на диск і лише тоді
 * атомарно підміняють ціль. Якщо запис обірвано на будь-якому місці, ціль лишається такою, якою була, а тимчасовий
 * файл прибирається.
 *
 * <p>Модель збою (DEV-55): збереження переживає завершення процесу в будь-який момент і збій запису. Вміст
 * тимчасового файлу скидається на диск до підміни, а каталог після підміни не синхронізується, тож раптове вимкнення
 * живлення в самому вікні підміни може лишити стару версію файлу; цього рівня гарантії ми не обіцяємо.
 * Права наявного файлу зберігаються, символічне посилання лишається посиланням (пишеться ціль), новий файл
 * отримує звичайні права за маскою процесу.
 */
public final class AtomicFile {

    /** Що саме записати в потік. */
    @FunctionalInterface
    public interface Writer {
        void writeTo(OutputStream out) throws IOException;
    }

    private AtomicFile() {
    }

    public static void write(Path requested, Writer writer) throws IOException {
        Path target = Files.exists(requested) ? requested.toRealPath() : requested.toAbsolutePath();
        Set<PosixFilePermission> permissions = existingPermissions(target);
        Path temporary = target.resolveSibling(target.getFileName() + "." + UUID.randomUUID() + ".tmp");
        Files.createFile(temporary);
        try {
            if (permissions != null) {
                Files.setPosixFilePermissions(temporary, permissions);
            }
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE);
                    OutputStream out = java.nio.channels.Channels.newOutputStream(channel)) {
                writer.writeTo(out);
                out.flush();
                channel.force(true);
            }
            move(temporary, target);
        } catch (IOException | RuntimeException | Error failure) {
            Files.deleteIfExists(temporary);
            throw failure;
        }
    }

    /** Права наявного файлу або {@code null}, якщо файлу немає чи файлова система не знає POSIX-прав. */
    private static Set<PosixFilePermission> existingPermissions(Path target) throws IOException {
        if (!Files.exists(target) || !Files.getFileStore(target).supportsFileAttributeView(PosixFileAttributeView.class)) {
            return null;
        }
        return Files.getPosixFilePermissions(target);
    }

    private static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
