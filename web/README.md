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
    api.js              — Api: имитация бэкенда (замечания отчёта, скачивание файла)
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

`NewCheckPage.start()` → `POST /api/v1/analyses` → адрес `#/analyses/:id` → `AnalysisPage.open()` опрашивает `GET /api/v1/analyses/{id}` раз в 3 секунды → при `completed` `ReportPage.open()` (`/findings`, `/findings/{id}`, `/report.json`) → клик по строке → `DetailPage.open()`.

На странице анализа «Отменить анализ» вызывает `POST /api/v1/analyses/{id}/cancel`, «Запустить снова» после ошибки отправляет новый `POST /analyses` с тем же проектом, PR и правилами. Статус анализа не содержит `settings`, поэтому правила запуска запоминаются в `sessionStorage` вкладки. Если анализ открыт по ссылке, повторный запуск берёт текущие настройки проверки проекта. Ошибки запуска, отмены и опроса показываются текстом из ответа API (`error.message`).

### Демо-режим

С параметром `?demo=1` анализ и отчёт берутся из `ReportMock` (`js/services/report-mock.js`), запросы к API анализа не отправляются. Так интерфейс можно показать без GitHub App, и в этом режиме работают e2e-тесты отчёта. Превью состояний доступны только вместе с ним: `?demo=1&analysis=failed`, `?demo=1&report=large`.

Гость при попытке загрузить файлы или запустить проверку видит `AuthModal`.

## Как добавить страницу

1. Добавьте `<section class="page-view hidden" id="view-...">` в `index.html`.
2. Создайте `js/pages/...-page.js` с классом `extends BasePage` и `super('view-...')`.
3. Подключите скрипт в `index.html` перед `app.js` и зарегистрируйте страницу: `router.register('имя', page)`.
4. Стили страницы положите в `css/pages/...css`.
