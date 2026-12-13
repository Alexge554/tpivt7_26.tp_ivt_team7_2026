package ru.ssau.autoreview.analysis;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;

import static org.assertj.core.api.Assertions.assertThat;

class AccessibilityAnalyzerTests {
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            A11Y-001 | <img src={avatar} />
            A11Y-001 | <input type="image" src={icon} />
            A11Y-001 | <area href="#link" />
            A11Y-002 | <div onClick={open}>Открыть</div>
            A11Y-002 | <span role="button" onClick={open}>Открыть</span>
            A11Y-002 | <li onKeyDown={keys} onClick={open}>Открыть</li>
            A11Y-003 | <input id="email" placeholder="Email" />
            A11Y-003 | <><input placeholder="Email" /></>
            A11Y-003 | <select name="topic"><option>Тема</option></select>
            A11Y-004 | <button><CloseIcon /></button>
            A11Y-004 | <a href="/home" aria-label="">{/* icon */}<svg /></a>
            A11Y-005 | <a href="#" onClick={open}>Открыть</a>
            A11Y-005 | <a href={null} onClick={open}>Открыть</a>
            A11Y-006 | <div tabIndex={3}>Фокус</div>
            A11Y-006 | <div tabindex="1" />
            """)
    void reportsExpectedRule(String rule, String jsx) {
        assertThat(scan(jsx)).extracting(SecurityFinding::ruleId).containsExactly(rule);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<img alt=\"\" />", "<img alt={name} />", "<img {...props} />", "<img aria-hidden={true} />",
        "<img role=\"presentation\" />", "<div aria-hidden=\"true\" role=\"none\" onClick={open} />",
        "<li role=\"option\" tabIndex={0} onClick={open} onKeyDown={keys}>Москва</li>",
        "<><label htmlFor=\"id\">Поле</label><input id=\"id\" /></>",
        "<><label htmlFor={target}>Поле</label><input id={inputId} /></>",
        "<label><input type=\"checkbox\" />Согласен</label>", "<input type=\"hidden\" />",
        "<button><span><strong>Сохранить</strong></span></button>", "<button>{t('Сохранить')}</button>",
        "<button><img alt=\"Сохранить\" /></button>", "<Button tabIndex={2} />",
        "<a href={url} onClick={track}>Перейти</a>", "<a role=\"button\" tabIndex={0} onKeyDown={keys} onClick={open}>Открыть</a>",
        "<><div tabIndex={0} /><div tabIndex={-1} /><div tabIndex={order} /></>"
    })
    void honoursExceptions(String jsx) {
        assertThat(scan(jsx)).isEmpty();
    }

    @Test
    void preservesReactCoordinatesAndHandlesOnlyRealSuppressionComments() {
        var result = AccessibilityAnalyzer.analyze("src/View.tsx", """
                const text = "reviewer-ignore: A11Y-001 fake";
                export const View = () => <>
                  <img
                    src={photo}
                  />
                  {/* reviewer-ignore: A11Y-001 intentionally unnamed */}
                  <img src={icon} />
                  <div
                    tabIndex={3}
                  />
                </>;
                """.replace("\n", "\r\n"), AccessibilityAnalyzer.SUPPORTED_RULES);
        assertThat(result).hasSize(3);
        assertThat(result.get(0)).satisfies(f -> {
            assertThat(f.lineStart()).isEqualTo(3);
            assertThat(f.lineEnd()).isEqualTo(5);
            assertThat(f.columnStart()).isEqualTo(4);
            assertThat(f.suppressed()).isFalse();
        });
        assertThat(result.get(1).suppressed()).isTrue();
        assertThat(result.get(2).lineStart()).isEqualTo(9);
        assertThat(result.get(2).columnStart()).isEqualTo(5);
    }

    @Test
    void respectsRuleSettingsAndFileExclusions() {
        String text = "const View = () => <img tabIndex={2} />;";
        var enabled = Set.of("A11Y-006");
        assertThat(AccessibilityAnalyzer.analyze("src/View.tsx", text, enabled))
                .extracting(SecurityFinding::ruleId).containsExactly("A11Y-006");
        for (String path : Set.of("src/View.ts", "src/View.stories.tsx", "src/View.spec.tsx",
                "src/View.test.tsx", "__tests__/View.tsx", "test/View.tsx", "tests/View.tsx", "fixtures/View.tsx")) {
            assertThat(AccessibilityAnalyzer.analyze(path, text, enabled)).as(path).isEmpty();
        }
    }

    private static java.util.List<SecurityFinding> scan(String jsx) {
        return AccessibilityAnalyzer.analyze("src/View.tsx", "export const View = () => (" + jsx + ");",
                AccessibilityAnalyzer.SUPPORTED_RULES);
    }
}
