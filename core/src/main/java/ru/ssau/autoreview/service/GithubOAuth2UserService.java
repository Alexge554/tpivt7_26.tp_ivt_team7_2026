package ru.ssau.autoreview.service;

import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import ru.ssau.autoreview.dto.auth.GithubProfile;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.security.GithubPrincipal;

@Service
@RequiredArgsConstructor
public class GithubOAuth2UserService
                implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {

        private final GithubUserService githubUserService;

        private final DefaultOAuth2UserService delegate = new DefaultOAuth2UserService();

        @Override
        public OAuth2User loadUser(OAuth2UserRequest request) {
                OAuth2User githubUser = delegate.loadUser(request);

                Object idValue = githubUser.getAttribute("id");
                String login = githubUser.getAttribute("login");

                if (!(idValue instanceof Number githubId)
                                || githubId.longValue() <= 0
                                || login == null
                                || login.isBlank()) {
                        throw new OAuth2AuthenticationException(
                                        new OAuth2Error("invalid_user_info_response"),
                                        "GitHub вернул профиль без корректного ID или логина");
                }

                GithubProfile profile = new GithubProfile(
                                githubId.longValue(),
                                login,
                                githubUser.getAttribute("name"),
                                githubUser.getAttribute("avatar_url"));

                User user = githubUserService.registerOrUpdate(profile);

                return new GithubPrincipal(user.getId(), githubUser);
        }
}
