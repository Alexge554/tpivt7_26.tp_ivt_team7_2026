# Работающее API

[README](../README.md) · [Авторизация](authentication.md) · [План развития](roadmap.md)

Все ответы — JSON UTF-8. Бизнес-API использует `/api/v1`. Не указанные ниже операции проектов, PR, анализов и правил ещё не реализованы. Разрешённый путь Security сам по себе не создаёт обработчик.

## Маршруты

| Метод | Доступ и результат |
|---|---|
| `GET /api/v1/me` | Публичный; 200 с объектом `user` или `user: null` |
| `GET /api/v1/config` | Публичный; ограничения MVP и `llm.enabled: false` |
| `GET /api/v1/github/repositories` | Действующая сессия; репозитории с установленным GitHub App, к которым у пользователя есть доступ, и `install_url` |
| `GET /api/v1/projects?q=&page=&page_size=` | Действующая сессия; свои проекты, недавно проверенные сверху |
| `POST /api/v1/projects` | Сессия и CSRF; создание проекта, привязанного к репозиторию, 201 |
| `GET /api/v1/projects/{id}/pull-requests?q=` | Действующая сессия, свой проект; список открытых/draft PR, поиск, до 100 результатов |
| `GET /api/v1/projects/{id}/settings` | Действующая сессия, свой проект; настройки проверки (правила, исключения, LLM) |
| `GET /api/v1/auth/csrf` | Публичный; CSRF-токен и имя заголовка |
| `POST /api/v1/auth/logout` | Корректный CSRF; отзыв текущей сессии, очистка cookie, 204 |
| `GET /oauth2/authorization/github` | Начало OAuth; необязательный внутренний `next` |
| `GET /login/oauth2/code/github` | OAuth callback |
| `GET /login` | Страница входа Spring Security |
| `GET /health` | Публичный; 200 при готовности зависимостей, иначе 503 |

OpenAPI: `/v3/api-docs`; Swagger UI: `/swagger-ui.html`. Старый `/api/v1/auth/me` заменён на `/api/v1/me`.

## Профиль и конфигурация

```json
{"user":{"id":"3fbe8a41-5267-4d26-9afd-095efc376e70","login":"developer","name":null,"avatar_url":null}}
```

Для гостя, некорректной, истёкшей или отозванной сессии: `200 {"user":null}`. Токены и их хэши в профиль не включаются. `/me` и `/auth/csrf` возвращают `Cache-Control: no-store`.

```json
{"llm":{"enabled":false},"limits":{"files":3000,"file_mb":1,"preview_files":50}}
```

Это целевые лимиты приёма файлов PR. Список PR уже реализован; получение файлов и анализ пока не реализованы.

## Проекты и доступные репозитории

[Подробности, правила доступа и проверки](projects.md).

`GET /api/v1/github/repositories` — репозитории для списка «Репозиторий GitHub» в форме нового проекта:

```json
{"items":[{"full_name":"acme/shop-backend","private":true}],"install_url":"https://github.com/apps/<app>/installations/new"}
```

`GET /api/v1/projects` — свои проекты; `q` — подстрока названия без учёта регистра (до 100 символов), `page` с 1, `page_size` 1–100 (по умолчанию 50):

```json
{"items":[{"id":"c1d2e3f4-0000-4000-8000-000000000001","name":"shop-backend","repo_full_name":"acme/shop-backend","last_analysis_at":"2026-10-05T14:31:00Z","created_at":"2026-10-01T09:00:00Z"}],"total":1,"page":1,"page_size":50}
```

`POST /api/v1/projects` с телом `{"name":"shop-backend","repo_full_name":"acme/shop-backend"}` → 201, заголовок `Location: /api/v1/projects/{id}` и проект в формате элемента списка. Ошибки: 422 `validation_error` (пустое или длиннее 100 символов название, некорректное имя репозитория; `details.fields[].path` — `name` / `repo_full_name`), 409 `conflict` (название уже есть у пользователя, без учёта регистра), 409 `app_not_installed` (нет App, App приостановлен или нет доступа к репозиторию), 502 `github_unavailable`, 403 без CSRF.

## Выбор Pull Request

`GET /api/v1/projects/{id}/pull-requests` получает список из привязанного репозитория своего проекта. Параметр `q` — необязательный поиск по номеру (в том числе `#128`) или части названия без учёта регистра; максимум 200 символов. Чужой или отсутствующий проект — 404 до обращения к GitHub.

