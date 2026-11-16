package ru.ssau.autoreview.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.ssau.autoreview.dto.rules.RuleList;
import ru.ssau.autoreview.service.RuleCatalogueService;

@RestController
@RequestMapping("/api/v1/rules")
@RequiredArgsConstructor
@SecurityScheme(name = "sessionCookie", type = SecuritySchemeType.APIKEY,
        in = SecuritySchemeIn.COOKIE, paramName = "autoreview_session")
public class RuleController {
    private final RuleCatalogueService catalogue;

    @GetMapping
    @Operation(summary = "Каталог правил",
            description = "Все правила без пагинации. Требуется действующая сессия. available отражает готовность алгоритма, независимо от enabled_by_default.",
            security = @SecurityRequirement(name = "sessionCookie"))
    @ApiResponse(responseCode = "200", description = "Полный каталог правил",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = RuleList.class)))
    @ApiResponse(responseCode = "401", description = "auth_required — нет действующей сессии",
            content = @Content(mediaType = "application/json", schema = @Schema(type = "object"),
                    examples = @ExampleObject(value = "{\"error\":{\"code\":\"auth_required\",\"message\":\"Требуется вход\",\"details\":{}}}")))
    @ApiResponse(responseCode = "500", description = "internal_error — ошибка получения каталога",
            content = @Content(mediaType = "application/json", schema = @Schema(type = "object"),
                    examples = @ExampleObject(value = "{\"error\":{\"code\":\"internal_error\",\"message\":\"Внутренняя ошибка сервера\",\"details\":{}}}")))
    public ResponseEntity<RuleList> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(catalogue.list());
    }
}
