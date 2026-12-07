# Tests

Автотесты авторевьюера: API и E2E на TypeScript (единый раннер Playwright Test).
E2E работают против связанных frontend и backend: запросы идут по CORS с cookie сессии,
поэтому проверяется не вёрстка, а реальное поведение продукта.

## Структура

```
tests/
├── package.json            # отдельный npm-пакет (не связан с web/ и type-service/)
├── tsconfig.json           # strict-типизация, alias'ы @api/* и @e2e/*
├── playwright.config.ts    # проекты api (backend) и e2e (браузер), webServer для web/
├── .env.example            # шаблон переменных окружения
├── .auth/                  # storageState тестового GitHub-аккаунта (в .gitignore)
├── scripts/                # wait-for-backend.mjs, github-login.mjs, serve-web.mjs
├── shared/                 # config.ts — адреса, БД, настройки backend
├── api/                    # API-тесты против core
│   ├── clients/            # клиент-api.ts: HTTP + cookie-jar + CSRF + разбор Set-Cookie
│   ├── fixtures/           # фикстуры api (гость) и sessions (сессии в БД, пул pg)
│   ├── support/            # константы, проверки-ошибок, сессии (SessionFactory), github-oauth
│   └── specs/              # сами тесты: *.api.spec.ts, имена файлов — по-русски
└── e2e/                    # E2E-тесты веб-интерфейса
    ├── pages/              # Page Objects: app, header, new-check, report, detail
    ├── fixtures/           # app/header/newCheck/report/detail, sessions, login,
    │                       # authenticated, reportReady
    ├── support/            # окружение, OAuth-редирект
    └── specs/              # сами тесты: *.e2e.spec.ts
```

## Установка

```bash
cd tests
npm install
npx playwright install chromium
```

## Запуск

Из каталога `tests/`:

```bash
npm test             # все тесты (api + e2e); нужны backend и PostgreSQL
npm run test:api     # только API-тесты
npm run test:e2e     # только E2E-тесты (frontend поднимается автоматически)
npm run test:headed  # в открытом браузере
npm run test:ui      # интерактивный UI-режим Playwright
npm run report       # открыть HTML-отчёт последнего прогона
npm run typecheck    # проверка типов без запуска тестов
npm run oauth:login  # ручной вход тестовым GitHub-аккаунтом, сохраняет storageState
npm run oauth:login:auto # то же без окна: вход по GITHUB_TEST_LOGIN/PASSWORD
npm run backend:up   # поднять db + backend и дождаться /api/v1/config
npm run backend:down # остановить контейнеры
```

Команды выполняются из каталога `tests/`: корневого `package.json` в репозитории нет,
а `backend:up` / `backend:down` работают с корневым `docker-compose.yml`.

### Что нужно для API-тестов

API-тесты работают против **запущенного backend** и его **PostgreSQL**:

```bash
npm run backend:up
# вручную: docker compose -f ../docker-compose.yml up -d --build db backend
```

Backend поднимается на `http://localhost:8080`, БД — на `localhost:5432`.
Скрипт `backend:up` после `docker compose up` ждёт ответа `/api/v1/config`, поэтому следующий
`npm run test:api` не упадёт из-за того, что Spring ещё стартует.

API-тесты намеренно **не пропускаются**, если backend недоступен: они падают с подсказкой,
как его поднять. Пропуск давал бы ложно-зелёный прогон.

### Что нужно для E2E-тестов

То же окружение: **backend и PostgreSQL**. Frontend отдельно поднимать не нужно —
Playwright запускает `scripts/serve-web.mjs`, который отдаёт `web/` на `BASE_URL`
(по умолчанию `http://localhost:3000`). Если frontend уже запущен (например,
`docker compose up -d frontend`), сервер переиспользуется.

E2E тоже не пропускаются при недоступном backend: тест падает с сообщением, что не
получил ответ `/api/v1/me`. Скрывать это флагом `BACKEND_READY` больше нельзя —
frontend и backend теперь связаны, и без них E2E ничего не проверяют.

Сессия для E2E готовится **напрямую в БД** (`SessionFactory`): GitHub OAuth в автотесте
не воспроизвести, а действующая, истёкшая и отозванная сессии нужны для проверки `/me`
и выхода. Cookie `autoreview_session` подкладывается в браузер фикстурой `login`.
Поэтому `DB_*` в `tests/.env` должны указывать на ту же БД, что у запущенного backend.

