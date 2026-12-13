# Запуск и отмена анализа

[README](../README.md) · [API](api.md) · [Выбор PR](pull-requests.md) · [Настройки проверки](check-settings.md)

## POST /api/v1/analyses

Требуются сессия и CSRF. Тело:

```json
{"project_id":"c1d2e3f4-0000-4000-8000-000000000001","pull_request_number":128,"settings":{"rules":{"SEC-005":{"enabled":false}}}}
```

- `project_id` — UUID своего проекта, обязателен.
- `pull_request_number` — целое число больше 0, обязателен.
- `settings` — необязательный объект с ключами `rules` и `llm`.
  - `rules`: `{"<RULE-ID>":{"enabled":true|false}}`. Подходит `settings` из ответа `GET/PUT /projects/{id}/check-settings`. Пустые или отсутствующие настройки включают все статические правила каталога. Неизвестное правило, другой ключ и выключение всех статических правил дают 422.
  - `llm`: `{"enabled":true,"consent":true,"min_confidence":0.6}`, все поля необязательны, по умолчанию LLM выключена. `enabled: true` включает подтверждение замечаний моделью и LLM-правила (SEC-003, REL-002). Если LLM на сервере не настроена — 422 `llm_unavailable` (`settings.llm.enabled`); для облачного провайдера без `consent: true` — 422 `consent_required` (`settings.llm.consent`). `min_confidence` (0–1) — порог показа замечаний в отчёте. LLM-правило с `enabled: true` при выключенной LLM — 422 `llm_unavailable`. Доступность LLM и необходимость согласия — в `GET /api/v1/config` (`llm.enabled`, `llm.consent_required`).

Порядок обработки:

