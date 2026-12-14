# Автотесты API и веб-интерфейса

Тесты запускаются через Playwright Test на TypeScript. Команды ниже выполняются из `tests/`.
[Тест-кейсы и результаты прогонов](https://github.com/Alexge554/tpivt7_26.tp_ivt_team7_2026/wiki/Тестирование) хранятся в Wiki.

## Быстрый старт

Используйте Node.js 22, как в CI. Для проверки типов, просмотра списка тестов и запуска
сценариев с полной подменой API достаточно выполнить следующие команды.

```bash
npm ci
npm run typecheck
npx playwright test --list
npx playwright install chromium
npm run test:e2e -- --workers=2 -g "E2E-PRFILES-|E2E-PROJECT-NAV-|E2E-REPORT-API-0[1-4]|E2E-FEEDBACK-|E2E-SUPPR-|E2E-QUALITY-"
```

Последняя команда проверяет файлы PR, переходы из меню проектов, интерфейс отчёта, отметки, подавления и страницу «Качество правил».
Эти сценарии подменяют ответы API через `page.route`. Playwright сам запускает
[статический сервер](scripts/serve-web.mjs) для `web/` или использует уже запущенный frontend.

## Запуск с backend и PostgreSQL

Используйте отдельную тестовую БД. Тесты создают и удаляют пользователей, сессии,
проекты и анализы. Перед запуском проверьте, что backend и тесты обращаются к одной БД.
Для локального запуска можно использовать [Docker Compose](../docker-compose.yml).

1. В корневом `.env` задайте `COMPOSE_DB_PASSWORD`, `COMPOSE_GITHUB_CLIENT_ID` и
   `COMPOSE_GITHUB_CLIENT_SECRET`. Для проверок без настоящего OAuth подходят тестовые
   значения, как в [Integration tests](../.github/workflows/integration.yml).
2. Скопируйте [tests/.env.example](.env.example) в `tests/.env`, если файла ещё нет.
   Для Compose укажите `DB_USERNAME=postgres`, в `DB_PASSWORD` запишите значение
   `COMPOSE_DB_PASSWORD`. Для `LOGIN_SUCCESS_URL` и `LOGIN_FAILURE_URL` задайте
   `http://localhost:3000/`. Изменения в `tests/.env` не меняют настройки backend.
3. Выполните `npm run backend:up`. Команда запускает БД и backend и ждёт ответа
   `GET /api/v1/config`. Если сервисы уже работают, сразу переходите к тестам.

| Команда | Что запускается |
| --- | --- |
| `npm test` | Оба проекта Playwright |
| `npm run test:api` | Файлы `api/specs/*.api.spec.ts` |
| `npm run test:e2e -- --workers=2` | Файлы `e2e/specs/*.e2e.spec.ts` |
| `npm run test:e2e -- правила` | Спецификация каталога и карточек правил |
| `npm run test:e2e -- -g "UI-AN-07"` | Один сценарий по идентификатору в названии |
| `npm run test:headed` / `npm run test:ui` | Запуск с видимым браузером / интерактивный режим |
| `npm run report` | HTML-отчёт последнего прогона |
| `npm run backend:down` | Остановка сервисов корневого Compose |

Текущий состав каждого набора можно посмотреть через `npm run test:api -- --list`
и `npm run test:e2e -- --list`. В списке видны и сценарии, которые могут быть пропущены.

### Настройка окружения

[Конфигурация](shared/config.ts) читает `tests/.env`. Переменные процесса имеют приоритет.

- Локальный frontend использует `API_URL=http://localhost:8080`. Значение задаётся
  в [web/js/config.js](../web/js/config.js). Для интеграционных E2E используйте
  `BASE_URL=http://localhost:3000` и такой же `FRONTEND_ORIGIN` у тестов и backend.
  Смешивание `localhost` и `127.0.0.1` мешает передаче cookie.
- Для локального HTTP задайте `SESSION_COOKIE_SECURE=false`. При запуске backend без
  Compose сверьте также адреса перенаправления OAuth. В ручном workflow используются
  `LOGIN_SUCCESS_URL=/health` и `LOGIN_FAILURE_URL=/login?error`.
- `DB_URL` указывается с машины тестов, например `postgresql://localhost:5432/autoreview`.
  Укажите роль и пароль в `DB_USERNAME` и `DB_PASSWORD`. Для подключения по SSL есть
  `DB_SSL`. Оставьте `DB_ALLOW_WRITES=false`. Защита разрешает запись на локальном
  хосте или в базу с `test` или `dev` в имени. Никогда не запускайте тесты на рабочей БД.

## Что проверяют наборы

| Файлы в `e2e/specs/` | Проверки и источник данных |
| --- | --- |
| `гость`, `сессия`, `выход` | Профиль, OAuth-редирект, cookie, CSRF и отзыв сессии через backend |
| `файлы-pr`, `переход-к-анализу` | Предпросмотр файлов и навигация с подменой HTTP-ответов |
| `правила`, `настройки-проверки`, `надёжность` | Каталог, карточки и настройки через backend. Для отдельных состояний используются параметры страницы или подмена запросов |
| `запуск-анализа` | HTTP-проверки `API-AN-*` и браузерные `UI-AN-*`. Состояния анализа готовятся в БД. Для `API-AN-05` нужен backend без доступа к тестовому репозиторию |
| `отчёт` | Реальная сессия и демонстрационные данные `?demo=1` для фильтров, карточки и экспорта |
| `отметки-и-качество` | Отметки в карточке, подавления проекта, статусы в отчёте и страница «Качество правил» с подменой API через `page.route` |
| `отчёт-api` | Сценарии 01–04 подменяют API. Сценарий 05 создаёт данные в БД и проверяет скачивание полного JSON с сервера |
| `производительность`, `сопровождаемость` | Каталог PERF доступен без PR. Проверки настроек и отчёта одного PR требуют GitHub App |

В `api/specs/` проверяются доступность сервиса, профиль, CORS, CSRF, OAuth, выход,
контракт OpenAPI, правила надёжности и доступности. Отдельные проверки требуют дополнительных настроек.

### Условные проверки

- **GitHub OAuth.** Для файла `вход-через-github-реальный.api.spec.ts` нужны Chromium,
  тестовый аккаунт и OAuth App с callback `http://localhost:8080/login/oauth2/code/github`.
  Проверьте конфигурацию командой `node scripts/github-login.mjs --check`, затем выполните
  `npm run oauth:login`. Состояние браузера сохраняется в `.auth/github.json`
  (`GITHUB_TEST_STORAGE_STATE`). Вход по `GITHUB_TEST_LOGIN` и `GITHUB_TEST_PASSWORD`
  доступен через `npm run oauth:login:auto`. Без аккаунта и сохранённой сессии тесты
  пропускаются. Не добавляйте в Git файлы с cookie и секретами.
- **API-REL-02 и API-A11Y-03–05.** Нужен backend с [локальной заглушкой GitHub](scripts/reliability-github-fixture.mjs)
  и `RELIABILITY_GITHUB_FIXTURE=1`, `A11Y_GITHUB_FIXTURE=1` у тестов. Заглушка обслуживает
  репозитории `fixture/reliability` (PR 54) и `fixture/accessibility` (PR 111). В ручном
  workflow окружение готовится автоматически для проекта `api`. Локальный запуск описан
  в [Wiki](https://github.com/Alexge554/tpivt7_26.tp_ivt_team7_2026/wiki/Тест-кейсы-Надёжность).
- **E2E-PERF-02 и TC-MNT-07–09.** Для каждой группы укажите в `tests/.env` URL открытого
  PR, числовой GitHub ID и логин участника репозитория. Для PERF это `PERF_TEST_PR`,
  `PERF_TEST_GITHUB_ID`, `PERF_TEST_GITHUB_LOGIN`. Для MNT используйте `MNT_TEST_PR`,
  `MNT_TEST_GITHUB_ID`, `MNT_TEST_GITHUB_LOGIN`. Нужен backend с доступом GitHub App
  к репозиторию и примеры из [qa/performance](../qa/performance) или
  [qa/maintainability](../qa/maintainability) в изменениях PR. Без URL тест пропускается.
  Если используете один GitHub ID, запускайте последовательно на чистой тестовой БД
  (`--workers=1`). В таблице `users` этот ID уникален.

## Результаты и CI

[CI](../.github/workflows/ci.yml) проверяет типы тестов. Для прогона Playwright откройте
[Integration tests](https://github.com/Alexge554/tpivt7_26.tp_ivt_team7_2026/actions/workflows/integration.yml),
выберите ветку и набор `api`, `e2e` или `all`. В артефактах `playwright-api-results`
и `playwright-e2e-results` сохраняются отчёты и журналы. Локально HTML-отчёт находится
в `playwright-report/`, JUnit и вложения в `test-results/`.

В отчёте различайте пропуски (`test.skip`) и ожидаемые падения (`test.fail`).
Ожидаемое падение входит в успешную сводку Playwright. Если такой тест неожиданно
прошёл, проверьте исправление и актуальность пометки.

| Пометки `test.fail` | Что проверяется |
| --- | --- |
| `API-OAUTH-05`, `API-CSRF-06`, `API-CONTRACT-05` | Страница ошибки входа, передача CSRF и контракт OpenAPI |
| `TC-RUL-13`, `TC-RUL-14`, `TC-RUL-15` | Прямой адрес каталога, доступ после выхода и мобильное меню |
| `E2E-REPORT-09` | Экспорт SARIF |

## Как добавить сценарий

Сохраните суффикс файла и импортируйте `test` и `expect` из фикстур своего набора.
В названии укажите ожидаемый результат и ID тест-кейса, если он есть в Wiki.

- [API](api/fixtures/index.ts) предоставляет HTTP-клиент `api` и фабрику сессий `sessions`.
- [E2E](e2e/fixtures/index.ts) предоставляет [объекты страниц](e2e/pages/), `login`
  для создания сессии без навигации, `authenticated` для входа с открытием приложения
  и `reportReady` для демонстрационного отчёта.
- Для [состояний анализа](e2e/fixtures/analysis.ts) используйте `createAnalysis`,
  для [работы с PR](e2e/fixtures/pull-request.ts) используйте `testForPullRequest`.
  Обе фикстуры удаляют созданные проекты вместе с их анализами после теста.
- Если все ответы API подменяются, используйте `test` из `@playwright/test`, как
  в [сценариях файлов PR](e2e/specs/файлы-pr.e2e.spec.ts).
