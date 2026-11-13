# Разработка и локальный запуск

[README](../README.md) · [Архитектура](architecture.md) · [Авторизация](authentication.md)

Все команды выполняются из `core`, если явно не указано другое. Для запуска нужны JDK 21, PostgreSQL 16 и параметры GitHub OAuth App. Maven установлен через Wrapper: отдельная установка Maven не требуется. Первый запуск может скачать Maven и зависимости.

## Подготовка PostgreSQL

Для новой установки подключитесь под административным пользователем:

```text
psql -h localhost -p 5432 -U postgres -d postgres
```

Если `psql` не находится в PATH, в Windows:

```powershell
& 'C:\Program Files\PostgreSQL\16\bin\psql.exe' -h localhost -p 5432 -U postgres -d postgres
```

В консоли `psql` создайте роль, задайте пароль и создайте базу:

```sql
CREATE ROLE autoreview_app LOGIN;
```

```text
\password autoreview_app
```

```sql
CREATE DATABASE autoreview OWNER autoreview_app;
```

```text
\q
```

Если база и роль уже существуют, повторять создание не нужно. Используйте их фактические адрес, порт и пароль.

`autoreview_app` — техническая роль PostgreSQL, от имени которой работают Flyway и приложение. Она не связана с пользовательской сущностью `User`. Администратор создает базу и роль; обычному приложению права SUPERUSER и CREATEDB не требуются.

В новой стандартной базе PostgreSQL 16 владелец базы управляет схемой `public` через `pg_database_owner`. Для существующей базы с измененными правами администратор может явно выдать доступ:

```text
\connect autoreview postgres
```

```sql
GRANT CONNECT ON DATABASE autoreview TO autoreview_app;
GRANT USAGE, CREATE ON SCHEMA public TO autoreview_app;
```

