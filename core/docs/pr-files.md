# Предпросмотр файлов PR и исходники по SHA

Оба метода требуют действующую сессию и свой проект. Проверка владельца
завершается до сетевых запросов. Installation token ограничен репозиторием проекта;
для новых методов GitHub App нужны **Contents: read**, **Pull requests: read**,
**Metadata: read**. Список PR сохраняет прежние разрешения без Contents.

## Предпросмотр

`GET /api/v1/projects/{id}/pull-requests/{number}/files`

```json
{
  "repo": "acme/shop",
  "number": 7,
  "title": "Изменение проверки",
  "state": "open",
  "head_ref": "feature/check",
  "base_ref": "main",
  "head_sha": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
  "base_sha": "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
  "author": "developer",
  "updated_at": "2026-11-16T12:00:00Z",
  "totals": {"changed": 1, "to_check": 1, "skipped": {}},
  "files": [{
    "path": "src/Main.java",
    "previous_path": null,
    "change": "modified",
    "additions": 1,
    "deletions": 1,
    "size_bytes": 14,
    "platform": "java",
    "skip_reason": null,
    "blob_sha": "cccccccccccccccccccccccccccccccccccccccc",
    "changed_lines": [2]
  }]
}
```

SHA и размеры в примере условные. Возвращаются все файлы, не только первые 50.
Интерфейс показывает первые `limits.preview_files` и раскрывает остальные.
`totals.changed` считает все файлы, `to_check` — файлы без причины пропуска.
`totals.skipped` группирует причины в `not_java_ts`, `too_large`, `removed`, `service`;
нулевые группы могут отсутствовать. Пустой PR или отсутствие проверяемых файлов — 200.

`change`: added, modified, removed, renamed. Редкие GitHub-статусы copied,
changed, unchanged нормализуются в modified. `previous_path` сохраняет старое имя
переименованного файла. Для удалённых файлов размер и blob SHA равны null.

Пропускаются удалённые файлы, служебные каталоги, *.min.js, служебные файлы,
*.d.ts, неподдерживаемые расширения, симлинки и файлы больше 1 MiB (1 048 576 байт).
Переименование без изменения содержимого имеет причину `no_changes`.
Причины: removed, excluded, service_file, declaration_file, not_java_ts,
file_too_large, no_changes. .java получает платформу java, .tsx — react;
для .ts читается ближайший package.json из того же зафиксированного дерева:
@angular/core означает angular, react означает react, иначе ts_backend.
Манифесты кэшируются только в пределах текущего запроса.

`changed_lines` — отсортированные номера добавленных строк новой версии, начиная с 1.
Замена представлена удалением и добавлением, поэтому её новая строка включается.
Контекст и удалённые строки не включаются. Для пропущенных файлов список пуст.
Удаление строк без добавления даёт пустой список даже у проверяемого файла.
Это позволяет анализировать файл целиком, а замечания фильтровать по новым строкам.

## Получение исходника

`GET /api/v1/projects/{id}/pull-requests/{number}/files/source?head_sha=<40 hex>&path=<URL-encoded path>`

Возвращает `path`, `head_sha`, `blob_sha`, `size_bytes`, `platform`, полный `source`
и `changed_lines`. Принимается только путь проверяемого файла текущего PR, а не
произвольный путь репозитория. `head_sha` обязателен: устаревший предпросмотр
получает 409, после чего клиент должен заново загрузить список файлов.

Сервис повторно проверяет PR и получает blob SHA из дерева именно указанного
коммита. Байты читаются через Git blob API; SHA-1 проверяется с заголовком Git
`blob <size>\0`, размер сверяется с метаданными. Исходные LF/CRLF сохраняются.
Недопустимый UTF-8 и бинарные данные отклоняются с 422. Внешние raw/download URL
из ответа GitHub не используются; перенаправления отключены. Исходник не исполняется
и не сохраняется в БД или файловую систему.

## Целостность и ограничения

До и после пагинации проверяются head SHA, base SHA и число файлов.
Список файлов сверяется с blob SHA дерева. При изменении PR возвращается 409
`pull_request_changed`, частичный успешный ответ не выдаётся. Исторический PR после
смены head этот API не восстанавливает: для будущего анализа нужно сохранить снимок
на этапе запуска. Исходник уже закреплённого blob остаётся неизменным даже при
новом коммите во время его скачивания.

Лимит PR — 3000 файлов, страницы GitHub — по 100. Размер файла берётся из дерева
Git до скачивания. Вся операция, включая аутентификацию, ограничена общим
`autoreview.github.operation-timeout`; каждый HTTP-запрос — `request-timeout`,
ответ GitHub — 16 MiB. Усечённое recursive tree, отсутствующий/обрезанный patch,
несогласованные счётчики hunks или SHA/размер blob дают 502. Файлы, для которых
нельзя достоверно определить изменённые строки, не считаются успешно обработанными.
Локальная реконструкция отсутствующего diff пока не реализована.

Ошибки используют общий JSON `error`: 401 — нет сессии; 404 `not_found` — чужой
или отсутствующий проект; 404 `pull_request_not_found` — PR закрыт/не найден либо
путь отсутствует в PR; 409 `app_not_installed` — нет установки/доступа к репозиторию;
409 `pull_request_changed` — снимок устарел; 413 `pr_too_large` — превышен лимит;
422 `validation_error` — неверные аргументы или исходник пропущенного/неподдерживаемого
файла; 502 `github_unavailable` — таймаут, ошибка GitHub, неполные данные.
Оба успешных ответа имеют Cache-Control: no-store.

GitHub API: [файлы PR](https://docs.github.com/en/rest/pulls/pulls#list-pull-requests-files),
[Git blobs](https://docs.github.com/en/rest/git/blobs#get-a-blob).
