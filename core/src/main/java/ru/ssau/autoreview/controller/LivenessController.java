package ru.ssau.autoreview.controller;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LivenessController {
    @GetMapping("/health/live")
    public Map<String, String> liveness() {
        return Map.of("status", "ok");
    }
}
