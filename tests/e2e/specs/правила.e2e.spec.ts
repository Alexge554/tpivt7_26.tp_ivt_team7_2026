import { expect, test } from '../fixtures';
import { RulesPage } from '../pages/rules-page';

// Трассировка: «Тест-кейсы: Страница Правила», TC-RUL-01–20 (задачи tpivt7_26-71 и #51).
// Авторизация настоящая, через сессию в БД. Каталог и карточки грузятся из GET /api/v1/rules.
test.describe('E2E: правила', () => {
  test.beforeEach(async ({ authenticated }) => { void authenticated; });

  test('Каталог открывается из меню (TC-RUL-01, E2E-RULES-01)', async ({ app, header, page }) => {
    await new RulesPage(page).open();
    await expect(app.rulesCatalogView).toBeVisible();
    await expect(app.newCheckView).toBeHidden();
    await expect(header.navRules).toHaveClass(/active/);
    await expect(page).toHaveURL(/#\/rules$/);
  });

  test('Таблица заполнена и счётчик соответствует строкам (TC-RUL-02)', async ({ page }) => {
    const rules = new RulesPage(page);
    await rules.open();
    await expect(rules.rows.first()).toBeVisible();
    const count = await rules.rows.count();
    expect(count).toBeGreaterThan(0);
    await expect(rules.count).toHaveText(`Показано ${count} из ${count} правил`);
  });

  for (const query of ['SEC-002', '  sec-002  ', 'Конкатенация данных']) {
    test(`Поиск «${query}» находит SEC-002 (TC-RUL-03)`, async ({ page }) => {
      const rules = new RulesPage(page);
      await rules.open();
      await rules.search.fill(query);
      await expect(rules.rows).toHaveCount(1);
      await expect(rules.rows.first()).toHaveAttribute('data-rule', 'SEC-002');
      await expect(rules.count).toHaveText(/Показано 1 из \d+ правил/);
    });
  }

  test('Фильтр LLM оставляет правила после MVP (TC-RUL-04)', async ({ page }) => {
    const rules = new RulesPage(page);
    await rules.open();
    await rules.filter('type', 'llm');
    await expect(rules.rows).toHaveCount(2);
    expect((await rules.rows.evaluateAll(rows => rows.map(row => row.getAttribute('data-rule')))).sort())
      .toEqual(['REL-002', 'SEC-003']);
    await expect(rules.rows.locator('.catalog-type')).toHaveText(['LLM · После MVP', 'LLM · После MVP']);
  });

  test('Ссылка открывает выбранную карточку (TC-RUL-05, E2E-RULES-02)', async ({ page, app }) => {
    const rules = new RulesPage(page);
    await rules.open();
    await rules.openRule('SEC-002');
    await expect(rules.detail).toBeVisible();
    await expect(app.rulesCatalogView).toBeHidden();
    await expect(page).toHaveURL(/#\/rules\/SEC-002$/);
  });

  test('Карточка содержит метаданные, примеры и рекомендацию (TC-RUL-06)', async ({ page }) => {
    await page.goto('/#/rules/SEC-002');
    const detail = new RulesPage(page).detail;
    await expect(detail.locator('.rule-title')).toHaveText('SEC-002 Конкатенация данных в SQL-запросе');
    await expect(detail.locator('.rule-severity')).toHaveText('HIGH');
    await expect(detail.getByRole('link', { name: 'CWE-89', exact: true })).toHaveAttribute('href', 'https://cwe.mitre.org/data/definitions/89.html');
    for (const name of ['Что проверяем', 'Примеры', 'Рекомендация']) {
      await expect(detail.getByRole('heading', { name, exact: true })).toBeVisible();
    }
    for (const kind of ['bad', 'good']) {
      const examples = detail.locator(`.example-box.${kind} code`);
      await expect(examples.first()).toBeVisible();
      for (const text of await examples.allTextContents()) expect(text.trim()).not.toBe('');
    }
  });

  test('Соседние правила доступны по навигации (TC-RUL-07)', async ({ page }) => {
    await page.goto('/#/rules/SEC-002');
    await page.locator('#rule-next-btn').click();
    await expect(page).toHaveURL(/#\/rules\/SEC-003$/);
    await expect(page.locator('.rule-title-id')).toHaveText('SEC-003');
    await expect(page.locator('.rule-llm-banner')).toBeVisible();
    await page.locator('#rule-prev-btn').click();
    await expect(page.locator('.rule-title-id')).toHaveText('SEC-002');
  });

  test('Возврат из карточки открывает каталог (TC-RUL-08)', async ({ page }) => {
    await page.goto('/#/rules/SEC-002');
    const rules = new RulesPage(page);
    await rules.back();
    await expect(rules.catalog).toBeVisible();
    await expect(rules.detail).toBeHidden();
    await expect(page).toHaveURL(/#\/rules$/);
  });

  test('Прямая ссылка открывает правило после проверки сессии (TC-RUL-09)', async ({ page, app }) => {
    await page.goto('/#/rules/SEC-009');
    await expect(page.locator('.rule-title-id')).toHaveText('SEC-009');
    await expect(app.ruleDetailView).toBeVisible();
    await expect(app.rulesCatalogView).toBeHidden();
  });

  test('Перезагрузка сохраняет открытый каталог (TC-RUL-10)', async ({ page }) => {
    const rules = new RulesPage(page);
    await rules.open();
    await expect(rules.rows.first()).toBeVisible();
    await page.reload();
    await expect(rules.catalog).toBeVisible();
    await expect(rules.rows.first()).toBeVisible();
    await expect(page).toHaveURL(/#\/rules$/);
  });

  test('Неизвестный ID показывает заглушку и позволяет вернуться (TC-RUL-11)', async ({ page }) => {
    await page.goto('/#/rules/ZZZ-999');
    await expect(page.locator('#rule-not-found')).toBeVisible();
    await expect(page.locator('#rule-not-found-title')).toHaveText('Правило ZZZ-999 не найдено');
    await expect(page.locator('#rule-detail-content')).toBeHidden();
    await new RulesPage(page).back();
    await expect(new RulesPage(page).catalog).toBeVisible();
  });

  test('Пустой поиск показывает сообщение, сброс восстанавливает таблицу (TC-RUL-12)', async ({ page }) => {
    const rules = new RulesPage(page);
    await rules.open();
    await rules.search.fill('фывапролдж');
    await expect(rules.empty).toBeVisible();
    await expect(rules.empty.getByRole('heading')).toHaveText('Правил не найдено');
    await expect(page.locator('#catalog-empty-text')).toContainText('фывапролдж');
    await expect(page.locator('#catalog-table-card')).toBeHidden();
    await page.locator('#catalog-empty-reset').click();
    await expect(rules.search).toHaveValue('');
    await expect(rules.empty).toBeHidden();
    await expect(rules.rows.first()).toBeVisible();
  });

  test('Прямой адрес /rules открывает каталог (TC-RUL-13)', async ({ page }) => {
    test.fail(true, 'D-01: нет SPA-fallback для /rules');
    await page.goto('/rules');
    await expect(new RulesPage(page).catalog).toBeVisible();
  });

  test('После выхода пункт правил скрыт или ведёт на вход (TC-RUL-14)', async ({ page, header, app }) => {
    await header.logout();
    await expect(app.guestView).toBeVisible();
    test.fail(true, 'D-06: гостю видна неработающая кнопка Правила');
    if (await header.navRules.isVisible()) {
      // Не уходим во внешний OAuth: фиксируем сам запрос навигации на backend.
      const redirects: string[] = [];
      await page.route('**/oauth2/authorization/github', async route => {
        redirects.push(route.request().url());
        await route.abort();
      });
      await header.navRules.click();
      await expect.poll(() => redirects.length).toBeGreaterThan(0);
    } else {
      await expect(header.navRules).toBeHidden();
    }
  });

  test('Мобильное меню открывает каталог и закрывается (TC-RUL-15)', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await page.locator('#mobile-menu-btn').click();
    await expect(page.locator('#mobile-drawer')).toBeVisible();
    test.fail(true, 'D-02: отсутствует обработчик мобильного пункта Правила');
    await page.locator('#mob-nav-rules').click();
    await expect(new RulesPage(page).catalog).toBeVisible();
    await expect(page.locator('#mobile-drawer')).toBeHidden();
  });

  test('Подробнее открывает новую вкладку, сохраняя настройки (TC-RUL-16, E2E-RULES-03)', async ({ page, app, newCheck, context }) => {
    await newCheck.openGroup('Security');
    const rule = app.newCheckView.locator('.rule-item').filter({ hasText: 'SEC-002' });
    const originalUrl = page.url();
    const checkbox = rule.locator('input[type=checkbox]');
    const checked = await checkbox.isChecked();
    const opened = context.waitForEvent('page');
    await rule.locator('.text-btn').click();
    const tab = await opened;
    try {
      await expect(tab).toHaveURL(/#\/rules\/SEC-002$/);
      await expect(tab.locator('.rule-title-id')).toHaveText('SEC-002');
      await expect(app.newCheckView).toBeVisible();
      await expect(page).toHaveURL(originalUrl);
      await expect(checkbox).toBeChecked({ checked });
    } finally { await tab.close(); }
  });

  test('Каталог запрашивает GET /api/v1/rules (TC-RUL-17)', async ({ page, app }) => {
    // Каталог кэширует успешный ответ, а панель настроек запрашивает его при загрузке
    // приложения: поэтому запрос наблюдаем на перезагрузке, до открытия каталога.
    const responsePromise = page.waitForResponse(response =>
      new URL(response.url()).pathname === '/api/v1/rules' && response.request().method() === 'GET'
    );
    await app.reload('authenticated');
    const response = await responsePromise;
    expect(response.ok()).toBe(true);
    const catalog: { total: number } = await response.json();

    const rules = new RulesPage(page);
    await rules.open();
    await expect(rules.rows.first()).toBeVisible();
    // Число строк совпадает с ответом API, а не с локальным снимком текстов
    await expect(rules.rows).toHaveCount(catalog.total);
  });

  test('Каталог показывает правила надёжности из backend (TC-RUL-18)', async ({ page }) => {
    const rules = new RulesPage(page);
    await rules.open();
    await expect(rules.rows.first()).toBeVisible();
    const row = (id: string) => rules.rows.filter({ hasText: id });
    await expect(row('REL-001').locator('.catalog-type')).toHaveText('Код');
    // REL-002 — LLM-правило после MVP (по макету «06 Каталог правил»)
    await expect(row('REL-002').locator('.catalog-type')).toHaveText('LLM · После MVP');
    await expect(page.locator('.catalog-group-name').filter({ hasText: 'Надёжность' })).toHaveCount(1);
  });

  test('Карточка REL-006 содержит метаданные и примеры (TC-RUL-19)', async ({ page }) => {
    await page.goto('/#/rules/REL-006');
    const detail = new RulesPage(page).detail;
    await expect(detail.locator('.rule-title-id')).toHaveText('REL-006');
    await expect(detail.locator('.rule-meta')).toContainText('Надёжность');
    await expect(detail.locator('.rule-type-badge')).toHaveText('Код · Статическая');
    await expect(detail.locator('.rule-mvp-line')).toContainText('Входит в MVP');
    for (const name of ['Что проверяем', 'Примеры', 'Условия срабатывания', 'Рекомендация']) {
      await expect(detail.getByRole('heading', { name, exact: true })).toBeVisible();
    }
    // Внутренние разделы спецификации на странице правила не показываются
    await expect(detail.getByRole('heading', { name: 'Пересечение с существующими инструментами', exact: true })).toHaveCount(0);
    await expect(detail.locator('.example-box.bad')).toHaveCount(2);
    await expect(detail.locator('.example-box.good')).toHaveCount(2);
  });

  test('Карточка REL-002 помечена как LLM-проверка после MVP (TC-RUL-20)', async ({ page }) => {
    await page.goto('/#/rules/REL-002');
    const detail = new RulesPage(page).detail;
    await expect(detail.locator('.rule-title-id')).toHaveText('REL-002');
    await expect(detail.locator('.rule-type-badge')).toHaveText('LLM · После MVP');
    await expect(detail.locator('.rule-llm-banner')).toContainText('В MVP это правило не выполняется');
    await expect(detail.locator('.rule-llm-banner')).toContainText('LLM появится после MVP');
    await expect(detail.getByRole('heading', { name: 'Примеры', exact: true })).toHaveCount(0);
  });

  test('Совместные фильтры и общий сброс восстанавливают список', async ({ page }) => {
    const rules = new RulesPage(page);
    await rules.open();
    await expect(rules.rows.first()).toBeVisible();
    const total = await rules.rows.count();
    await rules.filter('category', 'Security');
    await rules.filter('platform', 'java');
    await rules.filter('type', 'llm');
    await expect(rules.rows).toHaveCount(1);
    await expect(rules.rows.first()).toHaveAttribute('data-rule', 'SEC-003');
    await rules.search.fill('SEC-002');
    await expect(rules.empty).toBeVisible();
    await page.locator('#catalog-reset').click();
    await expect(rules.search).toHaveValue('');
    for (const kind of ['category', 'platform', 'type']) {
      await expect(page.locator(`#catalog-${kind}`)).toHaveValue('all');
    }
    await expect(rules.rows).toHaveCount(total);
  });

  test('Очистка поиска и Escape возвращают все правила', async ({ page }) => {
    const rules = new RulesPage(page);
    await rules.open();
    await expect(rules.rows.first()).toBeVisible();
    const total = await rules.rows.count();
    await rules.search.fill('SEC-002');
    await expect(rules.rows).toHaveCount(1);
    await page.locator('#catalog-search-clear').click();
    await expect(rules.search).toBeFocused();
    await expect(rules.rows).toHaveCount(total);
    await rules.search.fill('SEC-002');
    await rules.search.press('Escape');
    await expect(rules.search).toHaveValue('');
    await expect(rules.rows).toHaveCount(total);
  });

  test('Состояние загрузки показывает скелетон', async ({ page }) => {
    await page.goto('/?rules-state=loading#/rules');
    await expect(new RulesPage(page).catalog).toBeVisible();
    await expect(page.locator('.catalog-skeleton-row')).toHaveCount(5);
    await expect(page.locator('#catalog-table-footer')).toHaveText('Загружаем правила…');
    await expect(page.locator('#catalog-error')).toBeHidden();
  });

  test('Состояние ошибки предлагает повторить загрузку', async ({ page }) => {
    await page.goto('/?rules-state=error#/rules');
    await expect(page.locator('#catalog-error')).toBeVisible();
    await expect(page.locator('#catalog-table-card')).toBeHidden();
    // Убираем демонстрационный флаг без перезагрузки: повтор действительно должен загрузить данные.
    await page.evaluate(() => history.replaceState(null, '', '/#/rules'));
    await page.locator('#catalog-retry').click();
    await expect(page.locator('#catalog-error')).toBeHidden();
    await expect(new RulesPage(page).rows.first()).toBeVisible();
  });
});