Порядок назначения владельца и прав описан в [документации PostgreSQL о CREATE DATABASE](https://www.postgresql.org/docs/16/sql-createdatabase.html) и [схемах](https://www.postgresql.org/docs/16/ddl-schemas.html).

## Конфигурация

Базовые настройки находятся в [src/main/resources/application.properties](../src/main/resources/application.properties). Корневой `application.properties` содержит только поясняющие комментарии. В текущем resources-файле заданы локальные значения подключения. Для своего окружения переопределяйте их стандартными SPRING_DATASOURCE_URL, SPRING_DATASOURCE_USERNAME и SPRING_DATASOURCE_PASSWORD; переменные DB_* из старого .env.example напрямую приложением не читаются. Перед запуском переименуйте эти три ключа в своём .env. Секреты OAuth передаются через окружение.

| Переменная | Значение |
|---|---|
| `SPRING_DATASOURCE_URL` | JDBC-адрес, например `jdbc:postgresql://localhost:5432/autoreview` |
| `SPRING_DATASOURCE_USERNAME` | Техническая роль, например `autoreview_app` |
| `SPRING_DATASOURCE_PASSWORD` | Пароль этой роли |
| `GITHUB_CLIENT_ID` | Client ID GitHub OAuth App |
| `GITHUB_CLIENT_SECRET` | Client secret GitHub OAuth App |

Остальные параметры cookie, CORS и перенаправлений приведены в [настройках авторизации](authentication.md#настройки-авторизации).

Для локального запуска через VS Code создайте `.env` из примера:

```powershell
Copy-Item -LiteralPath .env.example -Destination .env
```

Команду выполняют при первом создании файла. Если `.env` уже существует, отредактируйте его вместо повторного копирования. Замените `replace_me` своими параметрами. Для локального HTTP используется `SESSION_COOKIE_SECURE=false`, для HTTPS — `true`.

`.env` исключен из Git. Spring Boot и Maven сами этот файл не загружают: его читает выбранный инструмент запуска. Создание файла не задает переменные для команд текущего терминала.

Для локальной GitHub OAuth App callback должен быть `http://localhost:8080/login/oauth2/code/github`. Callback принимает результат OAuth; `LOGIN_SUCCESS_URL` задает страницу следующего перехода после создания сессии.

## Запуск через VS Code

Нужно расширение Debugger for Java из Extension Pack for Java. Если открыт весь монорепозиторий, конфигурация `.vscode/launch.json`:

```json
{
  "version": "0.2.0",
  "configurations": [
    {
      "type": "java",
      "name": "Запуск AutoReview",
      "request": "launch",
      "mainClass": "ru.ssau.autoreview.AutoreviewApplication",
      "cwd": "${workspaceFolder}/core",
      "envFile": "${workspaceFolder}/core/.env"
    }
  ]
}
```

Если конфигурации уже есть, добавьте объект в существующий массив. Если открыт только `core`, используйте `${workspaceFolder}` для `cwd` и `${workspaceFolder}/.env` для `envFile`.

Выберите «Запуск AutoReview» в Run and Debug. `F5` запускает с отладкой, `Ctrl+F5` — без нее. Загрузка `.env` действует для этой конфигурации Java, а не для команд терминала.

## Запуск из терминала

Задайте значения в том же окне, в котором запускаете Maven. Эти примеры не читают `.env`; замените значения параметров подключения и OAuth своими.

Windows PowerShell:

```powershell
$env:SPRING_DATASOURCE_URL = 'jdbc:postgresql://localhost:5432/autoreview'
$env:SPRING_DATASOURCE_USERNAME = 'autoreview_app'
$env:SPRING_DATASOURCE_PASSWORD = 'replace_me'
$env:GITHUB_CLIENT_ID = 'replace_me'
$env:GITHUB_CLIENT_SECRET = 'replace_me'
$env:SESSION_COOKIE_SECURE = 'false'
$env:LOGIN_SUCCESS_URL = '/health'
$env:LOGIN_FAILURE_URL = '/login?error'
.\mvnw.cmd spring-boot:run
```

Git Bash / Linux / macOS:

```bash
export SPRING_DATASOURCE_URL='jdbc:postgresql://localhost:5432/autoreview'
export SPRING_DATASOURCE_USERNAME='autoreview_app'
export SPRING_DATASOURCE_PASSWORD='replace_me'
export GITHUB_CLIENT_ID='replace_me'
export GITHUB_CLIENT_SECRET='replace_me'
export SESSION_COOKIE_SECURE='false'
export LOGIN_SUCCESS_URL='/health'
export LOGIN_FAILURE_URL='/login?error'
./mvnw spring-boot:run
```

Для отдельного frontend дополнительно задайте `FRONTEND_ORIGIN` и адреса переходов по [инструкции авторизации](authentication.md#настройки-авторизации).

После успешного запуска `/health` возвращает диагностику БД, очереди и сервиса типов. Только все компоненты up дают 200; ненастроенные или недоступные — 503. Задайте HEALTH_QUEUE_URL (postgresql или redis://host:6379) и TYPE_SERVICE_HEALTH_URL, когда соответствующие сервисы готовы. Локальный запуск одного backend без них ожидаемо не проходит readiness. Swagger UI доступен по `http://localhost:8080/swagger-ui.html`. Содержание и границы работающего API описаны в [api.md](api.md).

## Миграции

При запуске Flyway применяет миграции из [db/migration](../src/main/resources/db/migration), а Hibernate с `ddl-auto=validate` проверяет соответствие схемы сущностям. Отдельный запуск Flyway не нужен.

[V1__create_initial_schema.sql](../src/main/resources/db/migration/V1__create_initial_schema.sql) создает 13 таблиц приложения, ограничения, индексы и триггеры. Flyway создает таблицы внутри существующей базы; роль и базу нужно подготовить заранее.

В `psql` проверить результат можно так:

```sql
SELECT version, description, success
FROM flyway_schema_history
ORDER BY installed_rank;
```

```text
\dt public.*
```

Примененные миграции не редактируют: Flyway проверяет их контрольные суммы. Следующее изменение оформляется новым файлом, например `V4__next_change.sql`. Историю схемы ведут миграции; `ddl-auto=update` в текущей конфигурации не используется.

Первоначальная V1 предназначена для новой базы. Существующая схема без истории Flyway требует отдельного плана переноса. V2 приводит схему к PR-сценарию, V3 загружает каталог 24 правил. Подготовка старых данных описана в [migration-v2.md](migration-v2.md).

## Тесты

Быстрый набор не требует БД и настоящих GitHub-ключей:

```powershell
.\mvnw.cmd test
```

```bash
./mvnw test
```

В [pom.xml](../pom.xml) по умолчанию исключен JUnit-тег `postgres`. Быстрые проверки охватывают HTTP-авторизацию с подмененными репозиториями, сервис сессий, равенство сущностей и построение Hibernate-маппингов.

Для полного набора включите Maven-профиль `postgres-tests`. Создайте отдельную тестовую роль и базу под администратором PostgreSQL:

```sql
CREATE ROLE autoreview_test_app LOGIN;
```

```text
\password autoreview_test_app
```

```sql
CREATE DATABASE autoreview_test OWNER autoreview_test_app;
```

Затем из PowerShell:

```powershell
$env:TEST_DB_URL = 'jdbc:postgresql://localhost:5432/autoreview_test'
$env:TEST_DB_USERNAME = 'autoreview_test_app'
$env:TEST_DB_PASSWORD = 'replace_me'
.\mvnw.cmd test -Ppostgres-tests
```

Или из Bash:

```bash
export TEST_DB_URL='jdbc:postgresql://localhost:5432/autoreview_test'
export TEST_DB_USERNAME='autoreview_test_app'
export TEST_DB_PASSWORD='replace_me'
./mvnw test -Ppostgres-tests
```

Spring-профиль `test` использует [application-test.properties](../src/test/resources/application-test.properties): подключение задается через `TEST_DB_*`, OAuth-ключи фиктивные. При отсутствии тестовых переменных параметры `DB_*` приложения не подставляются. Полный профиль запускает как быстрые проверки, так и проверки PostgreSQL; он не создает сервер БД автоматически.

PostgreSQL-проверки охватывают запуск контекста с Flyway и Hibernate validate, upsert пользователя, сессии, вычисляемые поля, непрогруженные прокси, bulk UPDATE и хранение настроек проекта. Данные транзакционных тестов откатываются; миграции, выполненные при запуске контекста, этим откатом не отменяются. Поэтому нужна отдельная тестовая база.

[ProjectSettingsPersistenceTests](../src/test/java/ru/ssau/autoreview/ProjectSettingsPersistenceTests.java) проверяет сохранение и повторное чтение вложенного JSON, полную замену настроек, сохранение `{}`, отклонение `null`, отсутствие проекта и отказ в доступе к чужому проекту при чтении и сохранении. Flush и очистка persistence context позволяют проверить запись и последующую загрузку из PostgreSQL. Проверки допустимости параметров JSON пока не входят в реализацию.

Чтобы запустить только проверки настроек, после настройки той же отдельной БД и переменных `TEST_DB_*` выполните:

```powershell
.\mvnw.cmd test -Ppostgres-tests "-Dtest=ProjectSettingsPersistenceTests"
```

```bash
./mvnw test -Ppostgres-tests -Dtest=ProjectSettingsPersistenceTests
```

При наличии всех зависимостей в локальном Maven-кэше можно добавить `-o`. Результаты прогона формирует Surefire в `target/surefire-reports`; в CI сохраняйте их как артефакты. Количество тестов и история успешных прогонов не являются частью инструкции запуска.

Настоящий обмен OAuth и поведение cookie в браузере проверяются отдельно по [ручному сценарию](authentication.md#ручная-проверка).

## Типовые проблемы запуска

| Симптом | Что проверить |
|---|---|
| `database ... does not exist` | База создана до запуска и ее имя совпадает с JDBC-адресом |
| `permission denied to create database` | Базу создает администратор; технической роли достаточно владеть подготовленной базой |
| Подключение отклонено | PostgreSQL запущен, хост и порт верны |
| Ошибка пароля или доступа к схеме | Пароль роли, владельца базы и права на `public` |
| Не разрешаются переменные конфигурации | Переменные переданы запускаемому процессу; наличие `.env` само по себе недостаточно |
| Ошибка контрольной суммы Flyway | Примененная миграция не редактировалась; изменение оформлено новой миграцией |
| Отказ CORS или проблема cookie | Origin, протокол и параметры из [authentication.md](authentication.md) |


## Текущий стек и проверки нового контракта

Для чтения списка PR нужны отдельные параметры GitHub App: GITHUB_APP_ID и GITHUB_PRIVATE_KEY_PATH либо GITHUB_PRIVATE_KEY. OAuth Client ID/Secret продолжают отвечать только за вход. [Настройка, права и локальные тесты клиента](pull-requests.md).

Используется JDK 21; переход на Java 25 не требуется. Spring Boot — 3.5.16, Jackson 2, springdoc 2.10.0. При нескольких JDK задайте JAVA_HOME для текущего терминала, например `$env:JAVA_HOME = 'C:/Program Files/Java/jdk-21'`. Системные настройки Java менять не нужно.

AuthenticationHttpTests изолирует все используемые репозитории и диагностику зависимостей. MvpSchemaTests проверяет PR-анализ, отсутствие гостевого запуска в БД, неизменность репозитория, срок сессии и состав каталога. DependencyHealthServiceTests проверяет недоступную БД и необходимость успешных проверок зависимостей. Интеграционные тесты используют только отдельную TEST_DB_* базу.
