package ru.ssau.autoreview.controller;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ConfigController {
    @GetMapping("/api/v1/config")
    public Map<String, Object> config() {
        return Map.of("llm", Map.of("enabled", false),
                "limits", Map.of("files", 3000, "file_mb", 1, "preview_files", 50));
    }
}
