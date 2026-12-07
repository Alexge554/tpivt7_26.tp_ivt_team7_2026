package ru.ssau.autoreview.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JavaComplexityTests {
    @Test
    void countsJavaBranchesInOneUnitIncludingLambdasAndAnonymousMethods() {
        var source = new ComplexitySource("""
            class Jobs {
                @Override
                public void
                run() {
                    if (a && b || c) check();
                    else if (b) check();
                    for (var item : items) check();
                    for (int i = 0; i < limit; i++) check();
                    while (a) check();
                    do check(); while (b);
                    switch (kind) {
                        case 1, 2 -> check();
                        case 3 -> check();
                        default -> check();
                    }
                    try { check(); }
                    catch (IOException | RuntimeException error) { check(); }
                    finally { check(); }
                    IntUnaryOperator transform = x -> x > 0 ? 1 : 0;
                    Runnable callback = new Runnable() {
                        public void run() { if (a) check(); }
                    };
                    List<? extends String> texts = List.of("if && while ? :"); // if || case
                }
            }
            """);

        assertThat(JavaComplexity.analyze(source)).singleElement().satisfies(unit -> {
            assertThat(unit.name()).isEqualTo("run");
            assertThat(source.line(unit.declarationStart())).isEqualTo(2);
            assertThat(source.line(unit.nameStart())).isEqualTo(4);
            assertThat(source.line(unit.end() - 1)).isEqualTo(24);
            assertThat(unit.branches()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "if", 3, "&& и ||", 2, "for", 2, "while", 1, "do-while", 1, "case", 2, "catch", 1, "?:", 1));
        });
    }

    @Test
    void recognizesJavaUnitsAndSkipsGeneratedTypesAndMethods() {
        var source = new ComplexitySource("""
            @vendor.Generated("tool")
            class GeneratedCode {
                void skipped() { if (a) check(); }
            }
            interface Jobs {
                void abstractMethod();
                default int next(int value) { return value > 0 ? 1 : 2; }
            }
            record Work(int value) {
                static { if (a) check(); }
                Work { if (value < 0) throw new IllegalArgumentException(); }
                @vendor.Generated
                void skipped() { if (a) check(); }
            }
            class Runner {
                { if (a) check(); }
                Runner() { if (a) check(); }
                IntUnaryOperator trim = x -> x > 0 ? x : 0;
            }
            """);

        List<ComplexityUnit> units = JavaComplexity.analyze(source);
        assertThat(units).extracting(ComplexityUnit::name)
            .containsExactly("next", "<static init>", "Work", "<init>", "Runner", "trim");
        assertThat(units).allSatisfy(unit -> assertThat(unit.branches()).hasSize(1).containsValue(1));
        assertThat(source.line(units.getLast().nameStart())).isEqualTo(18);
    }

    @Test
    void recognizesConstantLookupSwitchesButRejectsCasesWithBehavior() {
        var source = new ComplexitySource("""
            class Lookup {
                int arrow(int code) {
                    return switch (code) {
                        case 0, 1 -> -1;
                        case 2 -> { yield Codes.OK; }
                        default -> throw new IllegalArgumentException();
                    };
                }
                int colon(int code) {
                    switch (code) {
                        case 0:
                        case 1: return OK;
                        default: return 42;
                    }
                }
                int behavior(int code) {
                    return switch (code) {
                        case 0 -> lookup(code);
                        default -> 42;
                    };
                }
                int multipleStatements(int code) {
                    check();
                    return switch (code) {
                        case 0 -> 1;
                        default -> 42;
                    };
                }
            }
            """);

        List<ComplexityUnit> units = JavaComplexity.analyze(source);
        assertThat(units).extracting(ComplexityUnit::lookupSwitch).containsExactly(true, true, false, false);
        assertThat(units).extracting(unit -> unit.branches().get("case")).containsExactly(2, 2, 1, 1);
    }

    @Test
    void resolvesKnownBindingsBeforeGuessingConstantNames() {
        ComplexitySource source = new ComplexitySource("""
            class Lookup {
                static final String label = "yes";
                static String MUTABLE = "no";
                String fromField(int key) {
                    return switch (key) { case 1 -> label; case 2 -> Lookup.label; default -> ""; };
                }
                String fromParameter(int key, String VALUE) {
                    return switch (key) { case 1 -> VALUE; default -> ""; };
                }
                String fromMutableField(int key) {
                    return switch (key) { case 1 -> MUTABLE; default -> ""; };
                }
            }
            """);
        assertThat(JavaComplexity.analyze(source)).extracting(ComplexityUnit::lookupSwitch)
            .containsExactly(true, false, false);
    }
}
