# Авторизация и интеграция frontend

[README](../README.md) · [Работающее API](api.md) · [Локальный запуск](development.md)

Реализован вход через GitHub OAuth App и серверные сессии в PostgreSQL. Точные маршруты перечислены в [api.md](api.md#маршруты). Регистрация с паролем и JWT в текущей схеме не используются.

## Сценарий входа

1. Браузер переходит на `/oauth2/authorization/github`; Spring Security создает временную HttpSession для OAuth и направляет пользователя на GitHub.
2. GitHub возвращает браузер на `/login/oauth2/code/github`.
3. Backend получает профиль GitHub и сохраняет пользователя через upsert по стабильному `github_id`. Повторный вход сохраняет UUID пользователя и обновляет профиль.
4. После успешной аутентификации временная OAuth-сессия завершается, создается сессия приложения и записывается cookie `autoreview_session`.
5. Браузер переходит на `LOGIN_SUCCESS_URL`. При отказе OAuth временная сессия завершается, новая сессия приложения не создается, выполняется переход на `LOGIN_FAILURE_URL`.

## Сессия приложения

Токен создается из 32 случайных байт и передается в HttpOnly-cookie. В БД хранится его SHA-256, а не исходный токен. Cookie имеет `Path=/`, `SameSite=Lax` и управляемый `Secure`; срок сессии — 14 дней без продления при каждом запросе.

Backend проверяет формат токена, наличие записи, `expiresAt` и отсутствие `revokedAt`. Действующая сессия задает `SessionPrincipal` с UUID пользователя. Обычная HttpSession не является альтернативным способом входа в API; она используется во время OAuth.

Выход отзывает текущую сессию, очищает cookie и возвращает `204`. Другие сессии этого пользователя продолжают действовать. Получение профиля и изменение пользовательских данных не должны требовать передачи `owner_id` от frontend: текущего пользователя определяет backend.

## Профиль текущего пользователя

Пример ответа `GET /api/v1/auth/me`:

```json
{
  "id": "3fbe8a41-5267-4d26-9afd-095efc376e70",
  "login": "developer",
  "name": null,
  "avatar_url": null
}
```

`id` — UUID пользователя AutoReview. `name` и `avatar_url` могут быть `null`. Исходный токен сессии и его хэш в ответ не включаются. UUID текущего пользователя backend получает из проверенной сессии; frontend не передаёт его параметром `/me`.

Ответ профиля имеет `Cache-Control: no-store`. При отсутствии, некорректном формате, истечении или отзыве сессии ответ имеет статус 401:

```json
{
  "error": {
    "code": "auth_required",
    "message": "Для выполнения действия необходимо войти",
    "details": {}
  }
}
```

## CSRF и изменяющие запросы

Ответ `GET /api/v1/auth/csrf`:

```json
{
  "token": "<CSRF-токен из ответа>",
  "header_name": "X-XSRF-TOKEN"
}
```

Это отдельный защитный токен, который не подтверждает вход. Spring хранит ожидаемое значение в cookie `XSRF-TOKEN` с `HttpOnly`; frontend получает значение для отправки из JSON. Передавать нужно именно `token` из ответа: стандартный механизм Spring дополнительно обрабатывает его перед сравнением.

Получайте CSRF-токен при загрузке frontend, после успешного входа и после выхода. Для `POST`, `PUT`, `DELETE` передавайте его в заголовке с именем из `header_name`. Это относится и к гостевым изменяющим запросам. Отсутствующий или неправильный CSRF-токен даёт 403 `forbidden`; такое поведение не означает, что сессия обязательно отсутствует.

Пример запросов с frontend после возвращения из OAuth:

```javascript
const backendUrl = "http://localhost:8080";

const csrfResponse = await fetch(`${backendUrl}/api/v1/auth/csrf`, {
  credentials: "include"
});
if (!csrfResponse.ok) {
  throw new Error("Не удалось получить CSRF-токен");
}
const csrf = await csrfResponse.json();

const meResponse = await fetch(`${backendUrl}/api/v1/auth/me`, {
  credentials: "include"
});
// 200 — показать профиль; 401 — показать кнопку входа.

const logoutResponse = await fetch(`${backendUrl}/api/v1/auth/logout`, {
  method: "POST",
  credentials: "include",
  headers: { [csrf.header_name]: csrf.token }
});
// Только после 204 обновить интерфейс как для гостя.
// После успешного выхода получить CSRF-токен повторно.
```

Для начала OAuth используйте обычный переход браузера, например кнопку со ссылкой на `${backendUrl}/oauth2/authorization/github` или `window.location.assign(...)`. Это навигация на GitHub и обратно, а не API-запрос через `fetch`.

## Настройки авторизации

| Переменная | Назначение |
|---|---|
| `GITHUB_CLIENT_ID` | Client ID GitHub OAuth App. |
| `GITHUB_CLIENT_SECRET` | Client secret GitHub OAuth App; хранится в локальном окружении и секретах развёртывания. |
| `SESSION_COOKIE_SECURE` | `false` только для локального HTTP; для HTTPS — `true`. По умолчанию `true`. Настройка также применяется к CSRF-cookie. |
| `FRONTEND_ORIGIN` | Разрешённый origin, например `http://localhost:5173`: протокол, хост и порт, без пути. Пустое значение не разрешает запросы с другого origin. |
| `LOGIN_SUCCESS_URL` | Страница перехода после создания сессии. Для локальной проверки backend — `/health`; с frontend — его адрес. По умолчанию `/`. |
| `LOGIN_FAILURE_URL` | Страница перехода после неудачного OAuth. Для локального backend — `/login?error`; позже можно указать страницу frontend. |

В GitHub OAuth App для локального backend задаётся callback `http://localhost:8080/login/oauth2/code/github`. Это не `LOGIN_SUCCESS_URL`: callback принимает результат GitHub, затем наш обработчик создаёт сессию и отправляет браузер на страницу успешного входа.

CORS разрешает конкретный `FRONTEND_ORIGIN`, передачу cookie, методы `GET`, `POST`, `PUT`, `DELETE`, `OPTIONS` и заголовки `Content-Type`, `X-XSRF-TOKEN`. На frontend для API-запросов нужен `credentials: "include"`. Предварительный `OPTIONS` обрабатывается до проверки входа.

Разные порты одного `localhost` — разные origin, поэтому нужен CORS, но они совместимы с `SameSite=Lax`. Размещение frontend и backend на совершенно разных сайтах требует отдельного согласования cookie: разрешение CORS само по себе не снимает ограничения `SameSite`. Для текущей схемы production можно разместить frontend и backend на HTTPS-поддоменах одного сайта.

## Ручная проверка

После настройки GitHub OAuth App и локального окружения проверьте в браузере:

1. Переход на `/oauth2/authorization/github` и возвращение после входа.
2. `GET /api/v1/auth/me` возвращает профиль.
3. Получение CSRF через `/api/v1/auth/csrf`.
4. `POST /api/v1/auth/logout` с CSRF возвращает `204`.
5. Следующий `/api/v1/auth/me` возвращает `401`.
6. Отмену OAuth и переход на страницу неудачного входа.
7. Запросы с фактического origin frontend и передачу cookie.

MockMvc проверяет цепочку Spring Security и обработчики, но не настоящий обмен с GitHub или ограничения cookie конкретного браузера. Автоматические команды проверки приведены в [development.md](development.md#тесты).

Основные реализации: [SecurityConfig](../src/main/java/ru/ssau/autoreview/security/SecurityConfig.java), [UserSessionService](../src/main/java/ru/ssau/autoreview/service/UserSessionService.java), [SessionCookieService](../src/main/java/ru/ssau/autoreview/security/SessionCookieService.java), [GithubUserService](../src/main/java/ru/ssau/autoreview/service/GithubUserService.java).

