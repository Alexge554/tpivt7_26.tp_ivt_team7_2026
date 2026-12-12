package ru.ssau.autoreview.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.entity.enums.Severity;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;

class SecurityAnalysisServiceTests {
    private final SecurityAnalysisService service = new SecurityAnalysisService();

    private List<SecurityFinding> scan(String source, Platform platform) {
        return service.analyze("src/Example." + (platform == Platform.java ? "java" : "ts"), source, platform);
    }

    @Test
    void secretIncludesOriginalLocationAndAgreedJsonFormat() throws Exception {
        var results = scan("// Комментарий\r\nclass Example {\r\n String password = \"secret123456\";\r\n}", Platform.java);
        assertThat(results).hasSize(1);
        var finding = results.getFirst();
        assertThat(finding.ruleId()).isEqualTo("SEC-001");
        assertThat(finding.severity()).isEqualTo(Severity.HIGH);
        assertThat(finding.lineStart()).isEqualTo(3);
        assertThat(finding.lineEnd()).isEqualTo(3);
        assertThat(finding.snippet()).isEqualTo(" String password = \"secret123456\";");
        var json = new ObjectMapper().readTree(new ObjectMapper().writeValueAsString(finding));
        assertThat(json.size()).isEqualTo(13);
        assertThat(json.path("rule_id").asText()).isEqualTo("SEC-001");
        assertThat(json.path("category").asText()).isEqualTo("Security");
        assertThat(json.path("confidence").asDouble()).isEqualTo(1.0);
        assertThat(json.get("verified").isNull()).isTrue();
        assertThat(json.get("suggested_fix").isNull()).isTrue();
        assertThat(json.path("line_start").asInt()).isEqualTo(3);
        assertThat(json.path("suppressed").asBoolean()).isFalse();
        assertThat(finding.message()).isNotBlank();
        assertThat(finding.recommendation()).isNotBlank();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "const token = 'secret123456';|SEC-001",
            "const value = 'AKIAIOSFODNN7EXAMPLE';|SEC-001",
            "const value = 'ghp_ExampleExampleExample';|SEC-001",
            "const config = {password: 'secret123456'};|SEC-001",
            "const value = `hello ${name}`; eval(value);|SEC-009",
            "new Function('input', code);|SEC-009",
            "setTimeout('run(' + value + ')', 10);|SEC-009"
    })
    void detectsUnsafeTypescript(String code, String rule) {
        assertThat(scan(code, Platform.ts_backend)).extracting(SecurityFinding::ruleId).containsExactly(rule);
    }

    /**
     * Ложные срабатывания SEC-001, найденные при проверке цикла обратной связи (#123): имя параметра, ключ настройки,
     * плейсхолдер и ключ хранилища — не секреты. Настоящие значения рядом по-прежнему находятся.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "class A { private static final String PASSWORD_PARAM = \"password\"; }|java",
            "class A { private static final String SECRET_KEY_PROPERTY = \"app.jwt.secret\"; }|java",
            "class A { String clientSecret = \"oauth2.client.secret\"; }|java",
            "class A { String password = \"${DB_PASSWORD}\"; }|java",
            "const dbPassword = '{{ DB_PASSWORD }}';|ts_backend",
            "export const TOKEN_STORAGE_KEY = 'access_token';|ts_backend",
            "const TOKEN_CLAIM = 'refresh_token';|ts_backend"
    })
    void secretReferencesAreNotSecrets(String code, Platform platform) {
        assertThat(scan(code, platform)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "class A { private static final String JWT_SECRET = \"super-secret-key-12345\"; }|java",
            "class A { String password = \"password\"; }|java",
            "class A { String apiKey = \"a1b2.c3d4e5f6\"; }|java",
            "class A { String dbPassword = \"Pa55.word\"; }|java"
    })
    void hardcodedValuesNextToReferencesAreStillSecrets(String code, Platform platform) {
        assertThat(scan(code, platform)).extracting(SecurityFinding::ruleId).containsExactly("SEC-001");
    }

    @Test
    void noFindingsForSafeCodeCommentsAndStringContainingCode() {
        assertThat(scan("""
                // const token = 'secret123456'; eval(input);
                /* crypto.createHash("md5"); */
                const documentation = "eval(input)";
                const password = process.env.PASSWORD;
                const passwordLabel = "Введите пароль";
                const tokenType = "application/json";
                const privateKey = "./some/key.pem";
                const apiKey = "pk_live_publicKey";
                const parsed = JSON.parse(text);
                setTimeout(() => work(), 50);
                setInterval(callback, 100);
                object.eval(input);
                """, Platform.ts_backend)).isEmpty();
        assertThat(scan("", Platform.java)).isEmpty();
    }

    @Test
    void browserSecretsAndStorageArePlatformSpecific() {
        String code = """
                const key = import.meta.env.VITE_SECRET_KEY;
                const other = process.env.REACT_APP_PRIVATE_KEY;
                localStorage.setItem("accessToken", token);
                sessionStorage["jwt"] = token;
                localStorage.setItem("theme", "dark");
                """;
        assertThat(scan(code, Platform.react)).extracting(SecurityFinding::severity)
                .containsExactly(Severity.HIGH, Severity.HIGH, Severity.MEDIUM, Severity.MEDIUM);
        assertThat(scan(code, Platform.ts_backend)).isEmpty();
    }

    @Test
    void testSecretsAreRetainedWithInfoSeverity() {
        assertThat(service.analyze("src/__tests__/auth.spec.ts", "const token = 'secret123456';", Platform.react))
                .singleElement().extracting(SecurityFinding::severity).isEqualTo(Severity.INFO);
    }

    @Test
    void dynamicTemplateIsNotHardcodedSecret() {
        assertThat(scan("const token = `prefix-${value}`;", Platform.ts_backend)).isEmpty();
    }

    @Test
    void unsafeHtmlReportsMultilineRange() {
        var findings = scan("element.innerHTML =\n  render(\n    input\n  );", Platform.react);
        assertThat(findings).singleElement().satisfies(finding -> {
            assertThat(finding.ruleId()).isEqualTo("SEC-004");
            assertThat(finding.lineStart()).isEqualTo(1);
            assertThat(finding.lineEnd()).isEqualTo(4);
        });
    }

    @Test
    void reactHtmlSinksRespectSanitizers() {
        String code = """
                <div dangerouslySetInnerHTML={{ __html: comment.text }} />;
                document.write(user.html);
                node.insertAdjacentHTML("beforeend", user.html);
                node.outerHTML = input;
                <div dangerouslySetInnerHTML={{ __html: DOMPurify.sanitize(input) }} />;
                node.innerHTML = sanitizeHtml(input);
                node.innerHTML = "<p>static</p>";
                """;
        assertThat(scan(code, Platform.react)).extracting(SecurityFinding::ruleId)
                .containsExactly("SEC-004", "SEC-004", "SEC-004", "SEC-004");
        assertThat(scan("node.innerHTML = DOMPurify.sanitize(safe) + unsafe;", Platform.react))
                .singleElement().extracting(SecurityFinding::ruleId).isEqualTo("SEC-004");
    }

    @Test
    void angularTrustBypassIsUnsafeButOrdinaryHtmlBindingIsNot() {
        assertThat(scan("this.html = this.sanitizer.bypassSecurityTrustHtml(comment.text);", Platform.angular))
                .singleElement().extracting(SecurityFinding::ruleId).isEqualTo("SEC-004");
        assertThat(scan("this.html = this.sanitizer.bypassSecurityTrustHtml('<p>static</p>');", Platform.angular)).isEmpty();
        assertThat(scan("const template = '<p [innerHTML]=\"text\"></p>';", Platform.angular)).isEmpty();
        assertThat(scan("node.innerHTML = input;", Platform.java)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "MessageDigest.getInstance(\"MD5\");|MEDIUM",
            "Cipher.getInstance(\"AES\");|MEDIUM",
            "Cipher.getInstance(\"DES/CBC/PKCS5Padding\");|MEDIUM",
            "Cipher.getInstance(\"AES/ECB/PKCS5Padding\");|MEDIUM",
            "byte[] passwordHash = MessageDigest.getInstance(\"SHA-256\").digest(password);|HIGH"
    })
    void detectsWeakJavaCrypto(String code, Severity severity) {
        assertThat(scan(code, Platform.java)).singleElement().satisfies(finding -> {
            assertThat(finding.ruleId()).isEqualTo("SEC-005");
            assertThat(finding.severity()).isEqualTo(severity);
        });
    }

    @Test
    void detectsNodeCryptoAndAllowsModernAlgorithms() {
        assertThat(scan("crypto.createHash('md5').update(password).digest('hex');", Platform.ts_backend))
                .singleElement().extracting(SecurityFinding::severity).isEqualTo(Severity.HIGH);
        assertThat(scan("crypto.createCipheriv('des-ede3-cbc', key, iv);", Platform.ts_backend))
                .singleElement().extracting(SecurityFinding::ruleId).isEqualTo("SEC-005");
        assertThat(scan("crypto.createHash('sha256').update(content).digest('hex');", Platform.ts_backend)).isEmpty();
        assertThat(scan("Cipher.getInstance(\"AES/GCM/NoPadding\"); MessageDigest.getInstance(\"SHA-256\");", Platform.java)).isEmpty();
        assertThat(scan("crypto.createHash('md5');", Platform.react)).isEmpty();
    }

    @Test
    void constantEvaluationIsInfoAndFunctionCallbacksAreSafe() {
        assertThat(scan("eval('1+2');\nnew Function('return 1');\nsetTimeout('run()', 10);", Platform.react))
                .extracting(SecurityFinding::severity).containsExactly(Severity.INFO, Severity.INFO, Severity.INFO);
        assertThat(scan("eval(input);", Platform.java)).isEmpty();
        assertThat(scan("setTimeout(function () { work(); }, 10);", Platform.react)).isEmpty();
    }

    @Test
    void suppressionNeedsReasonAndRealCommentOnSameOrPreviousLine() {
        assertThat(scan("// reviewer-ignore: SEC-009 trusted migration\neval(input);", Platform.ts_backend))
                .singleElement().extracting(SecurityFinding::suppressed).isEqualTo(true);
        assertThat(scan("eval(input); // reviewer-ignore: SEC-009 trusted migration", Platform.ts_backend))
                .singleElement().extracting(SecurityFinding::suppressed).isEqualTo(true);
        assertThat(scan("// reviewer-ignore: SEC-009\neval(input);", Platform.ts_backend))
                .singleElement().extracting(SecurityFinding::suppressed).isEqualTo(false);
        assertThat(scan("const text = '// reviewer-ignore: SEC-009 fake';\neval(input);", Platform.ts_backend))
                .singleElement().extracting(SecurityFinding::suppressed).isEqualTo(false);
    }

    @Test
    void disabledRulesExcludedPathsAndImmutableResults() {
        assertThat(service.analyze("src/main.ts", "eval(input);", Platform.ts_backend, Set.of())).isEmpty();
        for (String file : List.of("node_modules/pkg/a.ts", "src/target/a.java", "C:\\repo\\dist\\a.ts", "types.d.ts")) {
            assertThat(service.analyze(file, "eval(input);", Platform.ts_backend)).isEmpty();
        }
        var findings = scan("eval(input);", Platform.ts_backend);
        assertThatThrownBy(findings::clear).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void inputValidationAndUnterminatedSyntaxDoNotHideErrors() {
        assertThatThrownBy(() -> service.analyze(" ", "", Platform.java)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.analyze("a.java", null, Platform.java)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> service.analyze("a.java", "", Platform.java, Set.of("SEC-003")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(scan("eval(", Platform.react)).isEmpty();
        assertThat(scan("const password = \"unterminated", Platform.react)).isEmpty();
        assertThat(scan("if (node.innerHTML === value) {}", Platform.react)).isEmpty();
    }

    @Test
    void snippetIsCappedAndResultsDoNotLeakBetweenCalls() {
        var finding = scan(" ".repeat(210) + "eval(input);", Platform.ts_backend).getFirst();
        assertThat(finding.snippet()).hasSize(200).endsWith("…");
        assertThat(scan("const safe = 1;", Platform.ts_backend)).isEmpty();
    }

    @Test
    void independentProblemsOnSameLineAreNotLost() {
        assertThat(scan("eval(first); eval(second);", Platform.ts_backend)).hasSize(2);
        assertThat(scan("const token = 'secret123456'; const password = 'anotherSecret';", Platform.java)).hasSize(2);
    }
}
