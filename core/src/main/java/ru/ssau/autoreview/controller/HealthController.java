package ru.ssau.autoreview.controller;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.ResponseEntity;
import lombok.RequiredArgsConstructor;
import ru.ssau.autoreview.llm.LlmProvider;
import ru.ssau.autoreview.service.DependencyHealthService;

@RestController
@RequiredArgsConstructor
public class HealthController {
    private final DependencyHealthService dependencies;
    private final LlmProvider llm;

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> result = new LinkedHashMap<>(dependencies.check());
        // LLM необязательна (FR-30): её состояние показывается отдельно и не влияет на готовность сервиса.
        result.put("llm", llm.status());
        return ResponseEntity.status("ok".equals(result.get("status")) ? 200 : 503).body(result);
    }
}
