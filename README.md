# Авторевьюер кода

Сервис проверки Java и TypeScript: Java/Spring, Node.js/Express, React и Angular. Целевой MVP получает код из Pull Request на GitHub и выполняет **22 статических правила без LLM**. Ещё два правила, подтверждение замечаний и автоисправления с LLM относятся к следующему этапу.

В вебе предусмотрен сценарий: вход через GitHub → свой проект с привязанным репозиторием → выбор открытого или draft PR → выбор правил → анализ → JSON-отчёт. Гостевые запуски, загрузка файлов и ZIP в MVP не входят.

## Что реализовано

Backend на **Java 21, Spring Boot 3.5**, PostgreSQL 16 и Flyway: 13 сущностей и репозиториев, GitHub OAuth, серверные сессии, CSRF/CORS, профиль `/api/v1/me`, конфигурация `/api/v1/config`, диагностика зависимостей `/health` и общий формат ошибок. Миграции задают привязку проекта к репозиторию, PR-данные веб-анализов, типы проверок и каталог 24 правил.

Для выбора PR реализован `GET /api/v1/projects/{id}/pull-requests?q=`: открытые и draft PR, поиск по номеру/названию, до 100 результатов, свежие сверху. Backend проверяет владельца проекта, установку GitHub App и доступ к приватному репозиторию. [Настройка и контракт](core/docs/pull-requests.md).

Проекты, предпросмотр файлов PR, [запуск и отмена анализа](core/docs/analyses.md) с фоновым воркером и API отчёта реализованы. Выполняются все 22 статических правила; LLM-правила SEC-003 и REL-002 работают при включённой LLM. CLI и PR-бот пока не реализованы.

## Структура

| Каталог | Состояние |
|---|---|
| [core](core/README.md) | Реализованный backend и документация |
| [web](web/README.md) | Планируемый интерфейс React/TypeScript/Vite |
| [type-service](type-service/README.md) | Планируемый сервис типов TypeScript |
| [dataset](dataset/README.md) | Планируемый набор данных оценки качества |
| [deploy](deploy/README.md) | CD: GHCR, Docker Compose для стенда, cloud-init для Cloud.ru |
| [docs](docs/README.md) | Требования, решения и проверка соответствия |

## Docker Compose

Для запуска скопируйте `.env.example` в `.env` (если `.env` уже существует, добавьте в него отсутствующие переменные) и задайте пароль PostgreSQL и данные GitHub OAuth App. Значения `COMPOSE_DB_PASSWORD`, `COMPOSE_GITHUB_CLIENT_ID` и `COMPOSE_GITHUB_CLIENT_SECRET` используются корневым `docker-compose.yml`. Файл `.env` не добавляется в Git.

```powershell
docker compose up --build
```

Для уже созданного тома PostgreSQL укажите существующий пароль: изменение `COMPOSE_DB_PASSWORD` само по себе не меняет пароль пользователя в сохранённой базе.

Для облачного стенда используется отдельный [Compose и инструкция CD](deploy/README.md): после успешного CI в `master` образы публикуются в GHCR, а ВМ Cloud.ru получает обновления каждые две минуты.

Запуск и тестирование описаны в [core/README.md](core/README.md). Новые требования находятся в локальной папке `core/forAgent` (исключена из Git); реализованное поведение — в [документации backend](core/docs/api.md). Java остаётся версии 21 по решению владельца проекта.
