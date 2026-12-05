# GitHub Actions: CI и ручные интеграционные тесты

Workflow `ci.yml` запускается при открытии или обновлении pull request, при push в `master` и вручную. Он собирает backend на Java 21 и выполняет Maven-тесты, включая профиль PostgreSQL, на отдельной временной PostgreSQL 16. Результаты тестов сохраняются в артефакт `backend-test-results`. Отдельные задания проверяют типы тестов и синтаксис JavaScript.

Для этих проверок секреты GitHub не нужны. Учётные данные PostgreSQL в workflow предназначены только для временного сервиса внутри CI.

После успешных `backend`, `test-types` и `frontend` job `publish` собирает Docker-образы backend/frontend и запускает их вместе с PostgreSQL. Проверяются сайт, API, конфигурация frontend, OAuth-редирект, HTTPS с тестовым сертификатом, перенаправление HTTP и путь ACME. Публичные сертификаты в CI не запрашиваются. Публикация проверенных образов в GHCR с тегами `latest` и SHA выполняется только для push в `master`. Используется встроенный `GITHUB_TOKEN` с правом `packages: write`. Публикации master выполняются по очереди; устаревший коммит пропускается. Настройка приватного GHCR, ВМ Cloud.ru и HTTPS описаны в [deploy/README.md](../../deploy/README.md).

При обновлении pull request предыдущий незавершённый CI для того же PR отменяется. Запуски по push в `master` и вручную выполняются независимо. На push в рабочую ветку срабатывает отдельный workflow `Secret scan`; полный CI запускается для её pull request. Проверка типов устанавливает зависимости без npm-аудита; отдельной проверки уязвимостей этот workflow не выполняет.

API- и E2E-тесты Playwright вынесены в `integration.yml`. У него только событие `workflow_dispatch`: push, открытие PR и расписание не запускают эти тесты.

Для ручного запуска:

1. Откройте GitHub → Actions → Integration tests → Run workflow.
2. Выберите ветку с проверяемым кодом.
3. Выберите `suite`: `all` — API и E2E, `api` — только API, `e2e` — только браузерные тесты.
4. Нажмите Run workflow. Отчёты и журнал backend появятся в Artifacts выбранного запуска (`playwright-api-results` и/или `playwright-e2e-results`).

Кнопка доступна после добавления `integration.yml` в основную ветку репозитория (сейчас `master`). Слияния только в промежуточную ветку недостаточно. Это [требование GitHub для workflow_dispatch](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow).

Проверки выполняются на GitHub-hosted runners с временными PostgreSQL 16 и backend. Для E2E устанавливается Chromium, а Playwright запускает статический сервер frontend. При выборе `all` API и E2E выполняются независимо, каждый со своей БД. ВМ Cloud.ru для этих тестов не используется и может быть выключена. Отчёты и журнал backend сохраняются даже при ошибке.

В ручном workflow используются фиктивные `GITHUB_CLIENT_ID` и `GITHUB_CLIENT_SECRET`: они нужны для запуска backend и проверки OAuth-редиректа. Реальный вход на GitHub не выполняется; четыре OAuth-теста без тестового аккаунта пропускаются. Сессии для остальных сценариев готовятся в тестовой БД. Известные ожидаемые падения отмечены `test.fail` и перечислены в [tests/README.md](../../tests/README.md).

Тесты используют актуальный контракт `/api/v1/me`. Ожидание старта backend обращается к `/api/v1/config`: `/health` может возвращать 503, пока очередь и сервис типов не настроены. Проверки Maven в автоматическом CI сохраняются; вручную запускаются именно наборы Playwright API и E2E.