Проверка конфигурации выполняется до первого запроса:

- `BASE_URL` и `API_URL` должны использовать один хост (`localhost` и `127.0.0.1` —
  разные сайты для `SameSite`, cookie сессии между ними не отправится);
- `FRONTEND_ORIGIN` должен совпадать с origin `BASE_URL`, иначе backend отклонит CORS
  и frontend молча останется гостем.

## E2E-тесты

23 теста: 22 обычных и 1 помеченный `test.fail` (не реализован экспорт SARIF).
Проверяют интеграцию frontend с backend и клиентскую логику интерфейса.

| Файл | Что проверяется |
| --- | --- |
| `e2e/specs/гость.e2e.spec.ts` | без cookie `/me` возвращает `200 {"user":null}` и виден экран входа; кнопки входа уводят в OAuth с `client_id`, `state` и корректным `redirect_uri`; если включён PKCE, проверяется `S256`; гость не открывает каталог правил |
| `e2e/specs/сессия.e2e.spec.ts` | действующая сессия из БД открывает рабочую область, профиль в шапке совпадает с БД, CORS отдаёт `Access-Control-Allow-Origin/Credentials`; истёкшая, отозванная и неизвестная сессии возвращают гостевой профиль и экран входа |
| `e2e/specs/выход.e2e.spec.ts` | кнопка «Выйти» в шапке отправляет POST `/auth/logout` с CSRF и получает 204; backend отзывает сессию (повторный `/me` — `200 {"user":null}`), удаляет cookie, интерфейс становится гостевым и остаётся таким после перезагрузки; вторая сессия пользователя продолжает работать |
| `e2e/specs/отчёт.e2e.spec.ts` | 6 замечаний и сводка по серьёзности, фильтры по серьёзности и пути (без учёта регистра), сброс фильтров, скачивание JSON с проверкой содержимого, детали замечания и листание «предыдущее/следующее» |
| `e2e/specs/правила.e2e.spec.ts` | каталог правил и карточка SEC-002, возврат в каталог, переход в правило из настроек проверки |

### Фикстуры E2E

- `app` — экраны и детерминированный старт: ждёт ответ `/me`, затем проверяет,
  что виден ровно один стартовый экран; для вошедшего пользователя также ждёт CSRF;
- `header`, `newCheck`, `report`, `detail` — Page Objects;
- `sessions` — `SessionFactory` (пользователь + сессия в БД, очистка после теста);
- `login(overrides?, options?)` — создаёт сессию (можно истёкшую/отозванную) и кладёт cookie;
- `authenticated` — уже вошедший пользователь с открытым приложением;
- `reportReady` — вошедший пользователь на экране отчёта (выбран демонстрационный PR и завершён экран прогресса).

Текущий frontend использует фиксированный адрес `http://localhost:8080`.
Для E2E backend должен работать на этом адресе, а `API_URL` — совпадать с ним.
Фикстура проверяет это до открытия страницы; переменная `API_URL` не меняет код frontend.

### Известные дефекты frontend (помечены `test.fail`)

Тесты ниже описывают **ожидаемое** поведение и сейчас падают, поэтому в list-репорте
показываются как `x` («expected failure»), а не как `passed`. Они специально не удалены
и не ослаблены: дефект остаётся видимым до исправления. После исправления тест станет
зелёным и упадёт с сообщением «expected to fail, but passed» — тогда уберите `test.fail`.

| Тест | Дефект |
| --- | --- |
| `E2E-REPORT-09` (`BUG-004`) | Экспорт SARIF не реализован; в текущем интерфейсе нет кнопки скачивания `report.sarif` |

Фильтры категории (`E2E-REPORT-07`) и правила (`E2E-REPORT-08`) реализованы и проверяются обычными тестами.

Баг-репорты по этим дефектам, а также по `BUG-001` и косметическому `BUG-005` — в
[docs/bugs/Баг-репорты_Авторевьюер.xlsx](../docs/bugs/Баг-репорты_Авторевьюер.xlsx).

Старые замечания о ручной загрузке файлов требуют пересмотра: текущий интерфейс
показывает файлы выбранного PR. Тесты больше не ищут удалённый `input[type=file]`.

## API-тесты