1. Проверка тела. Ошибки полей — 422 `validation_error`, пути в `details.fields[].path`: `project_id`, `pull_request_number`, `settings.rules.SEC-005.enabled` и т.д. Повреждённый JSON — 400.
2. Проект ищется среди своих, чужой или несуществующий — 404 `not_found`. GitHub при этом не вызывается.
3. PR заново читается из GitHub вне транзакции БД: проверяются установка App и доступ пользователя по [единому правилу](projects.md#правило-доступа-к-репозиторию), PR открыт или draft, не больше 3000 файлов. Фиксируются head SHA и список файлов с причинами пропуска.
4. Нет ни одного проверяемого файла (.java, .ts, .tsx до 1 МБ) — 422 `no_supported_files`.
5. Создаётся анализ `queued` (`source: web`) со снимком настроек, номером, заголовком и head SHA PR. У проекта обновляется `last_analysis_at`. Анализ ставится в очередь воркера.

Ответ — 202, `Location: /api/v1/analyses/{id}`, `Cache-Control: no-store`, тело в формате `GET /api/v1/analyses/{id}` (`id`, `status: "queued"`, `pull_request`, `progress.files_total` и т.д.). Дальше интерфейс опрашивает статус.

| HTTP / код | Причина |
|---|---|
| 400 bad_request | Повреждённый JSON |
| 401 auth_required | Нет сессии |
| 403 forbidden | Нет или неверный CSRF |
| 404 not_found | Проект не найден или чужой |
| 404 pull_request_not_found | PR не найден или закрыт |
| 409 app_not_installed | App не установлен или приостановлен, нет доступа к репозиторию |
| 409 pull_request_changed | PR изменился во время чтения файлов |
| 413 pr_too_large | В PR больше 3000 файлов |
| 422 validation_error | Ошибки полей, `details.fields` |
| 422 no_supported_files | Нет проверяемых файлов |
| 502 github_unavailable | Сбой, лимит запросов или таймаут GitHub |

## Выполнение

Воркер работает в фоне, число потоков задаёт `ANALYSIS_WORKERS` (по умолчанию 2). Очередь хранится в памяти процесса. При старте сервера все анализы в статусах `queued` и `running` переводятся в `failed` с кодом `analysis_interrupted`.

1. `queued` → `running`, этап `rules`, `started_at`.
2. Для каждого проверяемого файла PR исходник читается из GitHub по закреплённому head SHA, доступ проверяется при каждом чтении. Если снимок предпросмотра вытеснен из кеша, PR читается заново. При другом head SHA анализ завершается ошибкой `pull_request_changed`.
3. Исходник сохраняется в `ANALYSIS_SOURCE_DIRECTORY` по ключу `<analysis_id>/<sha256>`. В `analysis_files` записываются путь, платформа, размер, SHA-256 и ключ. Без настроенного каталога исходник не хранится, и карточка замечания показывается без кода.
4. Включённые реализованные правила из `ImplementedRules` проверяют файл. В их число входят SEC-001, SEC-002, SEC-004–SEC-010 ([безопасность](security-analysis.md)), REL-001 и REL-003–REL-007 ([надёжность](reliability-analysis.md)), PERF-001–PERF-006 ([производительность](performance-analysis.md)), а также MNT-001 (цикломатическая сложность). Замечания учитываются в `summary` (`by_severity`, `by_category`) и записываются в `findings`. Для MNT-001 колонка имени метода или функции позволяет сохранить отдельное замечание для каждого объявления на одной строке. Отпечаток `fingerprint` — SHA-256 от правила, пути и фрагмента без учёта номера строки. Перед сохранением замечания сверяются с подавлениями проекта (FR-61): совпавшее по правилу и отпечатку замечание сохраняется с `suppressed=true` и `suppression_reason=feedback`; у подавленных комментарием `reviewer-ignore` причина `comment`. Подавленные замечания не отправляются LLM и не входят в `findings_total`, `by_severity`, `by_category`. Непроверенные отметки «Исправлено» из прошлых завершённых анализов того же проекта и PR сверяются по отпечатку: если замечание найдено снова, оно сохраняется с `found_again=true`, а отметка получает `fix_status=found_again`; если файл проверен, правило выполнено и замечания нет — `fix_status=confirmed`. Отметка для непроверенного файла или выключенного правила ждёт следующего анализа ([требования](https://github.com/Alexge554/tpivt7_26.tp_ivt_team7_2026/wiki/Требования-к-отметкам-замечаний-и-подавлению)).
5. После каждого файла увеличивается `files_done`. Между файлами проверяется отмена.
6. `running` → `completed`, этап `report`, `finished_at` и сводка.

Сводка (`summary`): `files_analyzed`, `files_skipped` (`file` и `reason` из предпросмотра PR), `findings_total`, `by_severity`, `by_category` (без подавленных), `suppressed` (`comment`, `feedback`), `fixes` (`confirmed`, `found_again`), `rules_disabled` (выключены пользователем), `rules_not_run_llm`, `rules_not_implemented` (включены, но реализации проверки пока нет), `llm` (`{"enabled":false}` или результат подтверждения: `available`, `checked`, `confirmed`, `rejected`, `unverified`, `requests`, `cache_hits`, `errors`), `duration_sec` добавляет API статуса. Подробнее о подтверждении — [LLM](llm.md#подтверждение-замечаний).

Ошибки GitHub завершают анализ статусом `failed` с кодом и сообщением ошибки (`app_not_installed`, `github_unavailable`, `pull_request_changed` и т.д.). Прочие сбои дают `internal_error` без внутренних подробностей.

### Пороги MNT-001

Серверные свойства `autoreview.rules.mnt-001.low-threshold` и `autoreview.rules.mnt-001.medium-threshold` по умолчанию равны 10 и 15. Правило срабатывает при превышении порога. `autoreview.rules.mnt-001.react-component-bonus` задаёт надбавку к обоим порогам для функциональных компонентов React. По умолчанию она равна 5. В настройках проекта правило можно включить или выключить.

### Доступность React

Правила A11Y-001–006 проверяют текстовые альтернативы, управление с клавиатуры,
подписи полей, доступные имена кнопок и ссылок, ссылки без адреса и порядок фокуса.
Воркер читает весь React-файл `.tsx`, чтобы видеть подписи и содержимое JSX,
и сохраняет замечания, чей диапазон пересекается с добавленными строками PR.
Пропускаются тесты, фикстуры и файлы Storybook. Поддерживается
`reviewer-ignore: A11Y-00X причина` на строке тега или строкой выше.
Правила можно выключать отдельно или группой через настройки. Категория
`Accessibility`, файл, строки и колонка передаются в API отчёта и JSON.
[Спецификация](https://github.com/Alexge554/tpivt7_26.tp_ivt_team7_2026/wiki/Требования-к-правилам-доступности-A11Y)

## POST /api/v1/analyses/{id}/cancel

Требуются сессия и CSRF. Анализ в статусе `queued` или `running` переводится в `cancelled`, воркер останавливается перед следующим файлом и больше ничего не записывает. Итоговые статусы `completed`, `failed` и `cancelled` не меняются: повторная отмена возвращает текущий статус. Ответ 200 в формате статуса. Чужой, несуществующий или просроченный анализ — 404 `not_found`.

Переходы статусов выполняются под блокировкой строки анализа (`SELECT … FOR UPDATE`) и только из допустимого статуса, поэтому одновременные отмена и завершение не перезаписывают друг друга.
