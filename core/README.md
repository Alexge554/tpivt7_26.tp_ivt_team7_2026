# Core — backend авторевьюера кода

Backend проекта для анализа Java и TypeScript. Целевой MVP: только 22 статических правила без LLM, код из выбранного PR своего проекта, JSON-отчёт; гостевые запуски и загрузка файлов/ZIP не поддерживаются. Целевые функции — статические проверки, подтверждение замечаний через LLM, веб-интерфейс, CLI и GitHub App.

Стек: Java 21, Spring Boot 3.5.16, Maven Wrapper, PostgreSQL 16, JPA/Hibernate, Flyway, Spring Security OAuth2 Client. Версии зависимостей закреплены в [pom.xml](pom.xml).

## Текущее состояние

Реализованы:

- 13 JPA-сущностей и репозиториев, миграции Flyway V1–V4, каталог 24 правил и проверка схемы Hibernate. Проект привязан к неизменному репозиторию GitHub; веб-анализ требует проект, владельца и данные PR.
- Вход через GitHub, сессии в PostgreSQL, отзыв при выходе, cookie, CSRF и CORS.
- Публичные `/api/v1/me` (профиль внутри user, для гостя null), `/api/v1/config`, CSRF и диагностика зависимостей `/health`. Остальные бизнес-пути требуют входа; ошибки имеют общий JSON-формат.
- Получение и полная замена профиля проекта через `GET/PUT /api/v1/projects/{id}/settings`, хранение в JSONB и проверка владельца. Выбор категорий через `GET/PUT /api/v1/projects/{id}/check-settings`: состояния категорий, настройки для будущего запуска и рекомендация. [Контракт](docs/check-settings.md).
- Быстрые тесты и отдельный профиль проверок PostgreSQL.
- Каталог правил для вошедших пользователей: `GET /api/v1/rules`, все 24 правила без пагинации. Поле `available` равно `true` у 10 правил, которые выполняет анализ PR (SEC-001, SEC-004, SEC-005, SEC-009, REL-001, REL-003–REL-007). [Контракт](docs/api.md#каталог-правил).
- Список PR своего проекта: `GET /api/v1/projects/{id}/pull-requests?q=`. Открытые и draft PR, поиск по номеру и части названия, до 100 результатов по времени обновления. GitHub App использует installation token только для репозитория проекта. [Контракт и настройка](docs/pull-requests.md).

- Предпросмотр всех файлов открытого/draft PR, исходники по зафиксированному SHA и номера изменённых строк: `GET /api/v1/projects/{id}/pull-requests/{number}/files` и `/files/source`. Проверяются размер, права, Git-хэш исходника и стабильность PR. [Контракт и ограничения](docs/pr-files.md).
- [API отчёта](docs/api.md#отчёт-анализа) читает статус и сводку анализа, список и карточки замечаний, выгружает JSON сохранённого результата.

Пока в плане: запуск и отмена анализов, карточки отдельных правил, полный конвейер анализа, LLM-сервис, CLI, PR-бот и очистка данных ещё не реализованы. Их договорённости вынесены в [план развития](docs/roadmap.md).

Добавлены самостоятельные [методы анализа безопасности](docs/security-analysis.md): начальные лексические проверки SEC-001, SEC-004, SEC-005 и SEC-009 с единым форматом замечаний, позициями и тестами. Они выполняются при анализе PR; полный AST-анализ и остальные правила требуют дальнейшей реализации.

Добавлен [LLM-провайдер](docs/llm.md) (шаг 1 плана подключения LLM): интерфейс `LlmProvider`, DeepSeek и заглушка для тестов. По умолчанию LLM выключена (`LLM_PROVIDER=none`), анализ PR модель пока не вызывает.

Добавлены [методы анализа надёжности](docs/reliability-analysis.md): лексические проверки REL-001, REL-003–REL-007 в том же формате замечаний. Они выполняются при анализе PR вместе с проверками безопасности. REL-002 выполняется только с LLM после MVP. Ограничения проверок без информации о типах описаны в документе.

API категорий проверяет непустой выбор статических проверок. API общего профиля принимает произвольный JSON-объект без проверки вложенных параметров. Настройки доступны для передачи в будущий анализ; веб-интерфейс пока использует демонстрационные данные.

## Быстрый запуск

Команды выполняются из `core`. Нужны JDK 21, работающий PostgreSQL и параметры GitHub OAuth App.

1. Создайте роль и базу по [инструкции разработки](docs/development.md#подготовка-postgresql).
2. Для запуска через VS Code создайте `.env` из [.env.example](.env.example), заполните параметры и настройте [конфигурацию запуска](docs/development.md#запуск-через-vs-code).
3. Для терминала задайте переменные в текущем окне. Пример PowerShell:

```powershell
$env:SPRING_DATASOURCE_URL = 'jdbc:postgresql://localhost:5432/autoreview'
$env:SPRING_DATASOURCE_USERNAME = 'autoreview_app'
$env:SPRING_DATASOURCE_PASSWORD = 'replace_me'
$env:GITHUB_CLIENT_ID = 'replace_me'
$env:GITHUB_CLIENT_SECRET = 'replace_me'
$env:SESSION_COOKIE_SECURE = 'false'
$env:LOGIN_SUCCESS_URL = '/health'
.\mvnw.cmd spring-boot:run
```

Замените `replace_me` своими значениями. Сам по себе `.env` не задает переменные окружения для терминала. Для Git Bash/Linux/macOS и подробностей подключения см. [development.md](docs/development.md#запуск-из-терминала).

Для локальной GitHub OAuth App укажите callback `http://localhost:8080/login/oauth2/code/github`. Настройки frontend и сценарий входа описаны в [authentication.md](docs/authentication.md).

После успешного запуска:

- `http://localhost:8080/health` возвращает статусы БД, очереди и сервиса типов; 200 только при готовности всех, иначе 503. Для одного backend без настроенных остальных сервисов 503 ожидаем.
- Swagger UI: `http://localhost:8080/swagger-ui.html`.
- OpenAPI JSON: `http://localhost:8080/v3/api-docs`.

## Тесты

Быстрые проверки без БД и настоящих GitHub-ключей:

```powershell
.\mvnw.cmd test
```

Все проверки с отдельной PostgreSQL-базой:

```powershell
$env:TEST_DB_URL = 'jdbc:postgresql://localhost:5432/autoreview_test'
$env:TEST_DB_USERNAME = 'autoreview_test_app'
$env:TEST_DB_PASSWORD = 'replace_me'
.\mvnw.cmd test -Ppostgres-tests
```

Тестовую базу нужно создать заранее. При отсутствии `TEST_DB_*` параметры базы приложения не используются как запасной вариант. Подготовка базы, команды Bash и назначение проверок описаны в [development.md](docs/development.md#тесты).

## Документация

API выбора категорий и передачи настроек в анализ описано в
[check-settings.md](docs/check-settings.md): `GET/PUT /api/v1/projects/{id}/check-settings`.

| Документ | Что описывает |
|---|---|
| [Разработка](docs/development.md) | PostgreSQL, окружение, запуск, миграции, тесты и типовые проблемы |
| [Авторизация](docs/authentication.md) | OAuth, сессии, cookie, CSRF, CORS и примеры frontend |
| [Работающее API](docs/api.md) | Текущие маршруты, OpenAPI, DTO и обработка ошибок |
| [Выбор Pull Request](docs/pull-requests.md) | Список, поиск, GitHub App, ошибки и интеграция интерфейса |
| [Файлы Pull Request](docs/pr-files.md) | Предпросмотр, исходники по SHA, изменённые строки, лимиты и причины пропуска |
| [Модель данных](docs/database.md) | Назначение сущностей, связи, ограничения, особенности JPA и сроки хранения |
| [Архитектура](docs/architecture.md) | Ответственность слоев, поток запросов и принятые решения |
| [План развития](docs/roadmap.md) | Нереализованные функции, проектное API и открытые вопросы |

При изменении поведения обновляйте соответствующий документ вместе с кодом. Точные контракты MVC-операций сверяются с OpenAPI, ограничения БД — с миграциями. Результаты отдельных прогонов тестов сохраняйте в CI.

## Обновление до нового контракта

Java остаётся 21. Для новой базы миграции применяются автоматически; для существующей сначала прочитайте [инструкцию V2/V3](docs/migration-v2.md). V1 не изменяется. По умолчанию LLM отключена.

Для readiness задайте HEALTH_QUEUE_URL (postgresql либо redis://host:6379) и TYPE_SERVICE_HEALTH_URL (HTTP health сервиса типов). Без них health сообщает not_configured и 503; это не мешает запуску HTTP-приложения. Подробнее — [API](docs/api.md#health).

Уточнения противоречащих требований зафиксированы в [ADR](../docs/adr/001-current-mvp-contract.md). Полный сценарий проверки PR ещё не реализован; границы четырёх работающих лексических проверок описаны в [security-analysis.md](docs/security-analysis.md).