57 тестов: 50 обычных, 3 помеченных `test.fail` (известные дефекты backend) и 4 реальных
OAuth-теста, которые выполняются только при наличии тестового GitHub-аккаунта (иначе skip).
Набор покрывает профиль, сессии, CSRF, CORS, OAuth и служебный контракт.
Это не полное покрытие API проектов и настроек. Контракт — `core/docs/api.md`.

| Файл | Маршруты | Что проверяется |
| --- | --- | --- |
| `api/specs/доступность-сервиса.api.spec.ts` | `GET /health` | доступность БД; статусы компонентов; 200/`ok` только при готовности всех зависимостей, иначе 503/`unavailable`; независимость от cookie, отсутствие `Set-Cookie` сессии и CSRF |
| `api/specs/защита-от-csrf.api.spec.ts` | `GET /api/v1/auth/csrf` | JSON `token` + `header_name`, `Cache-Control: no-store`, `XSRF-TOKEN` (HttpOnly, Path=/, SameSite=Lax, Secure), доступность без сессии, уникальность токена и привязка к cookie клиента, значение cookie не заменяет token из JSON |
| `api/specs/профиль-пользователя.api.spec.ts` | `GET /api/v1/me` | `200 {"user":null}` без действующей сессии; профиль внутри `user` при входе; `Cache-Control: no-store`, отсутствие секретов, nullable `name`/`avatar_url`, защита от подмены пользователя, хэш не заменяет токен, чтение без CSRF и продления сессии, параллельные запросы не смешивают пользователей |
| `api/specs/выход-из-системы.api.spec.ts` | `POST /api/v1/auth/logout` | 403 `forbidden` без/с неверным CSRF, 204 с CSRF, очистка cookie сессии и `XSRF-TOKEN`, отзыв только текущей сессии, идемпотентность (включая старый токен → 403), выход с истёкшей/отозванной сессией, GET не выполняет выход |
| `api/specs/межсайтовые-запросы.api.spec.ts` | CORS | preflight с `FRONTEND_ORIGIN`, отказ чужому/соседнему/`null` origin, запрещённый заголовок, точный набор методов и `Access-Control-Allow-Credentials`, `Vary: Origin`, CORS-заголовки на ответах 401 |
| `api/specs/вход-через-github.api.spec.ts` | `/oauth2/authorization/github`, `/login/oauth2/code/github` | редирект с `client_id`/`state`/`redirect_uri`; PKCE (`S256`) проверяется при наличии; временная `JSESSIONID` не аутентифицирует пользователя; callback с чужим `state` не создаёт сессию; неудачный callback ведёт на `LOGIN_FAILURE_URL` |
| `api/specs/вход-через-github-реальный.api.spec.ts` | реальный GitHub OAuth | настоящий вход: cookie сессии (HttpOnly/SameSite/Secure/Path/domain), редирект на `LOGIN_SUCCESS_URL`, профиль = GitHub-аккаунт, в БД SHA-256 (не сырой токен), выход отзывает сессию. Без аккаунта — skip |
| `api/specs/контракт-api.api.spec.ts` | `GET /v3/api-docs` | схема `/me` содержит `user` с `avatar_url`; присутствуют проверяемые маршруты; нет парольных ручек; `/projects` и `/rules` требуют сессию |

Тесты независимы и при успешной очистке не оставляют данных: пользователи удаляются,
сессии — каскадом. Если очистка не удалась, в консоль выводится warning.

### Откуда берутся сессии

Для большинства тестов сессия готовится напрямую в БД: это быстро и детерминированно.
Фикстура `sessions` (класс `SessionFactory` из `api/support/сессии.ts`) создаёт пользователя
и строку `sessions` теми же правилами, что и backend: токен — 32 случайных байта,
в БД — его SHA-256. Так проверяются действующая, истёкшая и отозванная сессии и отзыв при выходе.

`SessionFactory` использует `pg` (devDependency) и переменные `DB_*`. Пул соединений
создаётся один на worker и закрывается после прогона; тесты без сессий (доступность, CSRF, CORS, OAuth,
контракт) БД не требуют. Перед записью проверяется, что база локальная или тестовая
(`DB_ALLOW_WRITES`), а раз в worker удаляются `api-test-*` старше суток — мусор от прерванных прогонов.

