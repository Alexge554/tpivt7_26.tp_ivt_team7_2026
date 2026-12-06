package ru.ssau.autoreview.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.ssau.autoreview.entity.AnalysisFile;

@Component
public class AnalysisSourceStorage {
    private static final int MAX_BYTES = 1024 * 1024;
    private final Path root;

    public AnalysisSourceStorage(@Value("${autoreview.analysis.source-directory:}") String directory) {
        root = directory.isBlank() ? null : Path.of(directory).toAbsolutePath().normalize();
    }

    /** Ключ файла в хранилище (null, если каталог не настроен) и SHA-256 содержимого. */
    public record Stored(String storageKey, String sha256, long sizeBytes) {}

    /**
     * Сохраняет исходник проверенного файла отдельно от БД. Ключ {@code <analysis_id>/<sha256>} не зависит
     * от пути в репозитории, поэтому путь из PR не может выйти за пределы каталога. Без каталога
     * ({@code ANALYSIS_SOURCE_DIRECTORY}) исходник не сохраняется, и карточка замечания показывается без кода.
     */
    public Stored write(UUID analysisId, String source) {
        byte[] bytes = source.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("Файл больше 1 МБ");
        String sha = sha256(bytes);
        if (root == null) return new Stored(null, sha, bytes.length);
        String key = analysisId + "/" + sha;
        Path target = root.resolve(key).normalize();
        if (!target.startsWith(root)) throw new IllegalStateException("Некорректный ключ хранилища");
        try {
            Files.createDirectories(target.getParent());
            if (!Files.exists(target)) {
                Path temporary = Files.createTempFile(target.getParent(), "source-", ".tmp");
                try {
                    Files.write(temporary, bytes);
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } finally {
                    Files.deleteIfExists(temporary);
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not store the analyzed source snapshot", exception);
        }
        return new Stored(key, sha, bytes.length);
    }

    /** Каталог исходников задан ({@code ANALYSIS_SOURCE_DIRECTORY}). */
    public boolean enabled() {
        return root != null;
    }

    /**
     * Удаляет исходники анализа (каталог {@code <analysis_id>/}). Ссылки внутри каталога не разыменовываются:
     * удаляется сама ссылка, а не файл, на который она указывает.
     */
    public void delete(UUID analysisId) {
        if (root == null) return;
        Path directory = root.resolve(analysisId.toString()).normalize();
        if (!directory.startsWith(root) || directory.equals(root)) throw new IllegalStateException("Некорректный каталог анализа");
        if (!Files.exists(directory, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
        try (var paths = Files.walk(directory)) {
            for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not delete the analyzed source snapshots", exception);
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public String read(AnalysisFile file) {
        if (root == null || file.getStorageKey() == null || file.getStorageKey().isBlank()
                || file.getStorageKey().length() > 4096 || file.getSha256() == null
                || file.getSizeBytes() < 0 || file.getSizeBytes() > MAX_BYTES) return null;
        try {
            Path key = Path.of(file.getStorageKey());
            if (key.isAbsolute()) return null;
            Path relativePath = root.resolve(key).normalize();
            if (!relativePath.startsWith(root)) return null;
            Path realRoot = root.toRealPath();
            Path source = relativePath.toRealPath();
            if (!source.startsWith(realRoot) || !Files.isRegularFile(source)) return null;
            byte[] bytes;
            try (var input = Files.newInputStream(source)) {
                bytes = input.readNBytes(MAX_BYTES + 1);
            }
            if (bytes.length != file.getSizeBytes() || bytes.length > MAX_BYTES) return null;
            String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            if (!sha.equals(file.getSha256())) return null;
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (NoSuchFileException | InvalidPathException | CharacterCodingException exception) {
            return null;
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the analyzed source snapshot", exception);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
