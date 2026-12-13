# Работающее API

[README](../README.md) · [Авторизация](authentication.md) · [План развития](roadmap.md)

Все ответы — JSON UTF-8. Бизнес-API использует `/api/v1`. Не указанные ниже операции проектов, PR, анализов и правил ещё не реализованы. Разрешённый путь Security сам по себе не создаёт обработчик.

## Маршруты

| Метод | Доступ и результат |
|---|---|
| `GET /api/v1/me` | Публичный; 200 с объектом `user` или `user: null` |
| `GET /api/v1/config` | Публичный; ограничения MVP и `llm`: `enabled` (LLM настроена на сервере), `provider`, `kind`, `model`, `consent_required` |
| `GET /api/v1/github/repositories` | Действующая сессия; репозитории с установленным GitHub App, к которым у пользователя есть доступ, и `install_url` |
| `GET /api/v1/projects?q=&page=&page_size=` | Действующая сессия; свои проекты, недавно проверенные сверху |
| `POST /api/v1/projects` | Сессия и CSRF; создание проекта, привязанного к репозиторию, 201 |
| `GET /api/v1/rules` | Действующая сессия; полный каталог правил и их фактическая доступность, без пагинации |
| `GET /api/v1/projects/{id}/pull-requests?q=` | Действующая сессия, свой проект; список открытых/draft PR, поиск, до 100 результатов |
| `GET /api/v1/projects/{id}/pull-requests/{number}/files` | Свой проект; все файлы PR, причины пропуска и изменённые строки |
| `GET /api/v1/projects/{id}/pull-requests/{number}/files/source?head_sha=&snapshot_id=&path=` | Свой проект, исходник и диапазоны строк из снимка PR |
| `GET /api/v1/projects/{id}/settings` | Действующая сессия, свой проект; настройки проверки (правила, исключения, LLM) |
| `PUT /api/v1/projects/{id}/settings` | Действующая сессия, свой проект, CSRF; полная замена JSON-профиля |
| `GET /api/v1/projects/{id}/check-settings` | Действующая сессия, свой проект; категории, выбор, настройки запуска, рекомендация |
| `PUT /api/v1/projects/{id}/check-settings` | Действующая сессия, свой проект, CSRF; сохранение выбора категорий |
| `POST /api/v1/analyses` | Сессия, CSRF, свой проект; запуск анализа PR, 202 и статус queued. [Контракт](analyses.md) |
| `POST /api/v1/analyses/{id}/cancel` | Сессия, CSRF, свой анализ; отмена queued/running |
| `GET /api/v1/analyses/{id}` | Статус, проект, PR и сводка своего анализа |
| `GET /api/v1/analyses/{id}/findings` | Фильтры, сортировка и страницы замечаний завершённого анализа |
| `GET /api/v1/findings/{id}` | Карточка замечания с контекстом проверенной версии файла |
| `POST /api/v1/findings/{id}/fix` | Сессия, CSRF, своё замечание; проверенное исправление от LLM. [Подробнее](llm.md#исправление-замечания) |
| `GET /api/v1/analyses/{id}/report.json` | Скачивание полного JSON завершённого анализа |
| `POST /api/v1/findings/{id}/feedback` | Сессия, CSRF, своё замечание; поставить или сменить отметку. [Подробнее](#отметки-и-подавления) |
| `DELETE /api/v1/findings/{id}/feedback` | Сессия, CSRF, своё замечание; снять отметку, 204 |
| `GET /api/v1/projects/{id}/suppressions` | Сессия, свой проект; подавления проекта |
| `DELETE /api/v1/suppressions/{id}` | Сессия, CSRF, подавление своего проекта; вернуть подавление, 204 |
| `GET /api/v1/quality/access` | Сессия; `allowed` — доступна ли пользователю страница «Качество правил» |
| `GET /api/v1/quality/rules?from=&to=` | Команда; статистика отметок по правилам. [Подробнее](#качество-правил) |
| `GET /api/v1/quality/rules/{rule_id}/trend?from=&to=` | Команда; динамика по неделям и версиям анализатора |
| `GET /api/v1/quality/feedback?type=&rule_id=&status=&from=&to=&page=&page_size=` | Команда; очередь разбора отметок |
| `GET /api/v1/quality/llm-threshold?from=&to=` | Команда; проверка порога уверенности LLM по отметкам |
| `PUT /api/v1/quality/feedback/{id}/review` | Команда, CSRF; решение по отметке |
| `DELETE /api/v1/quality/feedback/{id}/review` | Команда, CSRF; вернуть отметку в новые, 204 |
| `GET /api/v1/quality/export/rules.csv`, `GET /api/v1/quality/export/feedback.csv` | Команда; выгрузка в CSV |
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

Эти лимиты используются при предпросмотре: до 3000 файлов PR, размер проверяемого файла до 1 MiB включительно, первые 50 для отображения интерфейсом. Получение файлов и исходников реализовано; запуск анализа пока отсутствует.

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

## Каталог правил

`GET /api/v1/rules` требует действующую сессию. Возвращает все записи справочника из БД, отсортированные по `id` по возрастанию, без фильтрации и пагинации. После миграции V10 каталог содержит 30 правил: 28 `static` и два `llm` (SEC-003, REL-002). В категорию `Accessibility` входят шесть статических правил A11Y-001–006 для React. Пустой справочник — `200 {"items":[],"total":0}`. Ответ имеет `Cache-Control: no-store`.

Пример элемента (в полном ответе присутствуют все правила):

```json
{
  "id": "SEC-001",
  "title": "Секреты в коде и токены в браузерном хранилище",
  "category": "Security",
  "check_type": "static",
  "platforms": ["java", "ts_backend", "react", "angular"],
  "default_severity": "HIGH",
  "enabled_by_default": true,
  "available": false
}
```

Оболочка ответа: `{"items":[...],"total":30}`.

| Поле правила | Тип и смысл |
|---|---|
| `id` | Строковый идентификатор правила |
| `title` | Название из справочника |
| `category` | `Security`, `Reliability`, `Performance`, `Maintainability` |
| `check_type` | `static` или `llm` |
| `platforms` | Массив: `java`, `ts_backend`, `react`, `angular` |
| `default_severity` | `CRITICAL`, `HIGH`, `MEDIUM`, `LOW`, `INFO` |
| `enabled_by_default` | Булева настройка включения по умолчанию из БД |
| `available` | Булева фактическая готовность правила к выполнению |

`available: true` показывает готовность правила к выполнению. Статические правила из `ImplementedRules` входят в конвейер анализа PR: SEC-001, SEC-002, SEC-004–SEC-010 ([безопасность](security-analysis.md)), REL-001 и REL-003–REL-007 ([надёжность](reliability-analysis.md)), PERF-001–PERF-006 ([производительность](performance-analysis.md)), а также MNT-001 (цикломатическая сложность). Для SEC-003 и REL-002 `available: true` означает, что на сервере настроена LLM ([LLM-правила](llm.md#llm-правила-rel-002-и-sec-003)). API категорий отдельно показывает возможность выбора правила в настройках.

Ошибки используют общую оболочку `{"error":{"code":"…","message":"…","details":{}}}`:

- 401 `auth_required` — сессия отсутствует, недействительна, истекла или отозвана.
- 500 `internal_error` — не удалось получить каталог, в том числе при ошибке БД. Частичный каталог и внутренние SQL-сообщения не возвращаются.

Операция, DTO, cookie-аутентификация и ошибки описаны в `/v3/api-docs` и Swagger UI. `GET /rules/{rule_id}` пока не реализован.

## Выбор Pull Request

`GET /api/v1/projects/{id}/pull-requests` получает список из привязанного репозитория своего проекта. Параметр `q` — необязательный поиск по номеру (в том числе `#128`) или части названия без учёта регистра; максимум 200 символов. Чужой или отсутствующий проект — 404 до обращения к GitHub.

```json
{"items":[{"number":128,"title":"Оплата заказа картой","state":"draft","head_ref":"feature/card-payment","base_ref":"main","author":"ivanov","updated_at":"2026-10-22T08:40:00Z"}],"total":1}
```

Возвращаются только открытые и черновые PR, по updated_at по убыванию, до 100. `total` — число возвращённых элементов, а не общее число PR репозитория. Пустой список — 200 с items:[] и total:0. Ответ имеет Cache-Control:no-store. Поиск просматривает следующие страницы GitHub, поэтому не ограничен первыми 100 исходными PR; при исчерпании времени возвращается ошибка, а не неполный успешный результат.

409 `app_not_installed` — App отключён/приостановлен, репозиторий недоступен или пользователь потерял к нему доступ. 502 `github_unavailable` — ошибка/лимит/таймаут GitHub, некорректный ответ или не настроены ключи App. Неверный UUID или слишком длинный q — 422. [Подробности и настройка](pull-requests.md).

## Настройки проверки проекта

Предпросмотр файлов доступен через `GET /projects/{id}/pull-requests/{number}/files`:
метаданные PR, `head_sha`, `base_sha`, `snapshot_id`, сводка и `files[]` с `blob_sha`,
`changed_lines` и `changed_ranges`. Для получения исходника той же версии передайте
`head_sha`, `snapshot_id` и `path` в `GET /projects/{id}/pull-requests/{number}/files/source`.
Изменение PR во время предпросмотра — 409 `pull_request_changed`;
более 3000 файлов — 413 `pr_too_large`; закрытый/отсутствующий PR — 404
`pull_request_not_found`. [Полный контракт](pr-files.md).

## Профиль настроек проекта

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

`PUT /api/v1/projects/{id}/settings` принимает JSON-объект профиля и полностью заменяет старое содержимое: пропущенные поля удаляются. Ответ 200 содержит сохранённый профиль с `Cache-Control: no-store`. Требуются свой проект, сессия и CSRF. Вложенные значения общего профиля пока не валидируются; сохранённое `llm.enabled=true` не включает отсутствующий LLM-сервис.

Для выбора категорий используйте `GET/PUT /api/v1/projects/{id}/check-settings`. PUT принимает, например, `{"categories":["Security","Reliability"]}`. Ответ содержит `categories` со состояниями `enabled`/`partial`, правила, `settings.rules` для будущего анализа и обоснованную `recommendation`. Пустой выбор — 422, ошибка хранилища — 503 `storage_unavailable`. [Полный контракт и правила интеграции](check-settings.md).

## Отчёт анализа

Статус `GET /api/v1/analyses/{id}` читается из сохранённого анализа. Для шапки
используются `status`, `project` и `pull_request`. Для завершённого анализа
`summary` содержит `files_analyzed`, `files_skipped` (путь и причина),
`findings_total`, `by_severity`, `by_category` (подавленные не учитываются), `suppressed`
(`comment`, `feedback`), `fixes` (`confirmed`, `found_again`), `rules_disabled`,
`rules_not_run_llm`, `rules_not_implemented` и `duration_sec`. [Конвейер](analyses.md) записывает сводку в
`analyses.summary` и заголовок PR в `analyses.pr_title` (миграция V4).
Старые записи без заголовка отображаются как `PR #<номер>`.

`GET /api/v1/analyses/{id}/findings` принимает `severity` (повторяемый
параметр), `category`, `rule_id`, `file` (подстрока пути без учёта регистра),
`include_suppressed` (по умолчанию false), `include_low_confidence` (по умолчанию false: замечания с уверенностью ниже порога, то есть отклонённые LLM, скрыты), `sort=severity|file`, `page` и
`page_size`. Сортировка по умолчанию — от CRITICAL до INFO, затем по пути,
строке, колонке и ID. По умолчанию страница 1 и размер 50, допустимый размер 1–100.
Ответ содержит `items`, `total`, `page`, `page_size`. `total` считается по
фильтрам до разбивки на страницы. Порог уверенности берётся из сохранённого
`settings.llm.min_confidence`, по умолчанию 0.60.

Замечание MNT-001 содержит целочисленную `complexity` и `column_start` —
номер колонки имени метода или функции с 1. `line_start` указывает строку
имени, `line_end` — последнюю строку объявления. Эти поля видны в списке,
карточке и скачиваемом JSON. MNT-001 выдаёт статическую рекомендацию, значение
`suggested_fix` равно null.

`GET /api/v1/findings/{id}` добавляет к полям списка `code` с `start_line`
и `lines`. Нумерация с 1. Фрагмент включает строки замечания и до пяти
строк контекста с каждой стороны. Для доступа к коду конвейер сохраняет
UTF-8 исходник в общем каталоге `ANALYSIS_SOURCE_DIRECTORY`, записывает
относительный `analysis_files.storage_key`, размер в байтах и SHA-256
именно этой версии. API сверяет размер и SHA-256. После семи суток с
`finished_at` (для старых записей без него — с `created_at`), при удалении
или отсутствии проверенной копии `code` равен null, `snippet` сохраняется. Раз в час `AnalysisSourceCleanup` удаляет каталог
`<analysis_id>/` анализов, завершённых больше семи суток назад, и заполняет
`analyses.code_deleted_at`; замечания и отчёт остаются. Расписание задаёт
`autoreview.analysis.source-cleanup-cron`.

Выгрузка возвращает `Content-Disposition: attachment` с именем
`report-<проект>-pr<номер>-<дата>.json`. Дата соответствует созданию анализа
в UTC. JSON содержит `analysis` в том же формате, что статус, и `findings`
со всеми сохранёнными замечаниями, включая подавленные и замечания ниже
порога уверенности. Параметры экрана на выгрузку не влияют. Поля `code`
нет в списке и выгрузке.

Все маршруты требуют действующую сессию (401 `auth_required`) и возвращают
404 `not_found`, если ресурс отсутствует, просрочен по `analyses.expires_at`
или принадлежит другому пользователю. Список, карточка и выгрузка требуют
статус completed (иначе 409 `conflict`). Статус доступен на всех этапах.

## Отметки и подавления

Требования: вики «Требования к отметкам замечаний и подавлению» (#113). Реализация: `FeedbackService`,
`SuppressionService`, `FeedbackController`.

`POST /api/v1/findings/{id}/feedback` принимает `{"type": "false_positive" | "fixed", "comment": "..."}`.
Комментарий необязателен, обрезается по краям, пустая строка сохраняется как null, длина до 500 символов
(иначе 422 `validation_error` с `fields[0].path = "comment"`). Без `type` — 422, неизвестный тип — 400
`bad_request`. Повторный вызов меняет тип и комментарий существующей отметки: на замечание одна отметка.
Ответ 200 — отметка в формате поля `feedback` отчёта: `type`, `comment`, `updated_at`.

Отметка `false_positive` создаёт подавление проекта по правилу и отпечатку замечания и сохраняет в нём путь,
фрагмент, комментарий и автора. Если подавление с тем же отпечатком уже создано другой отметкой, новое не
создаётся. Смена отметки на `fixed` и `DELETE /api/v1/findings/{id}/feedback` удаляют подавление, созданное
этой отметкой. Текущий анализ не меняется: замечание остаётся видимым с меткой, подавление действует на
следующие анализы проекта. Для анализа без проекта подавление не создаётся.

`GET /api/v1/projects/{id}/suppressions` возвращает `items` и `total`, новые сверху. Элемент: `id`,
`rule_id`, `rule_title`, `category`, `file`, `snippet`, `comment`, `created_by` (`login`, `avatar_url`;
null, если автор удалён), `created_at`, `source` (`analysis_id`, `finding_id`, `pr_number` исходного
замечания; null, если анализ удалён по сроку хранения). `DELETE /api/v1/suppressions/{id}` удаляет
подавление; отметка на исходном замечании остаётся.

В элементах списка, карточке и JSON у подавленного замечания `suppression_reason`: `comment` (комментарий
`reviewer-ignore`) или `feedback` (отметка «Ложное срабатывание» в проекте); у неподавленного поля нет.
`found_again: true` — в прошлом анализе этого PR замечание с тем же отпечатком отмечено как исправленное.
В отметке `feedback.fix_status` — результат проверки «Исправлено» следующим анализом PR: `confirmed` или
`found_again`; поля нет, пока отметка не проверена или если это не `fixed`. Смена типа отметки сбрасывает
результат проверки. Сценарии: [конвейер](analyses.md).

Чужое, отсутствующее или просроченное замечание, проект или подавление — 404. Отметку можно поставить
только на замечание завершённого анализа, иначе 409. Изменяющие запросы требуют CSRF (403 без токена).
`FeedbackIntegrationTests` (PostgreSQL) проверяет эти сценарии на настоящих анализах PR.

## Качество правил

Требования: вики «Регламент разбора обратной связи» (#120). Реализация: `QualityService`, `QualityController`,
нативные запросы `FeedbackReviewRepository`.

**Доступ.** GitHub-логины команды задаёт `autoreview.quality.team-logins` (переменная `QUALITY_TEAM_LOGINS`,
через запятую, без учёта регистра). Пустой список закрывает страницу для всех. Не из команды — 404 на всех
маршрутах, кроме `GET /quality/access`, который отвечает `{"allowed": false}`: статистика и очередь содержат
фрагменты кода и комментарии всех пользователей.

**Период.** `from` и `to` — даты UTC (`YYYY-MM-DD`) включительно, по умолчанию последние 90 дней до сегодня.
`from` позже `to` или период длиннее 366 дней — 422. Учитываются только неистёкшие анализы: отметки хранятся
вместе с анализом 90 дней.

**`GET /quality/rules`** возвращает `from`, `to`, `totals` и `items` по всем правилам каталога. Поля строки:
`rule_id`, `title`, `category`, `findings` (неподавленные замечания за период), `false_positive`, `fixed`,
`false_positive_rate` = ложные / (ложные + исправленные), null без отметок; `llm` — отметки по решению модели:
`confirmed_and_fixed`, `rejected_and_false_positive`, `confirmed_but_false_positive`, `rejected_but_fixed`,
`no_answer`; `llm_agreement` — доля первых двух среди первых четырёх, null без таких отметок;
`unreviewed` — отметки «ложное» без решения.

Решение модели определяется так же, как в `LlmVerifier`: модель ответила — `verified=true`, при этом
подтвердила, если уверенность не ниже 0.6, и отклонила, если ниже; не ответила (недоступна, бюджет исчерпан,
ответ не прошёл проверку) — `verified=false` со служебной уверенностью 0.7; не проверялась — `verified=null`.
Отметки без ответа модели считаются в `no_answer` и не входят в согласие и расхождения.

**`GET /quality/rules/{rule_id}/trend`** — `by_week` (ключ — понедельник недели UTC) и `by_version` (ключ —
`versions.static` анализа): `key`, `findings`, `false_positive`, `fixed`, `false_positive_rate`. Неизвестное
правило — 404.

**`GET /quality/feedback`** — очередь, новые отметки сверху. `type`: `false_positive` (по умолчанию), `fixed`
или `all`; `status`: `new` (по умолчанию, без решения), `all` или решение; `rule_id`; `page` и `page_size`
(1–100, по умолчанию 50). Элемент: `id` отметки, `type`, `comment`, `created_at`, `updated_at`, `finding_id`,
`rule_id`, `severity`, `verified`, `confidence`, `file`, `line_start`, `snippet`, `analysis_id`, `repo`,
`pr_number`, `version`, `review` (`status`, `issue_url`, `reviewer`, `reviewed_at`; null для новой),
`llm_decision` — `confirmed`, `rejected`, `no_answer` или `not_checked`, `llm_confidence` — уверенность
модели, только если она ответила (иначе null).

**`PUT /quality/feedback/{id}/review`** принимает `{"status": "rule_bug" | "message" | "requirements" |
"user_wrong" | "duplicate", "issue_url": "https://github.com/..."}`; ссылка необязательна, только на GitHub,
до 300 символов. Повторный вызов меняет решение, сохраняются разобравший и время. `DELETE` возвращает отметку
в новые. Отметка истёкшего анализа — 404.

**`GET /quality/llm-threshold`** (#123) показывает, что сделал бы порог уверенности LLM с отмеченными
замечаниями, по которым модель ответила (`verified=true`). Отметки на замечаниях без ответа модели исключаются:
их уверенность 0.7 служебная; их число — в `no_answer`. Поля: `false_positive`, `fixed` (число учтённых отметок)
и `items` для порогов 0.50–0.90 с шагом 0.05: `threshold`, `current` (действующий порог 0.60),
`false_positive_hidden` — ложные с уверенностью ниже порога, которые пользователь бы не увидел,
`fixed_lost` — исправленные (настоящие) ниже порога, `false_positive_hidden_share`, `fixed_lost_share`. Отметки
на замечаниях ниже действующего порога редки: такие замечания скрыты в отчёте по умолчанию.

**CSV.** `rules.csv` — строки `GET /quality/rules`, `feedback.csv` — все отметки по фильтрам очереди
(по умолчанию `type=all`, `status=all`, до 10 000 строк). UTF-8 с BOM, разделитель запятая, строки CRLF.
Ячейка, начинающаяся с `=`, `+`, `-`, `@`, получает апостроф, чтобы таблица не выполнила комментарий
пользователя как формулу.

`FeedbackIntegrationTests` проверяет доступ, подсчёт, очередь, решение и выгрузку; `QualityServiceTests` —
экранирование CSV, долю и период.

## Авторизация бизнес-методов

Остальные бизнес-пути требуют действующей сессии: без неё GET возвращает 401 `auth_required`. Изменяющие браузерные запросы также требуют CSRF; отсутствующий CSRF может дать 403 до проверки входа. CORS разрешает только настроенный origin и методы GET, POST, PUT, PATCH, DELETE, OPTIONS.

Для будущего POST `/api/v1/github/webhook` подготовлено исключение сессии и CSRF. Обработчика пока нет: запрос доходит до маршрутизации и получает 404. При реализации обязательна проверка подписи GitHub.

## Health

```json
{"status":"unavailable","components":{"database":"up","queue":"not_configured","type_service":"not_configured"}}
```

БД проверяется JDBC. `HEALTH_QUEUE_URL=postgresql` проверяет доступность БД очереди; `redis://host:6379` — Redis PING/PONG. Redis с TLS/аутентификацией пока выдаёт `unsupported_configuration`. `TYPE_SERVICE_HEALTH_URL` — полный HTTP(S)-адрес health сервиса типов; требуется ответ 2xx. Пустые адреса означают `not_configured`. Только все компоненты `up` дают 200 `status: ok`, иначе 503. Диагностика не означает, что очередь/сервис типов уже реализованы в репозитории. Отдельный блок `llm` (`provider`, `status`: disabled, not_configured, configured, `model`) показывает настройку LLM и на 200/503 не влияет, см. [LLM-провайдер](llm.md#health).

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
| 404 | `pull_request_not_found` | PR отсутствует/закрыт или путь отсутствует в PR |
| 405 | `method_not_allowed` | Неподдерживаемый метод |
| 409 | `conflict` / `app_not_installed` | Конфликт состояния либо недоступна установка/репозиторий GitHub |
| 409 | `pull_request_changed` | Устарел head SHA или PR изменился во время загрузки файлов |
| 409 | `pull_request_snapshot_unavailable` | Снимок отсутствует либо не соответствует запросу |
| 413 | `pr_too_large` | В PR больше 3000 файлов |
| 415 | `unsupported_media_type` | Неподдерживаемый Content-Type |
| 422 | `validation_error` | Некорректные поля DTO или аргументы |
| 500 | `internal_error` | Внутренняя ошибка |
| 502 | `github_unavailable` | Ошибка, rate limit, таймаут или неверная настройка GitHub App |
| 503 | `storage_unavailable` | Недоступна БД/транзакция API `/projects/{id}/check-settings` |

Для Bean Validation `details.fields` содержит `path`, `code`, `message`. `pr_too_large`, `pull_request_not_found` и `pull_request_changed` уже используются предпросмотром; `no_supported_files` остаётся контрактом будущего запуска анализа. Health при 503 возвращает диагностическую сводку, а не оболочку бизнес-ошибки.
