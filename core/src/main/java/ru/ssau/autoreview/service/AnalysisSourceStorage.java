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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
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
