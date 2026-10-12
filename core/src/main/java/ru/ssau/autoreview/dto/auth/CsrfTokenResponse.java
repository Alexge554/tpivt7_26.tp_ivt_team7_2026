package ru.ssau.autoreview.dto.auth;

import com.fasterxml.jackson.annotation.JsonProperty;

public record CsrfTokenResponse(
        String token,

        @JsonProperty("header_name") String headerName) {
}