### Настоящий вход через GitHub (тестовый аккаунт)

Путь выдачи сессии (cookie, redirect, хэш в БД) нельзя проверить подменой данных, поэтому
есть отдельный файл `api/specs/вход-через-github-реальный.api.spec.ts`. Он выполняет реальный
OAuth-вход в браузере и проверяет, что backend выдал корректную сессию.

Что нужно один раз сделать:

1. **Создать тестовый GitHub-аккаунт** (отдельная почта, например `autoreview-test@…`).
   Если GitHub запрашивает 2FA или проверку устройства, выполните ручной вход
   и сохраните storageState (п. 4).
2. **Создать OAuth App** (Settings → Developer settings → OAuth Apps → New OAuth App):
   - Homepage URL: `http://localhost:3000`
   - Authorization callback URL: `http://localhost:8080/login/oauth2/code/github`
   - Client ID/Secret положить в корневой `.env` (backend): `GITHUB_CLIENT_ID`, `GITHUB_CLIENT_SECRET`.
3. **Запустить backend с проверяемым redirect**: `LOGIN_SUCCESS_URL=/health`
   (в docker compose так уже задано; при ручном запуске выставьте переменную).
4. **Сохранить сессию тестового аккаунта** (один раз):

   ```bash
   npm run oauth:login       # откроется окно: войдите тестовым аккаунтом и подтвердите доступ
   npm run oauth:login:auto  # без окна: вход по GITHUB_TEST_LOGIN/GITHUB_TEST_PASSWORD
   ```

   Скрипт ждёт появления cookie `autoreview_session` и сохраняет storageState
   в `tests/.auth/github.json` (каталог в `.gitignore`). Дальше тесты используют сохранённую
   сессию и пароль им не нужен. Проверить настройки без входа:
   `node scripts/github-login.mjs --check`.

5. **Альтернатива** — не сохранять storageState, а каждый раз логиниться по паролю:
   задайте в `tests/.env` `GITHUB_TEST_LOGIN` и `GITHUB_TEST_PASSWORD`. Если GitHub покажет
   CAPTCHA/2FA/новое устройство, автоматический вход не пройдёт — используйте п. 4
   (ручной вход или `--auto` с уже подтверждённого устройства).

После этого `npm run test:api` выполнит 4 реальных OAuth-теста, а без аккаунта они
пропускаются с понятной причиной. `storageState` содержит cookie входа: не коммитьте его
и обновляйте после истечения сессии (14 дней) повторным `npm run oauth:login`.

### Известные дефекты (помечены `test.fail`)

Эти тесты описывают **ожидаемое правильное поведение**, сейчас падают и до исправления backend
отображаются в отчёте как «ожидаемое падение» (`x` в list-репорте). List-репортер включён
по умолчанию именно поэтому: сводка «N passed» не должна скрывать известные дефекты.
После исправления тест станет зелёным и упадёт с сообщением «expected to fail, but passed» —
тогда уберите `test.fail`.

| Тест | Дефект |
| --- | --- |
| `API-OAUTH-05` | `GET /login?error` отдаёт **404**, хотя `/login` описан в `core/docs/api.md` как публичная страница и это дефолтный `LOGIN_FAILURE_URL`. После отказа OAuth пользователь попадает на 404 |
| `API-CONTRACT-05` | springdoc объявляет `csrfToken` (аргумент контроллера) обязательным **query-параметром** `/api/v1/auth/csrf`; сгенерированные клиенты будут требовать его в каждом запросе |
| `API-CSRF-06` | CSRF-токен принимается параметром URL `_csrf`, хотя документация требует заголовок: токен в URL утекает через логи и `Referer` |

## Ограничения

- **Данные отчёта на frontend пока демонстрационные**: `web/js/services/api.js`
  (`getReportIssues`) возвращает статический список замечаний, а анализ на экране
  «Анализ» имитируется таймером. E2E проверяют клиентскую логику отчёта (фильтры,
  детали, экспорт) и связку с backend (сессия, CSRF, выход, OAuth-редирект), но не
  получение замечаний из API — таких маршрутов в backend ещё нет.
- **E2E используют сессию из БД, а не настоящий GitHub-вход**. Реальная выдача сессии
  (cookie, redirect, хэш) проверяется API-тестом `вход-через-github-реальный.api.spec.ts`.
  E2E проверяют, что backend отдаёт корректный редирект на GitHub, но сам callback
  на github.com не проходят — это внешний сервис.
