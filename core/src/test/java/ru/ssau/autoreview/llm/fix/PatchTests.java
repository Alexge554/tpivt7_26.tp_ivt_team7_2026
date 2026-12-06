package ru.ssau.autoreview.llm.fix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class PatchTests {
    private static final String CODE = String.join("\n",
            "class A {",
            "  void a() {",
            "    int x = 1;",
            "    el.innerHTML = comment;",
            "    log(x);",
            "  }",
            "}") + "\n";

    @Test void replacesFragmentAndBuildsUnifiedDiff() {
        var result = Patch.apply("src/A.ts", CODE, CODE, 2, 6,
                List.of(new Patch.Edit("el.innerHTML = comment;", "el.textContent = comment;")));

        assertEquals(CODE.replace("innerHTML", "textContent"), result.source());
        assertEquals(String.join("\n",
                "--- a/src/A.ts",
                "+++ b/src/A.ts",
                "@@ -1,7 +1,7 @@",
                " class A {",
                "   void a() {",
                "     int x = 1;",
                "-    el.innerHTML = comment;",
                "+    el.textContent = comment;",
                "     log(x);",
                "   }",
                " }") + "\n", result.diff());
    }

    @Test void addedAndRemovedLinesShiftTheNewRange() {
        var source = new StringBuilder();
        for (int i = 1; i <= 20; i++) source.append("line").append(i).append('\n');
        var result = Patch.apply("f.java", source.toString(), source.toString(), 1, 20, List.of(
                new Patch.Edit("line3", "line3\nextra"),
                new Patch.Edit("line15\n", "")));

        assertTrue(result.source().contains("line3\nextra\nline4"));
        assertFalse(result.source().contains("line15"));
        assertTrue(result.diff().contains("@@ -1,6 +1,7 @@"), result.diff());
        assertTrue(result.diff().contains("@@ -12,7 +13,6 @@"), result.diff());
    }

    @Test void keepsCrlfAndRejectsBadEdits() {
        String crlf = CODE.replace("\n", "\r\n");
        var result = Patch.apply("A.ts", crlf, crlf, 1, 7, List.of(new Patch.Edit("int x = 1;", "int x = 2;")));
        assertEquals(crlf.replace("int x = 1;", "int x = 2;"), result.source());

        assertThrows(Patch.Failure.class, () -> Patch.apply("A.ts", CODE, CODE, 1, 7,
                List.of(new Patch.Edit("missing()", "x"))));
        assertThrows(Patch.Failure.class, () -> Patch.apply("A.ts", CODE, CODE, 1, 7,
                List.of(new Patch.Edit("  ", "x"))), "встречается несколько раз");
        assertThrows(Patch.Failure.class, () -> Patch.apply("A.ts", CODE, CODE, 5, 7,
                List.of(new Patch.Edit("int x = 1;", "int x = 2;"))), "вне фрагмента");
        assertThrows(Patch.Failure.class, () -> Patch.apply("A.ts", CODE, CODE, 1, 7, List.of(
                new Patch.Edit("int x = 1;", "a"), new Patch.Edit("x = 1", "b"))), "пересекаются");
        assertThrows(Patch.Failure.class, () -> Patch.apply("A.ts", CODE, CODE, 1, 7,
                List.of(new Patch.Edit("log(x);", "log(x);"))), "без изменений");
    }

    @Test void maskedSecretIsNotWrittenToTheFileOrDiff() {
        String key = "sk-" + "abcdefghijklmnopqrstuv";
        String original = "const a = 1;\nconst key = \"" + key + "\";\n";
        String masked = "const a = 1;\nconst key = \"***API key, sk-a…, 25 симв.***\";\n";

        assertThrows(Patch.Failure.class, () -> Patch.apply("k.ts", original, masked, 1, 2,
                List.of(new Patch.Edit("const key", "export const key"))));

        var result = Patch.apply("k.ts", original, masked, 1, 2, List.of(new Patch.Edit(
                "const key = \"***API key, sk-a…, 25 симв.***\";", "const key = process.env.API_KEY;")));
        assertEquals("const a = 1;\nconst key = process.env.API_KEY;\n", result.source());
        assertFalse(result.diff().contains(key));
        assertTrue(result.diff().contains("-const key = \"***API key"));
    }
}
