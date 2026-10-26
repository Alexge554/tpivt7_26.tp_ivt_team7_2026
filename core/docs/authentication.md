# Авторизация и интеграция frontend

[README](../README.md) · [API](api.md) · [Разработка](development.md)

Вход — через GitHub OAuth App. Первый вход создаёт пользователя, повторный обновляет профиль через upsert по числовому GitHub ID. Чтение списка PR использует отдельный GitHub App: JWT и installation token. OAuth-токен пользователя для этого не требуется. Публикация комментариев и PR-бот ещё не реализованы. [Настройка App](pull-requests.md).

## Сценарий входа

1. Браузер открывает `/oauth2/authorization/github?next=<внутренний адрес>`; используйте `encodeURIComponent` для значения параметра.
2. `next` сохраняется в той же временной HttpSession, что и OAuth state. Spring Security направляет браузер на GitHub.
3. Callback приходит на `/login/oauth2/code/github`. После успеха создаётся сессия приложения, временная OAuth-сессия уничтожается.
4. Выполняется переход на `next`; если его нет — на `LOGIN_SUCCESS_URL`. Некорректный `next` заменяется на `/`.

Можно передать `next` сначала на `/login`. При абсолютном настроенном `LOGIN_SUCCESS_URL` внутренний `next` разрешается относительно этого доверенного frontend-адреса. Клиентский параметр не меняет origin. Внешние адреса, `//`, обратная косая черта, управляющие символы и процентное кодирование внутри уже декодированного `next` отвергаются. Для обычных маршрутов с UUID и фильтрами это сохраняет исходный путь; сложные повторно кодированные адреса возвращаются на `/`.

Ошибка OAuth уничтожает временную сессию и ведёт на `LOGIN_FAILURE_URL`. Повторный вход после ошибки начинается заново.

## Сессия приложения

Токен — 32 случайных байта SecureRandom, передаваемые в cookie `autoreview_session`. БД хранит SHA-256. Срок — 14 дней без автоматического продления. Проверяются формат, отсутствие отзыва и срок действия. Сохранённый SecurityContext обычной HttpSession не заменяет проверку БД.

Cookie: HttpOnly, Path=/, SameSite=Lax; Secure включён по умолчанию, для локального HTTP можно задать `SESSION_COOKIE_SECURE=false`. Выход отзывает текущую сессию и очищает cookie; другие сессии сохраняются.

## Профиль

`GET /api/v1/me` возвращает `200 {"user":null}` гостю и объект профиля внутри `user` после входа. У объекта поля `id`, `login`, `name`, `avatar_url`; два последних могут быть null. Ответ имеет `Cache-Control: no-store`. Для остальных защищённых бизнес-запросов отсутствие сессии означает 401.

## CSRF и CORS

`GET /api/v1/auth/csrf` публично возвращает `{"token":"...","header_name":"X-XSRF-TOKEN"}`. Перед POST, PUT, PATCH и DELETE передавайте именно токен из JSON в указанный заголовок. Cookie `XSRF-TOKEN` имеет HttpOnly, читать её из JavaScript не нужно. Получайте свежий CSRF после входа и выхода.

```javascript
const api = "http://localhost:8080";
const { user } = await fetch(`${api}/api/v1/me`, {
  credentials: "include"
}).then(response => response.json());

const csrf = await fetch(`${api}/api/v1/auth/csrf`, {
  credentials: "include"
}).then(response => response.json());

const response = await fetch(`${api}/api/v1/auth/logout`, {
  method: "POST",
  credentials: "include",
  headers: { [csrf.header_name]: csrf.token }
});
// После 204 обновить профиль; он вернёт user: null.
```

Без корректного CSRF выход возвращает 403; повторный выход с корректным CSRF — 204. Будущий вебхук освобождён от браузерного CSRF, но обязан проверять подпись GitHub.

CORS разрешает `FRONTEND_ORIGIN` с cookie, методы GET/POST/PUT/PATCH/DELETE/OPTIONS и заголовки Content-Type, X-XSRF-TOKEN. OPTIONS обрабатывается до входа. Пустой origin не разрешает междоменные запросы. CORS не снимает ограничения SameSite: для production предпочтительны общий origin или HTTPS-поддомены одного сайта.

## Настройки авторизации

| Переменная | Назначение |
|---|---|
| `GITHUB_CLIENT_ID`, `GITHUB_CLIENT_SECRET` | OAuth App, не GitHub App |
| `SESSION_COOKIE_SECURE` | true по умолчанию, false только для локального HTTP |
| `FRONTEND_ORIGIN` | Один origin без пути, например http://localhost:5173 |
| `LOGIN_SUCCESS_URL` | Доверенный адрес по умолчанию после входа; по умолчанию `/` |
| `LOGIN_FAILURE_URL` | Адрес после ошибки; по умолчанию `/login?error` |

Callback локального GitHub OAuth App: `http://localhost:8080/login/oauth2/code/github`. Для входа нужна навигация браузера, а не fetch.
