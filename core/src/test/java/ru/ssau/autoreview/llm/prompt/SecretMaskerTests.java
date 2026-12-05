package ru.ssau.autoreview.llm.prompt;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SecretMaskerTests {
    final SecretMasker masker = new SecretMasker();

    @Test void masksKnownFormatsKeepingPrefixAndLength() {
        String token = "ghp_" + "a1B2c3D4e5F6g7H8i9J0k1L2m3N4o5P6q7R8";
        var masked = masker.mask("String t = \"" + token + "\";\nString aws = \"AKIA" + "ABCDEFGHIJKLMNOP\";");
        assertEquals(2, masked.count());
        assertFalse(masked.text().contains(token));
        assertFalse(masked.text().contains("ABCDEFGHIJKLMNOP"));
        assertTrue(masked.text().contains("***GitHub token, ghp_…, 40 симв.***"));
        assertTrue(masked.text().contains("***AWS access key, AKIA…, 20 симв.***"));
    }

    @Test void masksSecretAssignmentsByName() {
        var masked = masker.mask("const dbPassword = 'Sup3rS3" + "cretValue';\napiKey: \"live-" + "4f8a9c2e7b\",\nconst label = 'Password here';");
        assertEquals(2, masked.count());
        assertFalse(masked.text().contains("Sup3rS3cretValue"));
        assertFalse(masked.text().contains("4f8a9c2e7b"));
        assertTrue(masked.text().contains("'Password here'"));
    }

    @Test void privateKeyKeepsLineCount() {
        String source = "String key = \"\"\"\n-----BEGIN PRIVATE KEY-----\nMIIEvQIBADANBg\nkqhkiG9w0BAQEF\n-----END PRIVATE KEY-----\n\"\"\";\nint x = 1;";
        var masked = masker.mask(source);
        assertEquals(1, masked.count());
        assertEquals(source.split("\n", -1).length, masked.text().split("\n", -1).length);
        assertFalse(masked.text().contains("MIIEvQIBADANBg"));
        assertTrue(masked.text().endsWith("int x = 1;"));
    }

    @Test void leavesOrdinaryCodeUntouched() {
        String source = "if (password == null) throw new IllegalArgumentException(\"password\");\nString token = request.getHeader(\"X-Token\");";
        var masked = masker.mask(source);
        assertEquals(0, masked.count());
        assertEquals(source, masked.text());
    }

    @Test void maskingIsIdempotent() {
        String once = masker.mask("password = \"averylong" + "secret1\"").text();
        assertEquals(once, masker.mask(once).text());
    }
}
