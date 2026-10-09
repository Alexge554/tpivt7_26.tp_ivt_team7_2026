# Tests

Автотесты авторевьюера: API и E2E на TypeScript (единый раннер Playwright Test).

## Структура

```
tests/
├── package.json            # отдельный npm-пакет (не связан с web/ и type-service/)
├── tsconfig.json           # strict-типизация, alias'ы @api/* и @e2e/*
├── playwright.config.ts    # проекты: api и e2e
├── .env.example            # шаблон переменных окружения
├── api/                    # API-тесты против core
│   ├── clients/            # обёртки над HTTP-клиентом (auth, базовый URL)
│   ├── fixtures/           # фикстуры (клиент, данные, очистка)
│   └── specs/              # сами тесты: *.api.spec.ts
└── e2e/                    # E2E-тесты веб-интерфейса
    ├── pages/              # Page Objects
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

```bash
npm test             # все тесты (api + e2e)
npm run test:api     # только API-тесты
npm run test:e2e     # только E2E-тесты
npm run test:headed  # в открытом браузере
npm run test:ui      # интерактивный UI-режим Playwright
npm run report       # открыть HTML-отчёт последнего прогона
npm run typecheck    # проверка типов без запуска тестов
```

Переменные окружения (см. `.env.example`):

| Переменная       | По умолчанию             | Назначение                          |
| ---------------- | ------------------------- | ----------------------------------- |
| `CORE_BASE_URL`  | `http://localhost:8080`   | адрес core для API-тестов           |
| `WEB_BASE_URL`   | `http://localhost:5173`   | адрес web-интерфейса для E2E-тестов |

### Автозапуск backend

В `playwright.config.ts` блок `webServer` закомментирован, пока тестов нет.
Когда появятся API-тесты, требующие запущенный core, раскомментируйте его —
Playwright сам поднимет backend через `mvn -f ../core/pom.xml spring-boot:run`.
До этого запускайте core вручном перед прогоном API-тестов.

## Как добавлять тесты

- **API**: создайте файл `api/specs/<имя>.api.spec.ts`, базовый URL берётся из
  `baseURL` проекта `api`. Общую логику (авторизация, заголовки) выносите в
  `api/clients/`, повторяемые данные и шаги — в `api/fixtures/`.
- **E2E**: создайте файл `e2e/specs/<имя>.e2e.spec.ts`, взаимодействие со
  страницами оформляйте через Page Objects в `e2e/pages/`, общие сценарии
  (логин и т.п.) — через фикстуры в `e2e/fixtures/`.
- Именование: суффикс `.api.spec.ts` / `.e2e.spec.ts` — он определяет, в каком
  проекте выполняется файл (каталоги `api/` и `e2e/` разделены в конфиге).

## Примеры

В `api/specs/example.api.spec.ts` и `e2e/specs/example.e2e.spec.ts` лежат
примеры, отключённые через `test.describe.skip` — они показывают формат тестов
и не участвуют в прогонах.
