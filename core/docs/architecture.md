# Архитектура backend

[README](../README.md) · [Данные](database.md) · [План](roadmap.md)

`core` — один Spring Boot backend на Java 21. Java сохраняется по указанию владельца; Spring Boot — 3.5.16. Используются Spring MVC, Security OAuth2 Client, JPA/Hibernate, PostgreSQL 16, Flyway, Bean Validation, Lombok, Jackson 2 и springdoc 2.10.0.

## Реализованные слои

| Пакет | Ответственность |
|---|---|
| `controller` | Профиль, каталог правил, список PR, JSON-настройки проекта, выбор категорий, конфигурация, CSRF, health, ошибки |
| `dto.auth` | Публичный профиль внутри MeResponse, CSRF и внутренние данные OAuth/сессии |
| `dto.github` | Ответ списка PR: items/total, номер, название, ветки, автор, дата |
| `dto.rules` | Полный каталог items/total, метаданные правил и отдельные признаки включения по умолчанию и доступности |
| `github` | JWT GitHub App, installation token, ограниченный HTTP-клиент GitHub и ошибки интеграции |
| `security` | Проверка cookie/БД, OAuth, безопасный возврат next, logout, CSRF, CORS |
| `service` | Пользователи, сессии, каталог правил, доступ к проекту, получение списка PR, настройки проекта, диагностика зависимостей |
| `repository` | Запросы JPA и атомарные SQL-операции |
| `entity`, `entity.enums` | 13 сущностей и типы хранения; CheckTypeConverter переводит STATIC в строку static |

```mermaid
flowchart LR
    Browser[Браузер с cookie] --> Filter[SessionAuthenticationFilter]
    Filter --> Sessions[UserSessionService]
    Sessions --> DB[(PostgreSQL)]
    Filter --> Principal[SessionPrincipal]
    Principal --> Controller[AuthController]
    Controller --> Profile[UserProfileService]
    Profile --> DB
    Controller --> DTO[MeResponse]
```

Без сессии публичный `/me` возвращает user:null. Для остальных бизнес-путей требуется вход. OAuth использует временную HttpSession, но SecurityContext не сохраняется как альтернативная аутентификация. Изменяющие браузерные запросы защищены CSRF; конфигурация будущего вебхука — отдельное исключение.

Flyway последовательно применяет V1, V2 и V3; Hibernate проверяет схему через validate. Прикладные транзакции находятся в сервисах. `ProjectSettingsController` предоставляет GET/PUT общего JSON-профиля; сервис заменяет JSONB через dirty checking, без валидации вложенных параметров. `CheckSettingsController` предоставляет GET/PUT выбора категорий через `CheckSettingsService`: проверка владельца, чтение каталога, замена переопределений правил и формирование ответа происходят в одной транзакции. Остальные поля профиля сохраняются. API возвращает `settings.rules` для будущего запуска; сам анализ не создаётся.

## Целевой конвейер MVP

Каталог правил: RuleController → RuleCatalogueService → RuleRepository. В короткой read-only транзакции читаются все правила по `id` и преобразуются в DTO. `available` вычисляется по `ImplementedRules`: true только у правил, которые выполняет конвейер анализа PR (SEC-001, SEC-004, SEC-005, SEC-009 через SecurityAnalysisService и REL-001, REL-003–REL-007 через ReliabilityAnalysisService, PERF-001–PERF-006 через PerformanceAnalyzer). Метаданные из БД и `enabled_by_default` не используются как доказательство готовности к запуску; при подключении новых исполнителей их правила добавляются в `ImplementedRules`. SEC-003 и REL-002 недоступны в MVP.

Список PR уже работает: ProjectPullRequestController → ProjectPullRequestService → ProjectAccessService (чтение своего проекта в короткой транзакции) → GithubPullRequestClient. Сетевые запросы начинаются после завершения транзакции. GitHub App выдаёт installation token для одного репозитория с read-правами; приватный репозиторий дополнительно требует права пользователя с совпадающим GitHub ID. Поиск выполняется по страницам открытых PR, ответ ограничен 100 совпадениями и общим временем 30 секунд. [Настройка](pull-requests.md).

Получение файлов реализовано цепочкой ProjectPullRequestController → ProjectPullRequestService → ProjectAccessService → GithubPullRequestClient → GithubPrSnapshot. Snapshot фиксирует head/base SHA, читает страницы файлов и дерево Git, фильтрует пути и размеры, получает платформу из ближайшего package.json. ChangedLines валидирует unified diff и возвращает добавленные строки новой версии. Исходники читаются по blob SHA с проверкой Git-хэша и UTF-8. Сетевые операции выполняются вне транзакции БД и ограничены общим deadline. [Контракт](pr-files.md).

Ещё предстоит реализовать сохранение снимка при запуске анализа, tree-sitter, карту репозитория, полный набор статических правил, постобработку и JSON-отчёт. Запуск через API будет асинхронным. Замечания должны выдаваться только на изменённых строках, хотя файл разбирается целиком.

Очередь и воркер анализа пока отсутствуют; `type-service` содержит только README, реализации сервиса типов нет. Реализованный health проверяет зависимости по явной конфигурации и возвращает 503, если обязательные компоненты не настроены. Он не создаёт очередь и не запускает сервис типов.

После MVP добавятся LLMProvider, SEC-003/REL-002, подтверждение замечаний, проверенные исправления, профиль проекта и PR-бот с вебхуками GitHub App. Аутентификация App и чтение списка PR уже реализованы. Вызовов LLM в текущем приложении нет.

Решения по спорным местам новых документов зафиксированы в [ADR](../../docs/adr/001-current-mvp-contract.md). Наличие таблицы, индекса или записи каталога не означает готовность бизнес-функции.
