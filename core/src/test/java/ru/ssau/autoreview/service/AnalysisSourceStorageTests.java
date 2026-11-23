package ru.ssau.autoreview.service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.BeanUtils;
import ru.ssau.autoreview.entity.AnalysisFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AnalysisSourceStorageTests {
    @TempDir Path temporaryDirectory;

    @Test
    void readsOnlyBytesOfTheVerifiedSnapshot() throws Exception {
        var root = Files.createDirectory(temporaryDirectory.resolve("snapshots"));
        var storage = new AnalysisSourceStorage(root.toString());
        var file = BeanUtils.instantiateClass(AnalysisFile.class);
        String original = "class A {}\r\n";
        byte[] bytes = original.getBytes(StandardCharsets.UTF_8);
        file.setStorageKey("run/file");
        file.setSizeBytes(bytes.length);
        file.setSha256(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        var path = root.resolve(file.getStorageKey());
        Files.createDirectories(path.getParent());
        Files.write(path, bytes);
        assertEquals(original, storage.read(file));
        Files.writeString(path, "class B {}\r\n");
        assertNull(storage.read(file));
        Files.delete(path);
        assertNull(storage.read(file));

        var outside = Files.write(temporaryDirectory.resolve("outside"), bytes);
        file.setStorageKey("../outside");
        assertNull(storage.read(file));
        file.setStorageKey(outside.toString());
        assertNull(storage.read(file));
    }
}
