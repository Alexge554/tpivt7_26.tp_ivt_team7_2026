# Core — backend авторевьюера кода

Backend проекта для анализа Java и TypeScript. Целевые функции — статические проверки, подтверждение замечаний через LLM, веб-интерфейс, CLI и GitHub App.

Стек: Java 21, Spring Boot, Maven Wrapper, PostgreSQL 16, JPA/Hibernate, Flyway, Spring Security OAuth2 Client. Версии зависимостей закреплены в [pom.xml](pom.xml).

## Текущее состояние

Реализованы:

- 13 JPA-сущностей и репозиториев, начальная миграция Flyway и проверка схемы Hibernate.
- Вход через GitHub, сессии в PostgreSQL, отзыв при выходе, cookie, CSRF и CORS.
- Профиль текущего пользователя, получение CSRF-токена и `GET /health`.
- Сервис сохранения и получения настроек проекта в JSONB с проверкой владельца, полной заменой настроек и PostgreSQL-тестами. Подробности — в [описании хранения настроек](docs/database.md#настройки-проверки-проекта).
- Быстрые тесты и отдельный профиль проверок PostgreSQL.

API проектов, анализов и правил, анализатор, LLM-сервис, CLI, GitHub App и очистка данных еще не реализованы. Их договоренности вынесены в [план развития](docs/roadmap.md).

Работа с настройками реализована на уровне сервиса, без HTTP-эндпоинтов. Проверка структуры и значений параметров JSON пока отложена.

## Быстрый запуск

Команды выполняются из `core`. Нужны JDK 21, работающий PostgreSQL и параметры GitHub OAuth App.

1. Создайте роль и базу по [инструкции разработки](docs/development.md#подготовка-postgresql).
2. Для запуска через VS Code создайте `.env` из [.env.example](.env.example), заполните параметры и настройте [конфигурацию запуска](docs/development.md#запуск-через-vs-code).
3. Для терминала задайте переменные в текущем окне. Пример PowerShell:

```powershell
$env:DB_URL = 'jdbc:postgresql://localhost:5432/autoreview'
$env:DB_USERNAME = 'autoreview_app'
$env:DB_PASSWORD = 'replace_me'
$env:GITHUB_CLIENT_ID = 'replace_me'
$env:GITHUB_CLIENT_SECRET = 'replace_me'
$env:SESSION_COOKIE_SECURE = 'false'
$env:LOGIN_SUCCESS_URL = '/health'
.\mvnw.cmd spring-boot:run
```

Замените `replace_me` своими значениями. Сам по себе `.env` не задает переменные окружения для терминала. Для Git Bash/Linux/macOS и подробностей подключения см. [development.md](docs/development.md#запуск-из-терминала).

Для локальной GitHub OAuth App укажите callback `http://localhost:8080/login/oauth2/code/github`. Настройки frontend и сценарий входа описаны в [authentication.md](docs/authentication.md).

После успешного запуска:

- `http://localhost:8080/health` возвращает `{"status":"ok"}`; проверку зависимостей этот метод пока не выполняет.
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

| Документ | Что описывает |
|---|---|
| [Разработка](docs/development.md) | PostgreSQL, окружение, запуск, миграции, тесты и типовые проблемы |
| [Авторизация](docs/authentication.md) | OAuth, сессии, cookie, CSRF, CORS и примеры frontend |
| [Работающее API](docs/api.md) | Текущие маршруты, OpenAPI, DTO и обработка ошибок |
| [Модель данных](docs/database.md) | Назначение сущностей, связи, ограничения, особенности JPA и сроки хранения |
| [Архитектура](docs/architecture.md) | Ответственность слоев, поток запросов и принятые решения |
| [План развития](docs/roadmap.md) | Нереализованные функции, проектное API и открытые вопросы |

При изменении поведения обновляйте соответствующий документ вместе с кодом. Точные контракты MVC-операций сверяются с OpenAPI, ограничения БД — с миграциями. Результаты отдельных прогонов тестов сохраняйте в CI.
