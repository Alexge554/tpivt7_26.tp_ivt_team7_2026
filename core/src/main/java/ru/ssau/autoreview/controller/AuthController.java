package ru.ssau.autoreview.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import lombok.RequiredArgsConstructor;
import ru.ssau.autoreview.dto.auth.CurrentUserResponse;
import ru.ssau.autoreview.security.SessionPrincipal;
import ru.ssau.autoreview.service.UserProfileService;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserProfileService userProfileService;

    @GetMapping("/me")
    public ResponseEntity<CurrentUserResponse> me(
            @AuthenticationPrincipal SessionPrincipal principal
    ) {
        CurrentUserResponse body =
                userProfileService.getByUserId(principal.userId());

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }
}
