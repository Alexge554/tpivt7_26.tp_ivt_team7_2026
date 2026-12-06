# LLM-провайдер

[README](../README.md) · [План подключения LLM на вики](https://github.com/Alexge554/tpivt7_26.tp_ivt_team7_2026/wiki/План-подключения-LLM)

Шаг 1 плана (#62): единый интерфейс провайдера (FR-26), DeepSeek, заглушка для тестов и CI. Шаг 2 (#63): промпты, маскировка секретов, ограничение контекста и проверка ответа. Шаг 3 (#64): кэш ответов, бюджет запросов и учёт в анализе. Шаг 4 (#65): подтверждение замечаний в анализе PR. Шаг 5 (#66): включение LLM при запуске и согласие пользователя. Шаг 6 (#68): LLM-правила REL-002 и SEC-003. Без настройки LLM выключена, и приложение работает как MVP (FR-30).

## Настройка

| Переменная | По умолчанию | Значение |
|---|---|---|
| `LLM_PROVIDER` | `none` | `none` — выключена; `stub` — заглушка с фиксированным ответом `{"stub":true}`; `deepseek` — DeepSeek API |
| `LLM_MODEL` | `deepseek-flash` | Модель провайдера |
| `LLM_API_KEY` | пусто | Ключ API. Хранится только в `.env` и секретах сервера, в репозиторий не попадает |
| `LLM_BASE_URL` | `https://api.deepseek.com` | Адрес API в формате OpenAI. Только HTTPS; HTTP разрешён для `127.0.0.1` в тестах |
| `LLM_MAX_REQUESTS` | `200` | Бюджет запросов к модели на один анализ (NFR-14) |

Таймаут запроса 30 с, до 2 повторов, пауза 1 с и дальше удваивается (`autoreview.llm.*` в `application.properties`). Если выбран `deepseek`, а ключ не задан, приложение запускается, LLM считается ненастроенной, в лог пишется предупреждение.

## Интерфейс

```java
LlmResponse response = llmProvider.complete(new LlmRequest(systemPrompt, userPrompt));
JsonNode answer = response.json();      // всегда JSON-объект
String model = response.model();        // версия модели из ответа провайдера
```

`LlmProvider`: `name()` (none, stub, deepseek), `model()`, `kind()` (cloud, local или null — для `analyses.llm_provider_kind`), `available()`, `complete()`, `status()` для `/health`.

## DeepSeek

`POST {LLM_BASE_URL}/chat/completions` с параметрами:

- `thinking: {"type": "disabled"}` и `temperature: 0`: в режиме thinking DeepSeek игнорирует temperature, а ТЗ требует 0 (NFR-10);
- `response_format: {"type": "json_object"}`; если в промпте нет слова json, в системное сообщение добавляется «Отвечай только JSON-объектом» (требование режима JSON у DeepSeek);
- `max_tokens` из запроса или 1024 по умолчанию, `stream: false`.

Повторы: сетевая ошибка, таймаут, 429, 5xx, а также пустой, обрезанный (`finish_reason: length`) или невалидный JSON и ответ не в виде объекта (FR-23). Без повторов: 400, 404, 422 (`llm_request_rejected`), 401 и 403 (`llm_auth_failed`), 402 (`llm_insufficient_balance`). После всех повторов: `llm_unavailable` или `llm_invalid_response`. Ключ, промпт и текст ответа не попадают в сообщения исключений и логи.

## Промпты

Промпты лежат в ресурсах `core/src/main/resources/prompts/` с номером версии в имени файла (NFR-11):

| Файл | Назначение |
|---|---|
| `_common/system.v1.md` | Общие инструкции: роль, недоверенные данные, маскированные секреты, цитаты, только JSON |
| `_schemas/verify.v1.json` | JSON-схема ответа для подтверждения: `verdict` (problem, not_problem), `confidence` 0–1, `quote`, `reason` |
| `SEC-002/verify.v1.md`, `SEC-004/verify.v1.md`, `REL-004/verify.v1.md` | Задача подтверждения для первых правил шага 4 |

`PromptCatalog` берёт для правила и назначения (verify, llm_rule, explain, fix) наибольшую версию файла. Метка версии `SEC-002/verify.v1+schema.v1` пойдёт в метаданные анализа и ключ кэша. Чтобы изменить промпт, добавьте файл со следующим номером, старый не правьте: так результаты прошлых анализов остаются воспроизводимыми.

`PromptBuilder` собирает запрос в порядке NFR-12: системные инструкции → правило (название и описание из каталога) → задача из промпта → сообщение анализатора → сигнатуры других методов файла → код → схема ответа. Код и сигнатуры стоят между маркерами `<<<UNTRUSTED_CODE_<хэш>>>` и `<<<END_UNTRUSTED_CODE_<хэш>>>`, где хэш — первые 12 символов SHA-256 отправленного кода. Подделать закрывающий маркер в коде нельзя, не зная хэша кода, который его содержит (FR-28).

**Маскировка (NFR-22).** `SecretMasker` до отправки заменяет закрытые ключи, ключи AWS, GitHub, Stripe, Slack, Google, `sk-…`, JWT и строковые значения переменных с «секретными» именами (password, secret, token, apiKey…) на `***тип, первые 4 символа…, длина***`. Число строк не меняется, номера строк сохраняются.

**Контекст (NFR-13).** Запрос целиком не больше 6000 токенов (оценка: 1 токен ≈ 3 символа). `CodeContext` берёт наименьший охватывающий метод с аннотациями над ним; если метод не помещается, берутся строки вокруг замечания с пометкой в промпте. На оставшийся бюджет добавляются сигнатуры других методов файла.

**Проверка ответа.** `LlmGateway.ask()` проверяет ответ по JSON-схеме (поддерживаются type, required, properties, additionalProperties, enum, minimum, maximum, minLength, maxLength, items, maxItems) и цитаты: `quote` и `evidence` должны дословно найтись в коде, который видела модель (пробелы и отступы не учитываются, FR-24). Ответ, не прошедший проверку, запрашивается повторно до 2 раз (FR-23), затем `llm_invalid_response`.

## Кэш, бюджет и учёт в анализе

`LlmService.open()` открывает `LlmSession` на один анализ. `session.ask(prompt, purpose)`:

1. Ищет ответ в `llm_cache` (FR-25). Ключ — SHA-256 от хэша отправленного кода, правила, назначения, версии промпта (`v1.s1`), версии системных инструкций и модели из настроек. Попадание увеличивает `hit_count` и не тратит бюджет.
2. Если провайдер в этом анализе уже отказал (LLM выключена, ключ не принят, нет баланса, недоступна после повторов), сразу выбрасывает ту же ошибку: таймаут не ждётся на каждом замечании.
3. Иначе спрашивает модель через `LlmGateway`. Каждый запрос к провайдеру, включая повторы из-за невалидного ответа, расходует бюджет `LLM_MAX_REQUESTS`; при исчерпании — `llm_budget_exhausted` (NFR-14).
4. Проверенный ответ сохраняется в кэш на 30 дней; устаревшая запись с тем же ключом перезаписывается. Сбой БД при работе с кэшем анализ не прерывает.

`session.stats()` даёт данные для анализа, `AnalysisStore.recordLlm()` записывает их: `llm_available` (null — к модели не обращались), `llm_requests`, `llm_cache_hits` и `versions.llm` с провайдером, моделью из настроек, фактическими версиями модели из ответов, версией системных инструкций, версиями промптов, бюджетом и кодом ошибки провайдера (NFR-10, NFR-11). Повторный анализ того же PR берёт ответы из кэша и не делает запросов (NFR-16).

## Включение для анализа

LLM работает в анализе, только если пользователь включил её при запуске: `settings.llm.enabled: true` в `POST /api/v1/analyses`. Для облачного провайдера (DeepSeek) нужно ещё `settings.llm.consent: true` — согласие на передачу фрагментов кода; без него запуск отклоняется с 422, а в БД это же проверяет ограничение `ck_analyses_llm_consent`. В анализ записываются `llm_enabled`, `llm_consent`, `llm_provider_kind`. `GET /api/v1/config` сообщает интерфейсу, можно ли включить LLM (`llm.enabled`) и нужна ли галочка согласия (`llm.consent_required`). Подробнее о полях — [запуск анализа](analyses.md).

## Подтверждение замечаний

`LlmVerifier` подключён к воркеру (FR-20). Для каждого файла после статических правил замечания правил, у которых есть промпт `prompts/<RULE>/verify.v*.md` (сейчас SEC-002, SEC-004, REL-004), отправляются модели. Подавленные замечания и INFO не отправляются.

| Ответ модели | verified | confidence |
|---|---|---|
| `problem`, уверенность c | true | c |
| `not_problem`, уверенность c | true | 1 − c |
| LLM недоступна, бюджет исчерпан, ответ не прошёл проверку | false | 0.7 |

Отчёт по умолчанию скрывает замечания с уверенностью ниже порога (`settings.llm.min_confidence`, по умолчанию 0.6): так скрываются замечания, которые модель сочла ложными. Их можно показать параметром `include_low_confidence=true` в `GET /analyses/{id}/findings`; в `report.json` они есть всегда. Ошибка LLM анализ не прерывает (NFR-01, FR-30).

Сводка анализа получает раздел `summary.llm`: `available`, `checked` (сколько замечаний проверено), `confirmed`, `rejected` (ниже порога 0.6), `unverified` (без ответа модели), `requests`, `cache_hits`, `errors` (коды ошибок LLM и их число). Без LLM — `{"enabled": false}`. Учёт запросов и версии записываются в анализ через `AnalysisStore.recordLlm`.

## LLM-правила REL-002 и SEC-003

Если LLM включена при запуске, правила, в которых вывод делает модель (FR-21), выполняются для файлов Java и TS-бэкенда. `HttpHandlers` лексически находит обработчики HTTP: методы Spring с `@GetMapping … @DeleteMapping` и `@RequestMapping` (метод из `RequestMethod`, путь с префиксом `@RequestMapping` класса) и маршруты Express `app|router.get|post|put|patch|delete("/path", …)`. В контекст промпта добавляются аннотации класса и метода, строки настройки безопасности того же файла (`SecurityFilterChain`, `permitAll`, `hasRole`…), строка маршрута с middleware, `app.use(...)` и схемы валидации (zod, Joi, express-validator).

| Правило | Какие обработчики | Ответ модели (`prompts/<RULE>/llm_rule.schema.v1.json`) | Замечание |
|---|---|---|---|
| REL-002 | с данными запроса, не ограниченными типом: `@RequestBody`, `@ModelAttribute`, `@RequestParam String` …; `req.body/query/params` | `verdict`, `confidence`, `unchecked_fields`, `evidence`, `reason` | MEDIUM при `problem`, в сообщении перечислены непроверенные поля |
| SEC-003 | POST, PUT, PATCH, DELETE, кроме путей входа, регистрации, health, webhook | `protected` (yes, no, unknown), `ownership_checked` (yes, no, not_applicable), `confidence`, `evidence`, `reason` | HIGH при `protected: no`; MEDIUM «возможен IDOR» при `ownership_checked: no` |

`protected: unknown` означает, что защита может быть настроена в другом файле (например, общий `SecurityFilterChain`); такой ответ замечания не даёт, чтобы не было ложных HIGH. Замечания LLM-правил получают `verified: true` и уверенность модели, позиция — строка объявления метода или маршрута. `reviewer-ignore: SEC-003 причина` на трёх строках над объявлением подавляет замечание. Если LLM недоступна, правила попадают в `summary.rules_not_run_llm`. Статистика по правилам — `summary.llm.rules` (`handlers`, `findings`). В каталоге `GET /rules` у SEC-003 и REL-002 `available: true`, только если LLM настроена на сервере.

## Health

`GET /health` возвращает блок `llm`: `{"provider": "deepseek", "status": "configured", "model": "deepseek-flash"}`. Статусы: `disabled` (LLM_PROVIDER=none), `not_configured` (нет ключа), `configured`. Сеть при этом не проверяется, чтобы мониторинг не тратил запросы. LLM необязательна, поэтому блок `llm` не входит в `components` и не влияет на 200/503.

## Тесты

`DeepSeekProviderTests` поднимает локальный HTTP-сервер и проверяет формат запроса, разбор ответа и токенов, повторы с паузами, невалидный JSON, коды 401/402/422/429, таймаут и отсутствие ключа и промпта в ошибках. `LlmConfigurationTests` проверяет выбор провайдера, заглушку и валидацию настроек. `SecretMaskerTests`, `CodeContextTests`, `JsonSchemaValidatorTests`, `PromptCatalogTests`, `PromptBuilderTests` (структура, маркеры, попытка prompt injection в комментарии, маскировка, бюджет токенов, детерминированность) и `LlmGatewayTests` (повторы при нарушении схемы и неверной цитате) проверяют шаг 2. `LlmCacheServiceTests` (попадание, промах, срок 30 дней, перезапись устаревшей записи, сбой БД) и `LlmSessionTests` (повторный анализ из кэша, бюджет, невалидные ответы в бюджете, быстрый отказ после недоступности, метаданные) проверяют шаг 3. `LlmVerifierTests` (подтверждение, отклонение, пропуск правил без промпта, ошибки и бюджет) и тесты воркера с заглушкой модели проверяют шаг 4. `HttpHandlersTests` и тесты LLM-правил в `LlmVerifierTests` проверяют шаг 6. Реальный DeepSeek в тестах и CI не вызывается.
