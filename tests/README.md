# Tests

Автотесты авторевьюера: API и E2E на TypeScript (единый раннер Playwright Test).

## Структура

```
tests/
├── package.json            # отдельный npm-пакет (не связан с web/ и type-service/)
├── tsconfig.json           # strict-типизация, alias'ы @api/* и @e2e/*
├── playwright.config.ts    # проект api (backend) и проект e2e (браузер)
├── .env.example            # шаблон переменных окружения
├── .auth/                  # storageState тестового GitHub-аккаунта (в .gitignore)
├── scripts/                # wait-for-backend.mjs, github-login.mjs (ручной OAuth-вход)
├── shared/                 # общее для api и e2e
│   ├── config.ts           # адреса, настройки backend, доступ к БД, лимиты полей
│   ├── test-data.ts        # билдеры и генераторы для устаревших E2E-тестов
│   └── user-factory.ts     # создание пользователей для устаревших E2E-тестов
├── api/                    # API-тесты против core
│   ├── clients/            # клиент-api.ts: HTTP + cookie-jar + CSRF + разбор Set-Cookie
│   ├── fixtures/           # фикстуры api (гость) и sessions (сессии в БД, пул pg)
│   ├── support/            # константы, проверки-ошибок, сессии (SessionFactory), github-oauth
│   └── specs/              # сами тесты: *.api.spec.ts, имена файлов — по-русски
└── e2e/                    # E2E-тесты веб-интерфейса (см. «Ограничения»)
    ├── pages/              # Page Objects (header, login-page, register-page)
    ├── fixtures/           # свои фикстуры Playwright
    ├── test-data/          # входные файлы (ZIP и т.п.)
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
npm test             # все тесты (api + e2e); требует backend для проекта api
npm run test:api     # только API-тесты
npm run test:e2e     # только E2E-тесты (нужен веб-интерфейс на BASE_URL)
npm run test:headed  # в открытом браузере
npm run test:ui      # интерактивный UI-режим Playwright
npm run report       # открыть HTML-отчёт последнего прогона
npm run typecheck    # проверка типов без запуска тестов
npm run oauth:login  # ручной вход тестовым GitHub-аккаунтом, сохраняет storageState
npm run oauth:login:auto # то же без окна: вход по GITHUB_TEST_LOGIN/PASSWORD
npm run backend:up   # поднять db + backend и дождаться /health
npm run backend:down # остановить контейнеры
```

Из корня репозитория работают те же команды через корневой `package.json`
(`npm run test:api`, `npm run backend:up` и т.д.).

### Что нужно для API-тестов

API-тесты работают против **запущенного backend** и его **PostgreSQL**:

```bash
npm run backend:up
# вручную: docker compose -f ../docker-compose.yml up -d --build db backend
```

Backend поднимается на `http://localhost:8080`, БД — на `localhost:5432`.
Скрипт `backend:up` после `docker compose up` ждёт ответа `/health`, поэтому следующий
`npm run test:api` не упадёт из-за того, что Spring ещё стартует.

API-тесты намеренно **не пропускаются**, если backend недоступен: они падают с подсказкой,
как его поднять. Пропуск давал бы ложно-зелёный прогон.

### Что нужно для E2E-тестов

E2E-тестам нужен отданный веб-интерфейс на `BASE_URL` (по умолчанию `http://localhost:3000`).
Варианты: `docker compose up -d frontend` или статический сервер для `web/`:

```bash
python -m http.server 3000 --directory ../web
```

Без backend выполняются только E2E-проверки нативной валидации формы и скрытия пароля
(остальные пропускаются при `BACKEND_READY=false`).

### Переменные окружения

`shared/config.ts` всегда читает `tests/.env` (шаблон — `.env.example`), независимо от того,
из какого каталога запущен Playwright. Значения, которые влияют на backend (CORS, cookie,
редиректы), должны совпадать с его окружением.

| Переменная       | По умолчанию                | Назначение                                                        |
| ---------------- | --------------------------- | ----------------------------------------------------------------- |
| `BASE_URL`       | `http://localhost:3000`     | адрес веб-интерфейса для E2E-тестов                                |
| `API_URL`        | `http://localhost:8080`     | origin backend **без** `/api/v1`                                   |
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
| `BACKEND_READY`  | `false`                     | включает E2E, которые ходят в backend (API-тесты флаг не используют) |
| `LOGIN_MIN` / `LOGIN_MAX`       | `1` / `39`        | лимиты логина — только для устаревших E2E-тестов                   |
| `PASSWORD_MIN` / `PASSWORD_MAX` | `8` / `64`        | лимиты пароля — только для устаревших E2E-тестов                   |

> **Важно:** API-тесты создают и удаляют пользователей в БД из `DB_URL`.
> По умолчанию запись разрешена только для локальной БД или имени с `test`/`dev`;
> для осознанной записи в другую базу задайте `DB_ALLOW_WRITES=true`. Не направляйте тесты на прод.

## API-тесты

