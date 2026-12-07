package ru.ssau.autoreview.analysis;

import org.junit.jupiter.api.Test;
import ru.ssau.autoreview.entity.enums.Severity;

import static org.assertj.core.api.Assertions.assertThat;

class MaintainabilityAnalyzerTests {
    private final MaintainabilityAnalyzer analyzer = new MaintainabilityAnalyzer(10, 15, 5);

    @Test
    void reportsOnlyAboveBothThresholdsAndShowsTheRelevantThreshold() {
        assertThat(analyzer.analyze("Example.java", javaMethod(9))).isEmpty();
        assertThat(analyzer.analyze("Example.java", javaMethod(10))).singleElement().satisfies(result -> {
            assertThat(result.severity()).isEqualTo(Severity.LOW);
            assertThat(result.complexity()).isEqualTo(11);
            assertThat(result.message()).contains("`check`: 11 (порог 10)", "if 10");
        });
        assertThat(analyzer.analyze("Example.java", javaMethod(14))).singleElement()
                .extracting(MaintainabilityAnalyzer.Result::severity).isEqualTo(Severity.LOW);
        assertThat(analyzer.analyze("Example.java", javaMethod(15))).singleElement().satisfies(result -> {
            assertThat(result.severity()).isEqualTo(Severity.MEDIUM);
            assertThat(result.message()).contains("`check`: 16 (порог 15)");
        });
    }

    @Test
    void appliesBothReactThresholdsOnlyToFunctionalComponents() {
        assertThat(analyzer.analyze("Card.tsx", reactComponent(14))).isEmpty();
        assertThat(analyzer.analyze("Card.tsx", reactComponent(15))).singleElement().satisfies(result -> {
            assertThat(result.severity()).isEqualTo(Severity.LOW);
            assertThat(result.message()).contains("компонента `Card`: 16 (порог для компонентов React 15)");
            assertThat(result.recommendation()).contains("дочерние компоненты");
        });
        assertThat(analyzer.analyze("Card.tsx", reactComponent(19))).singleElement()
                .extracting(MaintainabilityAnalyzer.Result::severity).isEqualTo(Severity.LOW);
        assertThat(analyzer.analyze("Card.tsx", reactComponent(20))).singleElement().satisfies(result -> {
            assertThat(result.severity()).isEqualTo(Severity.MEDIUM);
            assertThat(result.message()).contains("21 (порог для компонентов React 20)");
        });
        assertThat(analyzer.analyze("Card.tsx", reactComponent(10).replace("Card", "useCard"))).singleElement()
                .extracting(MaintainabilityAnalyzer.Result::severity).isEqualTo(Severity.LOW);

        var configured = new MaintainabilityAnalyzer(2, 5, 3);
        assertThat(configured.analyze("Card.tsx", reactComponent(5))).singleElement().satisfies(result -> {
            assertThat(result.severity()).isEqualTo(Severity.LOW);
            assertThat(result.message()).contains("6 (порог для компонентов React 5)");
        });
    }

    @Test
    void skipsGeneratedSourcesButKeepsTestFilesAndGeneratedSiblingsSeparate() {
        assertThat(analyzer.analyze("generated/Example.java", javaMethod(10))).isEmpty();
        assertThat(analyzer.analyze("src\\generated-sources\\Example.java", javaMethod(10))).isEmpty();
        assertThat(analyzer.analyze("service.generated.ts", reactComponent(20))).isEmpty();
        assertThat(analyzer.analyze("Example.java", "\n".repeat(19) + "// Do NoT eDiT\n" + javaMethod(10))).isEmpty();
        assertThat(analyzer.analyze("ExampleTests.java", "\n".repeat(20) + "// @generated\n" + javaMethod(10)))
                .hasSize(1);
        String methods = "class Example {\n@Generated void ignored() {\n" + javaBranches(10)
                + "}\nvoid kept() {\n" + javaBranches(10) + "}\n}";
        assertThat(analyzer.analyze("Example.java", methods)).extracting(MaintainabilityAnalyzer.Result::name)
                .containsExactly("kept");
        assertThat(analyzer.analyze("Example.jsx", reactComponent(20))).isEmpty();
        assertThat(analyzer.analyze("component.html", "@if (condition) {}")).isEmpty();
    }

    @Test
    void suppressesWithRealAttachedCommentsAndUsesUnicodeColumns() {
        var configured = new MaintainabilityAnalyzer(1, 5, 5);
        String source = "// reviewer-ignore: MNT-001 обоснование\n"
                + "/** Документация */\nexport function ignored() { if (ready) work(); }\n"
                + "const misleading = 'reviewer-ignore: MNT-001 текст';\n"
                + "const emoji = '😀'; function проверить() {\n  if (ready) work();\n}\n";
        assertThat(configured.analyze("server.ts", source)).singleElement().satisfies(result -> {
            assertThat(result.name()).isEqualTo("проверить");
            assertThat(result.lineStart()).isEqualTo(5);
            assertThat(result.columnStart()).isEqualTo(29);
            assertThat(result.lineEnd()).isEqualTo(7);
            assertThat(result.snippet()).contains("function проверить()");
        });

        String annotated = "class Example {\n// reviewer-ignore: MNT-001 обоснование\n"
                + "@Override\npublic void check() { if (ready) work(); }\n}";
        assertThat(configured.analyze("Example.java", annotated)).isEmpty();
    }

    private static String javaMethod(int branches) {
        return "class Example {\nvoid check() {\n" + javaBranches(branches) + "}\n}";
    }

    private static String javaBranches(int branches) {
        return "    if (ready) work();\n".repeat(branches);
    }

    private static String reactComponent(int branches) {
        return "export const Card = () => {\n" + "    if (ready) work();\n".repeat(branches)
                + "    return <section>if &amp;&amp; case</section>;\n};";
    }
}
