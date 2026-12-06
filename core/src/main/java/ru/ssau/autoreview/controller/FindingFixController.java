package ru.ssau.autoreview.controller;

import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.ssau.autoreview.llm.fix.FixService;
import ru.ssau.autoreview.security.SessionPrincipal;

/** POST /api/v1/findings/{id}/fix — проверенное исправление замечания (UC-6). */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class FindingFixController {
    private final FixService fixes;

    @PostMapping("/findings/{id}/fix")
    public ResponseEntity<FixService.Result> fix(@PathVariable UUID id, @AuthenticationPrincipal SessionPrincipal principal,
            @RequestBody(required = false) Map<String, Object> body) {
        boolean consent = body != null && Boolean.TRUE.equals(body.get("consent"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(fixes.fix(id, principal.userId(), consent));
    }
}
