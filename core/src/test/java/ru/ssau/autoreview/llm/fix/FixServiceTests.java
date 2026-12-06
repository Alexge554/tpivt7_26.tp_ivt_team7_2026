package ru.ssau.autoreview.llm.fix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import ru.ssau.autoreview.entity.Analysis;
import ru.ssau.autoreview.entity.AnalysisFile;
import ru.ssau.autoreview.entity.Finding;
import ru.ssau.autoreview.entity.Fix;
import ru.ssau.autoreview.entity.Rule;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.entity.enums.AnalysisStatus;
import ru.ssau.autoreview.entity.enums.FixStatus;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.llm.LlmGateway;
import ru.ssau.autoreview.llm.LlmProvider;
import ru.ssau.autoreview.llm.LlmRequest;
import ru.ssau.autoreview.llm.LlmResponse;
import ru.ssau.autoreview.llm.LlmService;
import ru.ssau.autoreview.llm.StubLlmProvider;
import ru.ssau.autoreview.llm.prompt.PromptBuilder;
import ru.ssau.autoreview.llm.prompt.PromptCatalog;
import ru.ssau.autoreview.repository.FindingRepository;
import ru.ssau.autoreview.repository.FixRepository;
import ru.ssau.autoreview.service.AnalysisSourceStorage;
import ru.ssau.autoreview.service.ReliabilityAnalysisService;
import ru.ssau.autoreview.service.SecurityAnalysisService;

class FixServiceTests {
    static final UUID FINDING = UUID.fromString("c1d2e3f4-0000-4000-8000-000000000010");
    static final UUID OWNER = UUID.fromString("c1d2e3f4-0000-4000-8000-000000000011");
    static final String COMMENT = "export function Comment({ c }) {\n  return <div dangerouslySetInnerHTML={{ __html: c.text }} />;\n}\n";
    static final String BAD_LINE = "return <div dangerouslySetInnerHTML={{ __html: c.text }} />;";

    final ObjectMapper mapper = new ObjectMapper();
    final FindingRepository findings = mock(FindingRepository.class);
    final FixRepository fixes = mock(FixRepository.class);
    final AnalysisSourceStorage sources = mock(AnalysisSourceStorage.class);
    final Analysis analysis = mock(Analysis.class);
    final AnalysisFile file = mock(AnalysisFile.class);
    final Rule rule = mock(Rule.class);
    final Finding finding = mock(Finding.class);
    final User owner = mock(User.class);

    FixServiceTests() {
        when(findings.findByIdAndAnalysis_Owner_IdAndAnalysis_ExpiresAtAfter(any(), any(), any())).thenReturn(Optional.of(finding));
        when(finding.getAnalysis()).thenReturn(analysis);
        when(finding.getFile()).thenReturn(file);
        when(finding.getRule()).thenReturn(rule);
        when(finding.getLineStart()).thenReturn(2);
        when(finding.getLineEnd()).thenReturn(2);
        when(finding.getMessage()).thenReturn("HTML выводится без экранирования.");
        when(rule.getId()).thenReturn("SEC-004");
        when(rule.getTitle()).thenReturn("XSS");
        when(file.getPath()).thenReturn("src/Comment.tsx");
        when(file.getPlatform()).thenReturn(Platform.react);
        when(analysis.getStatus()).thenReturn(AnalysisStatus.completed);
        when(analysis.getFinishedAt()).thenReturn(Instant.now().minus(1, ChronoUnit.DAYS));
        when(analysis.getOwner()).thenReturn(owner);
        when(analysis.isLlmConsent()).thenReturn(true);
        when(sources.read(file)).thenReturn(COMMENT);
    }

    FixService service(LlmProvider provider) {
        var catalog = new PromptCatalog(mapper);
        var cache = mock(ru.ssau.autoreview.llm.LlmCacheService.class);
        when(cache.find(any())).thenReturn(Optional.empty());
        var llm = new LlmService(provider, new LlmGateway(provider, 2), cache, catalog, 10);
        return new FixService(findings, fixes, sources, llm, catalog, new PromptBuilder(catalog, mapper),
                new SecurityAnalysisService(), new ReliabilityAnalysisService());
    }

    FixService answering(String find, String replace) {
        return service(new StubLlmProvider("stub-model", request -> "{\"edits\":[{\"find\":\"" + find + "\",\"replace\":\""
                + replace + "\"}],\"explanation\":\"Текст выводится как строка.\"}"));
    }

