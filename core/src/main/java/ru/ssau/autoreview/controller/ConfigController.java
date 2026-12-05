package ru.ssau.autoreview.controller;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.ssau.autoreview.llm.LlmService;

@RestController
@RequiredArgsConstructor
public class ConfigController {
    private final LlmService llm;

    /** llm.enabled — на сервере настроен провайдер LLM; consent_required — нужна галочка согласия (облачный провайдер). */
    @GetMapping("/api/v1/config")
    public Map<String, Object> config() {
        return Map.of("llm", llm.describe(),
                "limits", Map.of("files", 3000, "file_mb", 1, "preview_files", 50));
    }
}
