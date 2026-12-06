package ru.ssau.autoreview.llm.prompt;

import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CodeContextTests {
    final CodeContext context = new CodeContext();

    static final String JAVA = String.join("\n",
            "class UserService {",                                     // 1
            "    User find(Long id) {",                                // 2
            "        return repo.findById(id).orElseThrow();",         // 3
            "    }",                                                   // 4
            "    List<User> search(String email) {",                   // 5
            "        if (email == null) {",                            // 6
            "            return List.of();",                           // 7
            "        } else {",                                        // 8
            "            String sql = \"SELECT * FROM u WHERE e='\" + email + \"'\";", // 9
            "            return jdbc.query(sql, mapper);",             // 10
            "        }",                                               // 11
            "    }",                                                   // 12
            "    void delete(Long id) { repo.deleteById(id); }",       // 13
            "}");                                                      // 14

    @Test void takesEnclosingMethodAndOtherSignatures() {
        var fragment = context.extract(JAVA, 10, 10, 6000);
        assertEquals(5, fragment.firstLine());
        assertEquals(12, fragment.lastLine());
        assertFalse(fragment.truncated());
        assertTrue(fragment.text().startsWith("    List<User> search(String email) {"));
        assertTrue(fragment.text().endsWith("    }"));
    }

    @Test void signaturesListsMethodsOutsideFragment() {
        var fragment = context.extract(JAVA, 10, 10, 6000);
        assertTrue(fragment.signatures().contains("User find(Long id)"));
        assertTrue(fragment.signatures().stream().noneMatch(s -> s.startsWith("if") || s.startsWith("} else")));
    }

    @Test void fallsBackToLinesAroundFindingWhenMethodIsTooBig() {
        String body = IntStream.rangeClosed(1, 400).mapToObj(i -> "        total += item" + i + ".price();")
                .collect(Collectors.joining("\n"));
        String source = "class Big {\n    int sum() {\n        int total = 0;\n" + body + "\n        return total;\n    }\n}";
        var fragment = context.extract(source, 200, 200, 600);
        assertTrue(fragment.truncated());
        assertTrue(fragment.firstLine() <= 200 && fragment.lastLine() >= 200);
        assertTrue(CodeContext.tokens(fragment.text()) <= 600);
    }

    @Test void clampsLinesOutsideFile() {
        var fragment = context.extract("int a = 1;\nint b = 2;", 10, 12, 6000);
        assertEquals(2, fragment.lastLine());
    }

    @Test void destructuredParametersDoNotCloseTheMethod() {
        String tsx = "export function Comment({ c }) {\n  return <div dangerouslySetInnerHTML={{ __html: c.text }} />;\n}\n";
        for (int line : new int[] {1, 2}) {
            var fragment = context.extract(tsx, line, line, 6000);
            assertEquals(1, fragment.firstLine());
            assertEquals(3, fragment.lastLine());
        }
    }
}
