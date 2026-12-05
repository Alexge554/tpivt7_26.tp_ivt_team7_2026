# LLM-провайдер

[README](../README.md) · [План подключения LLM на вики](https://github.com/Alexge554/tpivt7_26.tp_ivt_team7_2026/wiki/План-подключения-LLM)

Шаг 1 плана (#62): единый интерфейс провайдера (FR-26), DeepSeek, заглушка для тестов и CI. Шаг 2 (#63): промпты, маскировка секретов, ограничение контекста и проверка ответа. Анализ PR модель пока не вызывает: подтверждение замечаний появится в шаге 4. Без настройки LLM выключена, и приложение работает как MVP (FR-30).

## Настройка

| Переменная | По умолчанию | Значение |
|---|---|---|
| `LLM_PROVIDER` | `none` | `none` — выключена; `stub` — заглушка с фиксированным ответом `{"stub":true}`; `deepseek` — DeepSeek API |
| `LLM_MODEL` | `deepseek-flash` | Модель провайдера |
| `LLM_API_KEY` | пусто | Ключ API. Хранится только в `.env` и секретах сервера, в репозиторий не попадает |
| `LLM_BASE_URL` | `https://api.deepseek.com` | Адрес API в формате OpenAI. Только HTTPS; HTTP разрешён для `127.0.0.1` в тестах |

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

## Health

`GET /health` возвращает блок `llm`: `{"provider": "deepseek", "status": "configured", "model": "deepseek-flash"}`. Статусы: `disabled` (LLM_PROVIDER=none), `not_configured` (нет ключа), `configured`. Сеть при этом не проверяется, чтобы мониторинг не тратил запросы. LLM необязательна, поэтому блок `llm` не входит в `components` и не влияет на 200/503.

## Тесты

`DeepSeekProviderTests` поднимает локальный HTTP-сервер и проверяет формат запроса, разбор ответа и токенов, повторы с паузами, невалидный JSON, коды 401/402/422/429, таймаут и отсутствие ключа и промпта в ошибках. `LlmConfigurationTests` проверяет выбор провайдера, заглушку и валидацию настроек. `SecretMaskerTests`, `CodeContextTests`, `JsonSchemaValidatorTests`, `PromptCatalogTests`, `PromptBuilderTests` (структура, маркеры, попытка prompt injection в комментарии, маскировка, бюджет токенов, детерминированность) и `LlmGatewayTests` (повторы при нарушении схемы и неверной цитате) проверяют шаг 2. Реальный DeepSeek в тестах и CI не вызывается.