57 тестов: 50 обычных, 3 помеченных `test.fail` (известные дефекты backend) и 4 реальных
OAuth-теста, которые выполняются только при наличии тестового GitHub-аккаунта (иначе skip).
Покрыты все HTTP-маршруты, которые сейчас реализованы в `core`, кроме `GET /login`
(он отдаёт 404 — известный дефект). Контракт — `core/docs/api.md`.

| Файл | Маршруты | Что проверяется |
| --- | --- | --- |
| `api/specs/доступность-сервиса.api.spec.ts` | `GET /health` | публичность, тело `{"status":"ok"}`, независимость от cookie, отсутствие `Set-Cookie` сессии и CSRF |
| `api/specs/защита-от-csrf.api.spec.ts` | `GET /api/v1/auth/csrf` | JSON `token` + `header_name`, `Cache-Control: no-store`, `XSRF-TOKEN` (HttpOnly, Path=/, SameSite=Lax, Secure), доступность без сессии, уникальность токена и привязка к cookie клиента, значение cookie не заменяет token из JSON |
| `api/specs/профиль-пользователя.api.spec.ts` | `GET /api/v1/auth/me` | 401 `auth_required` без/с чужим/истёкшим/отозванным токеном, профиль действующей сессии, `Cache-Control: no-store`, отсутствие `token`/`token_hash`/`avatarUrl`, `name`/`avatar_url` = `null`, параметры запроса не подменяют пользователя, хэш из БД не аутентифицирует, чтение не требует CSRF и не продлевает сессию, некорректные значения cookie → 401 (не 5xx), 20 параллельных запросов не смешивают пользователей |
| `api/specs/выход-из-системы.api.spec.ts` | `POST /api/v1/auth/logout` | 403 `forbidden` без/с неверным CSRF, 204 с CSRF, очистка cookie сессии и `XSRF-TOKEN`, отзыв только текущей сессии, идемпотентность (включая старый токен → 403), выход с истёкшей/отозванной сессией, GET не выполняет выход |
| `api/specs/межсайтовые-запросы.api.spec.ts` | CORS | preflight с `FRONTEND_ORIGIN`, отказ чужому/соседнему/`null` origin, запрещённый заголовок, точный набор методов и `Access-Control-Allow-Credentials`, `Vary: Origin`, CORS-заголовки на ответах 401 |
| `api/specs/вход-через-github.api.spec.ts` | `/oauth2/authorization/github`, `/login/oauth2/code/github` | редирект на GitHub с `client_id`/`state`/`redirect_uri`/PKCE (`S256`), временная `JSESSIONID`, `HttpSession` не даёт доступ к API, callback с чужим `state` не создаёт сессию, неудачный callback ведёт на `LOGIN_FAILURE_URL` без сессии |
| `api/specs/вход-через-github-реальный.api.spec.ts` | реальный GitHub OAuth | настоящий вход: cookie сессии (HttpOnly/SameSite/Secure/Path/domain), редирект на `LOGIN_SUCCESS_URL`, профиль = GitHub-аккаунт, в БД SHA-256 (не сырой токен), выход отзывает сессию. Без аккаунта — skip |
| `api/specs/контракт-api.api.spec.ts` | `GET /v3/api-docs` | контракт содержит только реализованные маршруты, схема профиля использует `avatar_url`, отсутствие парольных ручек на HTTP-уровне, закрытый маршрут отвечает 401, `permitAll`-маршрут (`/rules`) не требует вход |

Тесты независимы и при успешной очистке не оставляют данных: пользователи удаляются,
сессии — каскадом. Если очистка не удалась, в консоль выводится warning.

### Откуда берутся сессии

Для большинства тестов сессия готовится напрямую в БД: это быстро и детерминированно.
Фикстура `sessions` (класс `SessionFactory` из `api/support/сессии.ts`) создаёт пользователя
и строку `sessions` теми же правилами, что и backend: токен — 32 случайных байта,
в БД — его SHA-256. Так проверяются действующая, истёкшая и отозванная сессии и отзыв при выходе.

`SessionFactory` использует `pg` (devDependency) и переменные `DB_*`. Пул соединений создаётся
один на worker и закрывается после прогона; тесты без сессий (доступность, CSRF, CORS, OAuth,
контракт) БД не требуют. Перед записью проверяется, что база локальная или тестовая
(`DB_ALLOW_WRITES`), а раз в worker удаляются `api-test-*` старше суток — мусор от прерванных прогонов.

### Настоящий вход через GitHub (тестовый аккаунт)

Путь выдачи сессии (cookie, redirect, хэш в БД) нельзя проверить подменой данных, поэтому
есть отдельный файл `api/specs/вход-через-github-реальный.api.spec.ts`. Он выполняет реальный
OAuth-вход в браузере и проверяет, что backend выдал корректную сессию.

Что нужно один раз сделать:

1. **Создать тестовый GitHub-аккаунт** (отдельная почта, например `autoreview-test@…`).
   Для автоматического входа по паролю 2FA лучше не включать; если 2FA уже есть —
   используйте вход через storageState (п. 4), он с 2FA работает.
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