```json
{"items":[{"number":128,"title":"Оплата заказа картой","state":"draft","head_ref":"feature/card-payment","base_ref":"main","author":"ivanov","updated_at":"2026-10-22T08:40:00Z"}],"total":1}
```

Возвращаются только открытые и черновые PR, по updated_at по убыванию, до 100. `total` — число возвращённых элементов, а не общее число PR репозитория. Пустой список — 200 с items:[] и total:0. Ответ имеет Cache-Control:no-store. Поиск просматривает следующие страницы GitHub, поэтому не ограничен первыми 100 исходными PR; при исчерпании времени возвращается ошибка, а не неполный успешный результат.

409 `app_not_installed` — App отключён/приостановлен, репозиторий недоступен или пользователь потерял к нему доступ. 502 `github_unavailable` — ошибка/лимит/таймаут GitHub, некорректный ответ или не настроены ключи App. Неверный UUID или слишком длинный q — 422. [Подробности и настройка](pull-requests.md).

## Настройки проверки проекта

`GET /api/v1/projects/{id}/settings` возвращает сохранённый профиль настроек проверок своего проекта. Чужой или отсутствующий проект — 404 `not_found`. Неверный формат UUID — 422 `validation_error`. Без активной сессии — 401 `auth_required`.

```json
{
  "rules": {
    "SEC-005": { "enabled": false }
  },
  "exclude": [ "legacy/**" ],
  "default_exclude": true,
  "llm": {
    "enabled": false,
    "min_confidence": 0.6,
    "max_requests": 200
  },
  "fail_on": "high"
}
```

Ответ сопровождается заголовком `Cache-Control: no-store`. Если проект новый и настройки не сохранялись, возвращается `{}` (пустой JSON-объект). При анализе пустые настройки означают запуск всех доступных статических правил по умолчанию.

## Доступ

Остальные бизнес-пути требуют действующей сессии: без неё GET возвращает 401 `auth_required`. Изменяющие браузерные запросы также требуют CSRF; отсутствующий CSRF может дать 403 до проверки входа. CORS разрешает только настроенный origin и методы GET, POST, PUT, PATCH, DELETE, OPTIONS.

Для будущего POST `/api/v1/github/webhook` подготовлено исключение сессии и CSRF. Обработчика пока нет: запрос доходит до маршрутизации и получает 404. При реализации обязательна проверка подписи GitHub.

## Health

```json
{"status":"unavailable","components":{"database":"up","queue":"not_configured","type_service":"not_configured"}}
```

БД проверяется JDBC. `HEALTH_QUEUE_URL=postgresql` проверяет доступность БД очереди; `redis://host:6379` — Redis PING/PONG. Redis с TLS/аутентификацией пока выдаёт `unsupported_configuration`. `TYPE_SERVICE_HEALTH_URL` — полный HTTP(S)-адрес health сервиса типов; требуется ответ 2xx. Пустые адреса означают `not_configured`. Только все компоненты `up` дают 200 `status: ok`, иначе 503. Диагностика не означает, что очередь/сервис типов уже реализованы в репозитории.

## Ошибки

```json
{"error":{"code":"not_found","message":"Объект не найден","details":{}}}
```

Security, CORS, MVC и служебный `/error` используют эту оболочку. Системные исключения и внутренние SQL-сообщения клиенту не передаются.

| HTTP | Код | Причина |
|---|---|---|
| 400 | `bad_request` | Повреждённое тело JSON |
| 401 | `auth_required` | Нет сессии для защищённого метода |
| 403 | `forbidden` | CSRF, CORS или отказ доступа |
| 404 | `not_found` | Нет ресурса/маршрута или чужой проект |
| 405 | `method_not_allowed` | Неподдерживаемый метод |
| 409 | `conflict` / `app_not_installed` | Конфликт состояния либо недоступна установка/репозиторий GitHub |
| 415 | `unsupported_media_type` | Неподдерживаемый Content-Type |
| 422 | `validation_error` | Некорректные поля DTO или аргументы |
| 500 | `internal_error` | Внутренняя ошибка |
| 502 | `github_unavailable` | Ошибка, rate limit, таймаут или неверная настройка GitHub App |

Для Bean Validation `details.fields` содержит `path`, `code`, `message`. Специализированные коды будущего анализа (`pr_too_large`, `pull_request_not_found` и другие) ещё не реализованы. Health при 503 возвращает диагностическую сводку, а не оболочку бизнес-ошибки.