    @Test void verifiedFixIsSavedAsSuggestedFix() {
        var result = answering(BAD_LINE, "return <div>{c.text}</div>;").fix(FINDING, OWNER, false);

        assertEquals(FixStatus.verified, result.status());
        assertTrue(result.diff().startsWith("--- a/src/Comment.tsx\n+++ b/src/Comment.tsx\n@@ -1,3 +1,3 @@\n"), result.diff());
        assertTrue(result.diff().contains("+  return <div>{c.text}</div>;"));
        assertTrue(result.message().startsWith("После исправления правило SEC-004 больше не срабатывает"));
        var saved = ArgumentCaptor.forClass(Fix.class);
        verify(fixes).save(saved.capture());
        assertEquals(FixStatus.verified, saved.getValue().getStatus());
        assertEquals("stub-model", saved.getValue().getLlmModel());
        assertEquals("v1.s1", saved.getValue().getPromptVersion());
        verify(finding).setSuggestedFix(result.diff());
        verify(findings).save(finding);
    }

    @Test void suppressionCommentIsNotAFix() {
        var result = answering(BAD_LINE, "// reviewer-ignore: SEC-004 доверенный HTML\\n  " + BAD_LINE)
                .fix(FINDING, OWNER, false);
        assertEquals(FixStatus.not_fixed, result.status());
        assertTrue(result.diff().contains("reviewer-ignore"));
        verify(finding, never()).setSuggestedFix(anyString());
    }

    @Test void patchThatDoesNotApplyIsReported() {
        var result = answering("innerHTML = x;", "textContent = x;").fix(FINDING, OWNER, false);
        assertEquals(FixStatus.apply_failed, result.status());
        assertNull(result.diff());
        assertTrue(result.message().contains("не найден"));
        var saved = ArgumentCaptor.forClass(Fix.class);
        verify(fixes).save(saved.capture());
        assertNull(saved.getValue().getDiff());
    }

    @Test void requestsThatCannotBeServedAreRejectedBeforeLlm() {
        Function<LlmRequest, String> never = request -> { throw new AssertionError("LLM не должна вызываться"); };
        var service = service(new StubLlmProvider("stub-model", never));

        when(sources.read(file)).thenReturn(null);
        assertEquals("source_unavailable", assertThrows(FixException.class, () -> service.fix(FINDING, OWNER, false)).code());

        when(rule.getId()).thenReturn("REL-002");
        var unsupported = assertThrows(FixException.class, () -> service.fix(FINDING, OWNER, false));
        assertEquals(422, unsupported.status());
        assertEquals("fix_not_supported", unsupported.code());

        when(rule.getId()).thenReturn("SEC-004");
        when(sources.read(file)).thenReturn(COMMENT);
        when(analysis.isLlmConsent()).thenReturn(false);
        var cloud = service(new CloudProvider(never));
        assertEquals("consent_required", assertThrows(FixException.class, () -> cloud.fix(FINDING, OWNER, false)).code());

        var off = service(new CloudProvider(never) {
            @Override public boolean available() { return false; }
        });
        assertEquals(503, assertThrows(FixException.class, () -> off.fix(FINDING, OWNER, true)).status());
        verify(fixes, never()).save(any());
    }

    @Test void consentInRequestAllowsCloudProvider() {
        when(analysis.isLlmConsent()).thenReturn(false);
        var cloud = service(new CloudProvider(request -> "{\"edits\":[{\"find\":\"" + BAD_LINE
                + "\",\"replace\":\"return <div>{c.text}</div>;\"}],\"explanation\":\"Без HTML.\"}"));
        assertEquals(FixStatus.verified, cloud.fix(FINDING, OWNER, true).status());
    }

    static class CloudProvider implements LlmProvider {
        private final StubLlmProvider stub;
        CloudProvider(Function<LlmRequest, String> answer) { stub = new StubLlmProvider("cloud-model", answer); }
        @Override public String name() { return "deepseek"; }
        @Override public String model() { return "cloud-model"; }
        @Override public String kind() { return "cloud"; }
        @Override public boolean available() { return true; }
        @Override public LlmResponse complete(LlmRequest request) { return stub.complete(request); }
    }
}
