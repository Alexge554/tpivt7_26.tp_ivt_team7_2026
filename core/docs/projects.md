# Проекты и доступные репозитории

[README](../README.md) · [API](api.md) · [Выбор PR](pull-requests.md)

Основание: «3. API», раздел «Проекты и Pull Request»; «11. Новая проверка: требования» — блок «Проект и Pull Request», форма «Новый проект».

## Методы

| Метод | Что делает |
|---|---|
| `GET /api/v1/github/repositories` | Репозитории для формы нового проекта и ссылка «Подключить ещё» |
| `GET /api/v1/projects` | Свои проекты для списка «Проект» |
| `POST /api/v1/projects` | Создание проекта с привязкой к репозиторию |

Все методы требуют сессию (иначе 401 `auth_required`), `POST` — ещё и CSRF-токен (иначе 403). Ответы — `Cache-Control: no-store`. Ошибки — в общей оболочке `error.code/message/details`.

## GET /github/repositories

```json
{"items":[{"full_name":"acme/shop-backend","private":true}],"install_url":"https://github.com/apps/<app>/installations/new"}
```

Как собирается список:

1. JWT GitHub App → `GET /app`: из `html_url` строится `install_url` (`…/installations/new`).
2. `GET /app/installations` — все установки App; приостановленные пропускаются.
3. Для каждой установки — installation token только с `metadata: read`, затем `GET /installation/repositories`.
4. Репозиторий попадает в список, если пользователь — его владелец (совпадает числовой GitHub ID владельца) или GitHub подтверждает право `read` и выше через `GET /repos/{repo}/collaborators/{login}/permission` с совпадением числового ID пользователя.

Сортировка — по `full_name` без учёта регистра, не больше 100 элементов. Пустой список — 200, а не ошибка: фронтенд показывает подсказку и ссылку `install_url`. Токены не сохраняются и не попадают в ответы и логи.

Для публичного репозитория GitHub может вернуть право `read` любому пользователю, поэтому публичные репозитории из установок App видны всем. Для MVP это допустимо: App ставит только команда.

## GET /projects

Параметры: `q` — подстрока названия без учёта регистра, до 100 символов (символы `%`, `_` ищутся буквально); `page` — с 1; `page_size` — 1–100, по умолчанию 50. Нарушение — 422 `validation_error`.

```json
{"items":[{"id":"c1d2e3f4-0000-4000-8000-000000000001","name":"shop-backend","repo_full_name":"acme/shop-backend","last_analysis_at":"2026-10-05T14:31:00Z","created_at":"2026-10-01T09:00:00Z"}],"total":1,"page":1,"page_size":50}
```

Порядок: `last_analysis_at` по убыванию, проекты без анализов — в конце, между собой новые сверху. Видны только свои проекты.

## POST /projects

```json
{"name":"shop-backend","repo_full_name":"acme/shop-backend"}
```

Порядок обработки:

1. Валидация тела: `name` не пустое и не длиннее 100 символов, `repo_full_name` — `owner/repo`. Иначе 422, `details.fields[].path` — `name` или `repo_full_name`.
2. Пробелы по краям названия обрезаются. Если у пользователя уже есть проект с таким названием без учёта регистра — 409 `conflict`, `details.fields[0].path = "name"`, GitHub не вызывается.
3. Проверка репозитория в GitHub вне транзакции БД: App установлен и не приостановлен, пользователь — владелец или имеет право `read` и выше. Иначе 409 `app_not_installed`. Сбой GitHub — 502 `github_unavailable`.
4. Запись в короткой транзакции с повторной проверкой названия. Гонку двух одинаковых запросов ловит уникальный индекс `uk_projects_owner_name` — ответ тоже 409 `conflict`.

Сохраняется каноническое `full_name` из GitHub (регистр букв как на GitHub). Ответ — 201, `Location: /api/v1/projects/{id}`, тело как элемент списка. Репозиторий проекта потом не меняется (триггер в БД).

## Проверки

- `GithubRepositoryClientTests` — GitHub подменён локальным HTTP-сервером: свой и чужой репозиторий, право другого аккаунта, приостановленная установка, вторая страница, сбои GitHub, каноническое имя, токен с одним репозиторием.
- `ProjectServiceTests` — порядок проверок, дубль без вызова GitHub, гонка уникального индекса, экранирование поиска, параметры страниц.
- `ProjectControllerTests` — HTTP-контракт: 200/201/401/403/409/422/502, `Location`, поля в snake_case.
- `ProjectApiPersistenceTests` (тег `postgres`) — поиск и сортировка на PostgreSQL, дубль без учёта регистра.
