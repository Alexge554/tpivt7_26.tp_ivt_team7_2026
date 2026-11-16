# Web

Веб-интерфейс авторевьюера кода.

Назначение:
- Загрузка файлов и ZIP-архивов.
- Настройка проверок.
- Отображение прогресса анализа.
- Просмотр отчётов и замечаний.

## Запуск

Откройте `index.html` в браузере. Сборка не нужна. Перед открытием распакуйте архив: файлы подключаются по относительным путям.

## Структура

Код разбит по паттерну **Page Object**. Каждый экран — отдельный класс, который знает свои элементы (локаторы) и умеет выполнять свои действия. Страницы не обращаются к элементам друг друга, а связываются через `app.js`.

```
index.html
js/
  core/
    dom.js              — помощники: Dom.byId, Dom.escapeHtml
    base-page.js        — BasePage: корневой элемент, $(id), show(), hide()
    router.js           — Router: регистрирует страницы и показывает одну из них
  services/
    api.js              — Api: бэкенд (сессия, CSRF, настройки проверки, каталог правил) и имитация ещё не реализованных методов (анализ, отчёт)
    auth-store.js       — AuthStore: состояние входа и подписка на его изменения
  components/
    auth-modal.js       — AuthModal: окно входа, регистрации и сброса пароля
    header.js           — Header: шапка, меню, профиль, мобильное меню
  pages/
    new-check-page.js   — NewCheckPage: проект, файлы, правила, LLM, запуск
    analysis-page.js    — AnalysisPage: шаги и прогресс анализа
    report-page.js      — ReportPage: плашка, фильтры, таблица замечаний
    detail-page.js      — DetailPage: код, объяснение, diff, «пред./след.»
  app.js                — точка входа: создаёт объекты и связывает сценарий
css/
  base.css              — переменные, сброс, body
  layout.css            — контейнер, заголовки, баннеры, карточки, ссылка «назад»
  components/           — header, badges, controls (кнопки и поля), auth-modal
  pages/                — new-check, analysis, report, detail
  utilities.css         — .hidden, desktop/mobile-only, адаптивность (подключается последним)
```

## Сценарий

`NewCheckPage` → `onStartCheck` → `AnalysisPage.start()` → `onComplete` → `ReportPage.load()` → клик по строке → `DetailPage.open()`.

Гость при попытке загрузить файлы или запустить проверку видит `AuthModal`.

Настройки проверки в блоке «Что проверять» загружаются после входа: для проекта с
настоящим UUID — `GET /api/v1/projects/{id}/check-settings`, иначе значения по умолчанию
строятся из каталога `GET /api/v1/rules`. Параметр `?settings=error` показывает состояние
ошибки и кнопку повтора.

## Как добавить страницу

1. Добавьте `<section class="page-view hidden" id="view-...">` в `index.html`.
2. Создайте `js/pages/...-page.js` с классом `extends BasePage` и `super('view-...')`.
3. Подключите скрипт в `index.html` перед `app.js` и зарегистрируйте страницу: `router.register('имя', page)`.
4. Стили страницы положите в `css/pages/...css`.