### Чего больше нет в API-тестах

Тесты `registration.api.spec.ts` и `login.api.spec.ts` удалены: в backend нет `/auth/register`
и `/auth/login` — регистрация и вход по паролю не реализованы, вход только через GitHub OAuth.
Кейсы вида TC-REG-xx и TC-AUTH-xx про пароль/логин к текущему API неприменимы; сценарии,
относящиеся к сессиям, CSRF и выходу, перенесены в тесты выше (API-HEALTH/CSRF/ME/LOGOUT/CORS/OAUTH/CONTRACT).

## Ограничения

- **Реальный вход через GitHub автоматизирован, но требует аккаунта**: без тестового
  GitHub-аккаунта 4 теста `вход-через-github-реальный.api.spec.ts` пропускаются. Их отсутствие
  в прогоне означает, что путь выдачи сессии (`GithubAuthenticationSuccessHandler`) не проверен.
  В CI положите `storageState` секретом (файл `.auth/github.json`) или задайте `GITHUB_TEST_*`.
- **Привязка `state` к сессии недоказуема по HTTP без реального/замоканного GitHub**:
  `code=fake` даёт одинаковый редирект и при проверке `state`, и без неё. Тест `API-OAUTH-04`
  фиксирует только сценарий отказа для чужого `state`; сам login CSRF покрыт MockMvc-тестами core.
- **`SESSION_COOKIE_SECURE=true` отдельно не прогоняется**: ассерты сверяются с конфигом,
  но матрицы «HTTP + Secure-cookie» в наборе нет.
- **HTTP-сессия как способ входа не поддерживается** backend-ом, это зафиксировано тестом.
- **E2E-тесты регистрации и входа устарели**: они проверяют парольную форму веб-интерфейса,
  которой нет в backend. При `BACKEND_READY=false` выполняются только проверки нативной
  валидации формы и скрытия пароля. Перед включением `BACKEND_READY=true` эти сценарии нужно
  переписать под GitHub OAuth (или удалить).
- Cookie (`SameSite`/`Secure`) проверяются по заголовкам ответа, а не реальным браузером.
- Для нештатных ответов (404/405/500) формат ошибки не зафиксирован: контракт описывает только
  401/403, а общего обработчика ошибок MVC в backend пока нет.

## Как добавлять тесты

- **API**: создайте файл `api/specs/<название>.api.spec.ts` (имя файла — по-русски, суффикс
  `.api.spec.ts` обязателен: по нему Playwright относит файл к проекту `api`) и импортируйте
  `test`/`expect` из `api/fixtures`. Внутри доступны:
  - `api` — клиент с чистым cookie-jar: `api.get('/auth/me')` (под `/api/v1`),
    `api.rootGet('/health')` (от корня), `api.preflight(...)` (CORS),
    `api.csrf()`, `api.withSession(token)`;
  - `sessions` — `createUser()`, `createSession(user, { expiresInSeconds, revoked })`,
    `createActiveSession()`, `sessionExpiresAt(token)`; данные удаляются после теста.
- Название теста формулируйте так, чтобы было видно, **что проверяется и какой ожидается
  результат** (например: «С истёкшей сессией профиль недоступен — 401»); в конце в скобках —
  локальный идентификатор (`API-ME-06`) для трассируемости с тест-планом.
- Ожидания пишутся в спеке: статус, тело, заголовки, `res.setCookies`.
  Для отказов Spring Security используйте `expectSecurityError(res, AUTH_REQUIRED | FORBIDDEN)`,
  для JSON-тела — `expectJsonObject(res)`, для кэша — `expectNoStore(res)`.
- **E2E**: создайте файл `e2e/specs/<имя>.e2e.spec.ts`, взаимодействие со страницами — через
  Page Objects в `e2e/pages/`.
- Именование: суффикс `.api.spec.ts` / `.e2e.spec.ts` определяет проект запуска.

## Типовые проблемы

| Симптом | Что проверить |
| --- | --- |
| `backend недоступен по http://localhost:8080` | `npm run backend:up`, порт 8080 свободен, `API_URL` |
| `нет доступа к БД …` | `DB_*` в `tests/.env`, порт 5432 проброшен из контейнера, адрес `localhost`, а не `db` |
| `SQL error 42P01` / `23505` | схема БД устарела (примените Flyway) или конфликт уникального значения — это не проблема пароля |
| CORS-тесты падают на `FRONTEND_ORIGIN` | значение в `tests/.env` и в окружении backend должно совпадать |
| `Secure должен совпадать с SESSION_COOKIE_SECURE` | одинаковое значение в тестах и в backend (`false` для локального HTTP) |
| OAuth-callback ведёт не туда | `LOGIN_FAILURE_URL` в тестах должен совпадать с backend |
| backend не стартует: `database "autoreview" does not exist` | старый volume PostgreSQL: `docker compose down -v`, затем `npm run backend:up` |
| Тест помечен `x` / «expected failure» | это известный дефект backend из таблицы выше; после фикса уберите `test.fail` |
