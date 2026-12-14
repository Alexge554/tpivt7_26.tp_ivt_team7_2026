import { expect, test } from '../fixtures';
import type { App } from '../pages/app';
import { RulesPage } from '../pages/rules-page';

async function reloadCatalog(app: App) {
  // Ждём первый каталог до подписки, иначе можно поймать ответ страницы, которую перезагружаем.
  await expect(app.newCheckView.locator('#categories-list .category-checkbox').first()).toBeVisible();
  const pending = app.page.waitForResponse(response =>
    new URL(response.url()).pathname === '/api/v1/rules' && response.request().method() === 'GET'
  );
  await app.reload('authenticated');
  const response = await pending;
  expect(response.ok()).toBe(true);
  return await response.json() as {
    total: number;
    items: { id: string; check_type: string; available: boolean }[];
  };
}

// Трассировка: «Тест-кейсы: Страница Правила», TC-RUL-01–17 (задача tpivt7_26-71).
// Авторизация настоящая, через сессию в БД. Каталог грузится из GET /api/v1/rules — см. TC-RUL-17.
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

  test('Фильтр LLM оставляет правила с LLM (TC-RUL-04)', async ({ page }) => {
    const rules = new RulesPage(page);
    await rules.open();
    await rules.filter('type', 'llm');
    await expect(rules.rows).toHaveCount(2);
    expect((await rules.rows.evaluateAll(rows => rows.map(row => row.getAttribute('data-rule')))).sort())
      .toEqual(['REL-002', 'SEC-003']);
    await expect(rules.rows.locator('.catalog-type')).toHaveText(['LLM', 'LLM']);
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

  test('Категория «Доступность» открывает шесть карточек с примерами и рекомендациями', async ({ page }) => {
    const recommendations = {
      'A11Y-001': 'alt',
      'A11Y-002': '<button>',
      'A11Y-003': 'htmlFor',
      'A11Y-004': 'aria-label',
      'A11Y-005': '<a href>',
      'A11Y-006': 'tabIndex={0}',
    };
    const rules = new RulesPage(page);
    await rules.open();
    await rules.filter('category', 'Accessibility');
    await expect(page.locator('#catalog-category option:checked')).toHaveText('Доступность');
    await expect(rules.rows.locator('.catalog-id')).toHaveText(Object.keys(recommendations));
    for (const [id, recommendation] of Object.entries(recommendations)) {
      await rules.openRule(id);
      await expect(rules.detail.locator('.rule-title-id')).toHaveText(id);
      await expect(rules.detail.getByText('Доступность', { exact: true })).toBeVisible();
      await expect(rules.detail.getByRole('heading', { name: 'Что проверяем' })).toBeVisible();
      await expect(rules.detail.locator('.example-box.bad code')).toHaveText(/</);
      await expect(rules.detail.locator('.example-box.good code')).toHaveText(/</);
      await expect(rules.detail.locator('.rule-recommendation-card')).toContainText(recommendation);
      await rules.back();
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
    const catalog = await reloadCatalog(app);
    expect(catalog.items.find(item => item.id === 'A11Y-001')).toMatchObject({
      category: 'Accessibility',
      platforms: ['react'],
      check_type: 'static',
      available: true,
    });
    expect(catalog.items.find(item => item.id === 'MNT-001')).toMatchObject({
      title: 'Высокая цикломатическая сложность',
      category: 'Maintainability',
      platforms: expect.arrayContaining(['java', 'ts_backend', 'react', 'angular']),
      default_severity: 'LOW',
      check_type: 'static',
      available: true,
    });

    const rules = new RulesPage(page);
    await rules.open();
    await expect(rules.rows.first()).toBeVisible();
    await expect(rules.rows).toHaveCount(catalog.total);
  });

  test('MNT-001 находится по коду и названию и открывается из каталога (TC-MNT-06)', async ({ page }) => {
    const rules = new RulesPage(page);
    const title = 'Высокая цикломатическая сложность';
    await rules.open();
    await rules.filter('category', 'Maintainability');

    for (const query of ['MNT-001', title]) {
      await rules.search.fill(query);
      await expect(rules.rows).toHaveCount(1);
      await expect(rules.rows.first()).toHaveAttribute('data-rule', 'MNT-001');
    }
    await expect(rules.status('MNT-001')).toHaveText('Выполняется');
    await rules.openRule('MNT-001');
    await expect(rules.detail.locator('.rule-title')).toContainText(title);
    for (const text of ['Сопровождаемость', 'Java', 'TS-бэкенд', 'React', 'Angular', 'LOW 16–20', 'MEDIUM от 21', 'INFO']) {
      await expect(rules.detail).toContainText(text);
    }
    await expect(rules.detail).toContainText(/11–15\s*—\s*LOW, от 16\s*—\s*MEDIUM/);
    await expect(rules.detail).toContainText(/сгенерированный код/i);
    await expect(rules.detail.locator('.example-box.bad code').first()).not.toBeEmpty();
    await expect(rules.detail.locator('.example-box.good code').first()).not.toBeEmpty();
    await expect(rules.detail.locator('.rule-recommendation-card')).toContainText(/ранние возвраты/i);
    const llmRole = rules.detail.locator('.rule-card').filter({
      has: page.getByRole('heading', { name: 'Роль LLM', exact: true }),
    });
    await expect(llmRole).toContainText(/статическую рекомендацию/i);
    await expect(llmRole).toContainText(/индивидуальная рекомендация от LLM.*запланирована после MVP/i);
    await test.info().attach('Карточка MNT-001', {
      body: await rules.detail.screenshot(), contentType: 'image/png',
    });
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

  // #44, #49: статус выполнения берётся из available в GET /api/v1/rules и совпадает в каталоге и карточке.
  test('Статус выполнения в каталоге и карточке совпадает с ответом бэкенда', async ({ page, app }) => {
    const catalog = await reloadCatalog(app);
    const expected = (id: string) => {
      const rule = catalog.items.find(item => item.id === id);
      if (!rule) throw new Error(`Нет правила ${id} в GET /api/v1/rules`);
      if (!rule.available) return 'Пока не выполняется';
      return rule.check_type === 'llm' ? 'Выполняется с LLM' : 'Выполняется';
    };

    const rules = new RulesPage(page);
    await rules.open();
    await expect(rules.rows.first()).toBeVisible();
    for (const id of ['SEC-001', 'SEC-006', 'SEC-003', 'PERF-001', 'A11Y-001']) {
      await expect(rules.status(id)).toHaveText(expected(id));
    }
    await rules.filter('status', 'ready');
    const ready = catalog.items.filter(rule => rule.available).length;
    await expect(rules.rows).toHaveCount(ready);
    await expect(page.locator('#catalog-ready-count')).toHaveText(String(ready));

    for (const id of ['SEC-001', 'SEC-006', 'PERF-001', 'A11Y-001']) {
      await page.goto(`/#/rules/${id}`);
      await expect(rules.detail.locator('.rule-status')).toHaveText(expected(id));
    }
  });

  test('Правила производительности есть в каталоге с карточками (#49)', async ({ page }) => {
    const rules = new RulesPage(page);
    await rules.open();
    await rules.filter('category', 'Performance');
    await expect(rules.rows).toHaveCount(6);
    await rules.openRule('PERF-001');
    for (const name of ['Что проверяем', 'Примеры', 'Условия срабатывания', 'Когда не срабатывает', 'Ограничения MVP', 'Рекомендация']) {
      await expect(rules.detail.getByRole('heading', { name, exact: true })).toBeVisible();
    }
    await expect(rules.detail.locator('.example-box.bad code').first()).toContainText('findById');
  });

  test('В настройках проверки статус выполнения берётся из execution_available', async ({ app, newCheck }) => {
    const catalog = await reloadCatalog(app);
    for (const category of ['Security', 'Performance'] as const) {
      await newCheck.openGroup(category);
    }
    for (const id of ['SEC-006', 'PERF-001']) {
      const rule = catalog.items.find(item => item.id === id);
      if (!rule) throw new Error(`Нет правила ${id} в GET /api/v1/rules`);
      const item = app.newCheckView.locator('.rule-item').filter({ hasText: rule.id });
      await expect(item).toBeVisible();
      const hint = item.locator('.rule-unavailable-hint');
      if (rule.available) await expect(hint).toHaveCount(0);
      else await expect(hint).toHaveText(/недоступно|пока не выполняется/);
    }
  });
});