- **Реальный вход через GitHub требует аккаунта**: без тестового GitHub-аккаунта 4 теста
  `вход-через-github-реальный.api.spec.ts` пропускаются. Их отсутствие в прогоне означает,
  что путь выдачи сессии (`GithubAuthenticationSuccessHandler`) не проверен.
  В CI положите `storageState` секретом (файл `.auth/github.json`) или задайте `GITHUB_TEST_*`.
- **Привязка `state` к сессии недоказуема по HTTP без реального/замоканного GitHub**:
  `code=fake` даёт одинаковый редирект и при проверке `state`, и без неё. Тест `API-OAUTH-04`
  фиксирует только сценарий отказа для чужого `state`; сам login CSRF покрыт MockMvc-тестами core.
- **`SESSION_COOKIE_SECURE=true` отдельно не прогоняется**: ассерты сверяются с конфигом,
  но матрицы «HTTP + Secure-cookie» в наборе нет.
- **HTTP-сессия как способ входа не поддерживается** backend-ом, это зафиксировано тестом.
- **Доступ гостя к каталогу правил — текущее продуктовое правило**, а не проверка контракта:
  `E2E-GUEST-04` фиксирует, что каталог открывается только после входа. Если каталог решат
  сделать публичным, тест нужно инвертировать.
- Cookie (`SameSite`/`Secure`) в API-тестах проверяются по заголовкам ответа, а в E2E —
  реальным браузером.
- Формат ошибок описан в `core/docs/api.md`; этот набор подробно проверяет 401/403,
  остальные коды требуют отдельных сценариев.

## Как добавлять тесты

- **API**: создайте файл `api/specs/<название>.api.spec.ts` (имя файла — по-русски, суффикс
  `.api.spec.ts` обязателен: по нему Playwright относит файл к проекту `api`) и импортируйте
  `test`/`expect` из `api/fixtures`. Внутри доступны:
  - `api` — клиент с чистым cookie-jar: `api.get('/me')` (под `/api/v1`),
    `api.rootGet('/health')` (от корня), `api.preflight(...)` (CORS),
    `api.csrf()`, `api.withSession(token)`;
  - `sessions` — `createUser()`, `createSession(user, { expiresInSeconds, revoked })`,
    `createActiveSession()`, `sessionExpiresAt(token)`; данные удаляются после теста.
- **E2E**: создайте файл `e2e/specs/<имя>.e2e.spec.ts` и импортируйте `test`/`expect`
  из `e2e/fixtures`. Взаимодействие со страницами — через Page Objects в `e2e/pages/`.
  Для сценария «пользователь вошёл» запросите фикстуру `authenticated`, для отчёта —
  `reportReady`; для гостя используйте `app.open('guest')`. Не пропускайте тест при
  недоступном backend: падение с понятной ошибкой честнее ложного пропуска.
- Название теста формулируйте так, чтобы было видно, **что проверяется и какой ожидается
  результат** (например: «С истёкшей сессией возвращается user: null»); в конце в скобках —
  локальный идентификатор (`E2E-AUTH-02`) для трассируемости с тест-планом.
- Ожидания пишутся в спеке: статус, тело, заголовки, `res.setCookies`.
  Для отказов Spring Security используйте `expectSecurityError(res, AUTH_REQUIRED | FORBIDDEN)`,
  для JSON-тела — `expectJsonObject(res)`, для кэша — `expectNoStore(res)`.
- Именование: суффикс `.api.spec.ts` / `.e2e.spec.ts` определяет проект запуска.

## Переменные окружения

`shared/config.ts` всегда читает `tests/.env` (шаблон — `.env.example`), независимо от того,
из какого каталога запущен Playwright. Значения, которые влияют на backend (CORS, cookie,
редиректы), должны совпадать с его окружением.

