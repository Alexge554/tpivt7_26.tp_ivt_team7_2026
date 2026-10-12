# Работающее API

[README](../README.md) · [Авторизация и примеры frontend](authentication.md) · [Планируемое API](roadmap.md)

Этот документ описывает зарегистрированные сейчас маршруты. API проектов, анализов, замечаний, правил и вебхуков еще не реализовано. Их проектные договоренности находятся в [roadmap.md](roadmap.md).

## OpenAPI и Swagger

При запущенном backend:

- Swagger UI: `http://localhost:8080/swagger-ui.html`.
- OpenAPI JSON: `http://localhost:8080/v3/api-docs`.

Для структуры DTO и зарегистрированных MVC-операций используйте OpenAPI текущего запущенного приложения. OAuth и logout обрабатываются фильтрами Spring Security; их сценарии описаны в [authentication.md](authentication.md). Генерируемая схема не заменяет описание cookie, CSRF и проверок доступа.

## Маршруты

| Метод и полный путь | Доступ | Поведение |
|---|---|---|
| `GET /health` | Публичный | `200`, `{"status":"ok"}` |
| `GET /api/v1/auth/me` | Действующая сессия | `200` с профилем или `401 auth_required` |
| `GET /api/v1/auth/csrf` | Публичный | `200` с CSRF-токеном и именем заголовка |
| `POST /api/v1/auth/logout` | Корректный CSRF | Отзыв текущей сессии и очистка cookie; `204` без тела |
| `GET /oauth2/authorization/github` | Публичный | Начало OAuth и перенаправление браузера на GitHub |
| `GET /login/oauth2/code/github` | OAuth callback | Прием результата GitHub и переход по результату входа |
| `GET /login` | Публичный | Стандартная страница OAuth-входа Spring Security |

`/health` проверяет доступность HTTP-приложения и возвращает постоянный ответ. Он не проверяет работоспособность БД, очереди или сервиса типов и пока не является проверкой готовности всех зависимостей.

`/me` и `/csrf` имеют `Cache-Control: no-store`. При повторном выходе без сессии корректный CSRF также позволяет получить `204`. Отсутствующий или неверный CSRF приводит к `403` до выполнения logout.

## Формат данных

Контроллеры возвращают JSON. [CurrentUserResponse](../src/main/java/ru/ssau/autoreview/dto/auth/CurrentUserResponse.java) содержит `id`, `login`, `name`, `avatar_url`; [CsrfTokenResponse](../src/main/java/ru/ssau/autoreview/dto/auth/CsrfTokenResponse.java) — `token`, `header_name`. Примеры ответов находятся в [authentication.md](authentication.md).

Идентификатор пользователя передается строкой UUID. `name` и `avatar_url` могут быть `null`. Токен сессии, его хэш и сущности JPA не возвращаются в профиле.

Свойства `avatar_url` и `header_name` явно названы в DTO через `@JsonProperty`. Это не означает, что глобальное преобразование всех будущих полей в snake_case уже настроено. Соглашения будущего бизнес-API описаны в [roadmap.md](roadmap.md).

Для изменяющих запросов frontend получает CSRF через JSON и передает токен в заголовке с именем из `header_name`. Для передачи cookie нужен `credentials: "include"`.

## Ошибки

[ApiSecurityExceptionHandler](../src/main/java/ru/ssau/autoreview/security/ApiSecurityExceptionHandler.java) возвращает отказы Spring Security в формате:

```json
{
  "error": {
    "code": "auth_required",
    "message": "Для выполнения действия необходимо войти",
    "details": {}
  }
}
```

| HTTP | Код | Значение |
|---|---|---|
| `401` | `auth_required` | Для защищенного запроса нет действующей сессии |
| `403` | `forbidden` | Доступ запрещен, в том числе из-за отсутствующего или неверного CSRF |

Общий обработчик ошибок MVC еще не реализован. Ошибки инфраструктуры, неподдерживаемые маршруты и отказы CORS могут возвращаться в другом формате. Frontend должен учитывать HTTP-статус даже без ожидаемого JSON. Планируемые бизнес-коды ошибок вынесены в [roadmap.md](roadmap.md).

## Поддержка документации

Изменение эндпоинта сопровождается обновлением DTO, описания OpenAPI, сценариев доступа и соответствующего Markdown-документа. После реализации нового метода его переносят из плана в список работающего API. Наличие разрешенного пути в `SecurityConfig` само по себе не означает, что метод существует.