| Переменная       | По умолчанию                | Назначение                                                        |
| ---------------- | --------------------------- | ----------------------------------------------------------------- |
| `BASE_URL`       | `http://localhost:3000`     | адрес веб-интерфейса для E2E; на нём же поднимается статический сервер |
| `API_URL`        | `http://localhost:8080`     | origin backend **без** `/api/v1`; для E2E требуется именно этот адрес |
| `FRONTEND_ORIGIN`| `http://localhost:3000`     | должен совпадать с `FRONTEND_ORIGIN` backend (CORS)                |
| `SESSION_COOKIE_SECURE` | `false`              | должно совпадать с настройкой backend; `false` — локальный HTTP    |
| `LOGIN_FAILURE_URL` | `/login?error`           | должно совпадать с `LOGIN_FAILURE_URL` backend (проверка OAuth)    |
| `LOGIN_SUCCESS_URL` | `/health`                | должно совпадать с `LOGIN_SUCCESS_URL` backend (куда ведёт после входа) |
| `GITHUB_TEST_LOGIN` | —                        | логин/email тестового GitHub-аккаунта (для автоматического входа)  |
| `GITHUB_TEST_PASSWORD` | —                     | пароль тестового аккаунта: только локально, не коммитить            |
| `GITHUB_TEST_STORAGE_STATE` | `.auth/github.json` | путь к storageState после `npm run oauth:login`                  |
| `DB_URL`         | `postgresql://localhost:5432/autoreview` | БД backend, адрес виден с машины тестов. Понимает `jdbc:postgresql://…` |
| `DB_USERNAME`    | `autoreview_app`            | роль БД для подготовки тестовых сессий                             |
| `DB_PASSWORD`    | `AutoReview_dev_2026!`      | пароль роли (локальная разработка)                                 |
| `DB_SSL`         | `false`                     | `true` для БД с обязательным SSL                                   |
| `DB_ALLOW_WRITES`| `false`                     | разрешить запись в БД, не похожую на локальную/тестовую (по умолчанию запись только в localhost или `*test*`/`*dev*`) |

> **Важно:** API- и E2E-тесты создают и удаляют пользователей в БД из `DB_URL`.
> По умолчанию запись разрешена только для локальной БД или имени с `test`/`dev`;
> для осознанной записи в другую базу задайте `DB_ALLOW_WRITES=true`. Не направляйте тесты на прод.

## Типовые проблемы

| Симптом | Что проверить |
| --- | --- |
| `backend недоступен по http://localhost:8080` | `npm run backend:up`, порт 8080 свободен, `API_URL` |
| `[e2e] frontend не получил ответ .../me` | backend и PostgreSQL запущены; `FRONTEND_ORIGIN` в `tests/.env` совпадает с окружением backend; backend доступен на `http://localhost:8080` |
| `FRONTEND_ORIGIN ... должен совпадать с origin BASE_URL` | приведите `BASE_URL` и `FRONTEND_ORIGIN` к одному origin |
| E2E с валидной сессией показывает экран гостя | `BASE_URL` и `API_URL` должны быть на одном хосте (`localhost`, а не смесь с `127.0.0.1`); `SESSION_COOKIE_SECURE=false` для HTTP |
| `нет доступа к БД …` | `DB_*` в `tests/.env`, порт 5432 проброшен из контейнера, адрес `localhost`, а не `db` |
| `SQL error 42P01` / `23505` | схема БД устарела (примените Flyway) или конфликт уникального значения — это не проблема пароля |
| CORS-тесты падают на `FRONTEND_ORIGIN` | значение в `tests/.env` и в окружении backend должно совпадать |
| `Secure должен совпадать с SESSION_COOKIE_SECURE` | одинаковое значение в тестах и в backend (`false` для локального HTTP) |
| OAuth-callback ведёт не туда | `LOGIN_FAILURE_URL` в тестах должен совпадать с backend |
| backend не стартует: `database "autoreview" does not exist` | старый volume PostgreSQL: `docker compose down -v`, затем `npm run backend:up` |
| Тест помечен `x` / «expected failure» | это известный дефект backend из таблицы выше; после фикса уберите `test.fail` |

## Автотесты страницы «Правила» (tpivt7_26-71)

`e2e/specs/правила.e2e.spec.ts` покрывает TC-RUL-01–17 из документа
«Тест-кейсы: Страница Правила». Page Object: `e2e/pages/rules-page.ts`.
Дополнительно проверяются поиск по названию и без учёта регистра, пробелы,
совместные фильтры, сброс, очистка поиска, Escape, загрузка и повтор после ошибки.

Запуск из `tests/` (backend и PostgreSQL должны работать):

```powershell
npx playwright test --project=e2e правила --workers=2
```

Известные дефекты из документа «Результаты тестирования: Страница Правила»:

| Кейс | Дефект | Ожидаемое поведение |
| --- | --- | --- |
| TC-RUL-13 | D-01 | `/rules` открывает каталог |
| TC-RUL-14 | D-06 | после выхода кнопка скрыта или инициирует вход |
| TC-RUL-15 | D-02 | мобильное меню открывает каталог и закрывается |

Дефект D-03 (каталог читал локальный `RulesCatalog`) исправлен: TC-RUL-17
больше не помечен `test.fail` и проверяет реальный запрос к backend.
Остальные дефекты помечены `test.fail`, не `skip`: ожидаемое падение видно в отчёте,
после исправления неожиданное прохождение потребует снять пометку.
Пометка ставится после подготовки сессии, поэтому недоступность БД/backend
не маскируется как известный дефект. Полноценный OAuth эти тесты не проходят.
Счётчик сверяется с таблицей, число правил не закреплено:
состав справочника задают миграции backend и ответ `GET /api/v1/rules`.
Состояния loading/error воспроизводятся штатным демонстрационным параметром
`rules-state`; это проверка UI состояний, а не отказа backend.

Проверка 12.11.2026: набор из 23 тестов завершён успешно с `--workers=1`:
19 обычных прохождений и 4 ожидаемых падения (до исправления D-03).
Playwright включает ожидаемые падения в сводное `23 passed`; маркер `x`
и причина `test.fail` отличают их от обычных прохождений.
`npm run typecheck` и `git diff --check` также выполнены успешно.

## Автотесты отчёта, карточки и скачивания JSON (#56)

[Тест-кейсы, команды запуска и результаты в GitHub Wiki](https://github.com/Alexge554/tpivt7_26.tp_ivt_team7_2026/wiki/%D0%A2%D0%B5%D1%81%D1%82-%D0%BA%D0%B5%D0%B9%D1%81%D1%8B-%D0%9E%D1%82%D1%87%D1%91%D1%82).

## Автотесты запуска и выполнения анализа (#55)

`e2e/specs/запуск-анализа.e2e.spec.ts` покрывает TC-AN-01–TC-AN-18 из документа
«Тест-кейсы: Запуск и выполнение анализа». Page Object: `e2e/pages/analysis-page.ts`.

Что проверяется:

- контракт `POST /api/v1/analyses`: 401 без сессии (с действующим CSRF), 403 без CSRF,
  422 по `pull_request_number`, 404 на неизвестный проект, понятная ошибка без GitHub App;
- состояния экрана анализа: `queued`, `running` с прогрессом по файлам, `cancelled`,
  `failed` с сообщением и кнопкой «Запустить снова», автопереход в отчёт при `completed`;
- отмена из интерфейса: диалог подтверждения, `POST …/cancel`, статус `cancelled` в БД.

Анализ для UI-кейсов создаётся в тестовой БД напрямую: сквозной запуск с чтением файлов
из GitHub требует GitHub App и проверяется вручную (TC-AN-19, TC-AN-20).

Запуск из `tests/` (backend и PostgreSQL должны работать):

```powershell
npx playwright test --project=e2e e2e/specs/запуск-анализа.e2e.spec.ts --workers=2
npm run typecheck
```

Проверка 07.12.2026: 14 из 14 тестов прошли (6 API и 8 E2E). В полном наборе
`--project=e2e` прошли 72 из 75: два падения относятся к дефекту выхода
(CSRF-токен не обновляется перед `POST /auth/logout`), ещё одно — флейк
`TC-RUL-17` при 8 воркерах (по отдельности проходит).

[Тест-кейсы и результаты в GitHub Wiki](https://github.com/Alexge554/tpivt7_26.tp_ivt_team7_2026/wiki/%D0%A2%D0%B5%D1%81%D1%82-%D0%BA%D0%B5%D0%B9%D1%81%D1%8B-%D0%97%D0%B0%D0%BF%D1%83%D1%81%D0%BA-%D0%B8-%D0%B2%D1%8B%D0%BF%D0%BE%D0%BB%D0%BD%D0%B5%D0%BD%D0%B8%D0%B5-%D0%B0%D0%BD%D0%B0%D0%BB%D0%B8%D0%B7%D0%B0).
