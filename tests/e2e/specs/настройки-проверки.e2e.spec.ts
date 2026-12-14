import { randomUUID } from 'node:crypto';
import { expect, test } from '../fixtures';
import { waitForApi } from '../fixtures/pull-request';

const categories = [
  'Безопасность',
  'Надёжность',
  'Производительность',
  'Сопровождаемость',
  'Доступность',
];

test.describe('E2E: настройки новой проверки', () => {
  test('Панель строится из каталога и блокирует LLM-правила', async ({ login, page, newCheck }) => {
    await login();
    const catalogResponse = page.waitForResponse(response =>
      new URL(response.url()).pathname === '/api/v1/rules' &&
      response.request().method() === 'GET'
    );
    await page.goto('/');
    const response = await catalogResponse;
    expect(response.ok()).toBe(true);
    const catalog: {
      items: { id: string; category: string; check_type: string; enabled_by_default: boolean }[];
    } =
      await response.json();
    const staticRules = catalog.items.filter(rule => rule.check_type === 'static');
    const enabled = staticRules.filter(rule => rule.enabled_by_default);
    const enabledCategories = new Set(enabled.map(rule => rule.category)).size;

    const panel = page.locator('#categories-list');
    await expect(panel.locator('.category-check strong')).toHaveText(categories);
    await expect(panel.locator('.rule-code')).toHaveCount(catalog.items.length);
    expect((await panel.locator('.rule-code').allTextContents()).sort())
      .toEqual(catalog.items.map(rule => rule.id).sort());
    await expect(newCheck.totalRulesBadge).toHaveText(
      `Категорий: ${enabledCategories} из ${categories.length} · правил: ${enabled.length} из ${catalog.items.length}`
    );

    await newCheck.openGroup('Security');
    await newCheck.openGroup('Reliability');
    for (const id of ['SEC-003', 'REL-002']) {
      const checkbox = panel.getByRole('checkbox', { name: new RegExp(id) });
      await expect(checkbox).toBeVisible();
      await expect(checkbox).toBeDisabled();
      await expect(checkbox).not.toBeChecked();
    }
  });

  test('Выбор «Доступности» сохраняется в профиле проекта после перезагрузки', async ({
    login, page, dbPool, newCheck,
  }) => {
    const { user } = await login();
    const projectId = randomUUID();
    const path = `/projects/${projectId}/check-settings`;
    const group = page.locator('#categories-list [data-category="Accessibility"]');
    const toggle = group.getByRole('checkbox', { name: 'Доступность', exact: true });
    await dbPool.query(
      'insert into projects (id, owner_id, name, repo_full_name) values ($1, $2, $3, $4)',
      [projectId, user.id, 'Accessibility fixture', 'example/accessibility'],
    );
    try {
      await page.route(/\/pull-requests(?:\?|$)/, route => route.fulfill({ json: { items: [] } }));
      await page.goto('/');
      await expect(toggle).toBeChecked();
      for (const enabled of [false, true]) {
        await toggle.setChecked(enabled);
        const saved = waitForApi(page, path, 'PUT');
        await page.locator('#save-settings-btn').click();
        const response = await saved;
        expect(response.ok()).toBe(true);
        expect(response.request().postDataJSON().categories.includes('Accessibility')).toBe(enabled);

        const reloaded = waitForApi(page, path);
        await page.reload();
        expect((await reloaded).ok()).toBe(true);
        await expect(toggle).toBeChecked({ checked: enabled });
        await newCheck.openGroup('Accessibility');
        await expect(group.locator('.rules-list input:enabled')).toHaveCount(6);
        await expect(group.locator('.rules-list input:checked')).toHaveCount(enabled ? 6 : 0);
      }
    } finally {
      await dbPool.query('delete from projects where id = $1 and owner_id = $2', [projectId, user.id]);
    }
  });

  test('На узком экране ссылки «Подробнее» помещаются в строках правил доступности', async ({
    authenticated, page, newCheck,
  }) => {
    void authenticated;
    await page.setViewportSize({ width: 390, height: 844 });
    await newCheck.openGroup('Accessibility');
    const items = page.locator('#categories-list [data-category="Accessibility"] .rule-item');
    await expect(items.getByRole('link', { name: 'Подробнее' })).toHaveCount(6);
    expect(await items.evaluateAll(rows => rows.every(row => row.scrollWidth <= row.clientWidth))).toBe(true);
    const popup = page.waitForEvent('popup');
    await items.filter({ hasText: 'A11Y-002' }).getByRole('link').click();
    const card = await popup;
    try {
      await expect(card.locator('.rule-title-id')).toHaveText('A11Y-002');
      await expect(card.locator('.rule-recommendation-card')).toContainText('<button>');
    } finally {
      await card.close();
    }
  });

  test('Чекбоксы правила и категории синхронизируют выбор и счётчики', async ({
    authenticated, page, newCheck,
  }) => {
    void authenticated;
    await newCheck.openGroup('Security');
    const panel = page.locator('#categories-list');
    const group = panel.locator('[data-category="Security"]');
    const category = group.getByRole('checkbox', { name: 'Безопасность', exact: true });
    const rules = group.locator('.rules-list input:enabled');
    const count = group.locator('.accordion-subtext');
    const totalRules = await rules.count();
    // В подписи категории учитываются все правила, включая LLM-правило SEC-003
    const allCategoryRules = await group.locator('.rules-list input').count();
    expect(totalRules).toBeGreaterThan(1);

    // Клик по частично отмеченной категории также включает все её правила.
    if (!(await category.isChecked())) await category.click();
    await expect(category).toBeChecked();
    await expect(count).toHaveText(`Включено ${totalRules} из ${allCategoryRules}`);
    const fullCategories = await panel.locator('.accordion-item:not(.category-off)').count();
    const fullRules = await panel.locator('.rules-list input:checked').count();
    const allRules = await panel.locator('.rules-list input').count();
    const allCategories = categories.length;
    const fullSelection = `Категорий: ${fullCategories} из ${allCategories} · правил: ${fullRules} из ${allRules}`;
    await expect(newCheck.totalRulesBadge).toHaveText(fullSelection);

    const rule = rules.first();
    await rule.uncheck();
    await expect(category).toHaveJSProperty('indeterminate', true);
    await expect(count).toHaveText(`Включено ${totalRules - 1} из ${allCategoryRules}`);
    await expect(newCheck.totalRulesBadge)
      .toHaveText(`Категорий: ${fullCategories} из ${allCategories} · правил: ${fullRules - 1} из ${allRules}`);

    await rule.check();
    await expect(category).toHaveJSProperty('indeterminate', false);
    await expect(category).toBeChecked();
    await expect(newCheck.totalRulesBadge).toHaveText(fullSelection);
    const title = group.locator('.category-check strong');
    const activeColor = await title.evaluate(element => getComputedStyle(element).color);

    await category.uncheck();
    await expect(group).toHaveClass(/\bcategory-off\b/);
    await expect(title).not.toHaveCSS('color', activeColor);
    await expect(group.locator('.rules-list input:checked')).toHaveCount(0);
    await expect(count).toHaveText(`Включено 0 из ${allCategoryRules}`);
    await expect(newCheck.totalRulesBadge).toHaveText(
      `Категорий: ${fullCategories - 1} из ${allCategories} · правил: ${fullRules - totalRules} из ${allRules}`
    );

    await category.check();
    await expect(group).not.toHaveClass(/\bcategory-off\b/);
    await expect(title).toHaveCSS('color', activeColor);
    await expect(group.locator('.rules-list input:checked')).toHaveCount(totalRules);
    await expect(group.getByRole('checkbox', { name: /SEC-003/ })).not.toBeChecked();
    await expect(newCheck.totalRulesBadge).toHaveText(fullSelection);
  });

  test('Пустой выбор показывает предупреждение, повторный выбор скрывает его', async ({
    authenticated, page, newCheck,
  }) => {
    void authenticated;
    const groups = page.locator('#categories-list');
    await expect(groups.locator('.category-checkbox')).toHaveCount(categories.length);
    const selected = groups.locator('.accordion-item:not(.category-off) .category-checkbox');
    const selectedCount = await selected.count();
    expect(selectedCount).toBeGreaterThan(0);
    for (let index = 0; index < selectedCount; index++) {
      const checkbox = selected.first();
      if (await checkbox.evaluate(element => (element as HTMLInputElement).indeterminate)) {
        await checkbox.check();
      }
      await checkbox.uncheck();
    }

    const warning = page.locator('#settings-none-selected');
    await expect(warning).toBeVisible();
    await expect(warning).toContainText('Выберите хотя бы одну категорию или правило');
    const ruleCount = await groups.locator('.rule-code').count();
    await expect(newCheck.totalRulesBadge).toHaveText(`Категорий: 0 из ${categories.length} · правил: 0 из ${ruleCount}`);
    await groups.locator('.category-checkbox:enabled').first().check();
    await expect(warning).toBeHidden();
  });

  test('До ответа каталога отображается загрузка', async ({ login, page, newCheck }) => {
    await login();
    let releaseResponse!: () => void;
    const responseGate = new Promise<void>(resolve => { releaseResponse = resolve; });
    await page.route('**/api/v1/rules', async route => {
      await responseGate;
      await route.continue();
    });
    try {
      await page.goto('/');
      await expect(page.getByText('Загрузка настроек проверки…')).toBeVisible();
      await expect(page.locator('#categories-list .accordion-item')).toHaveCount(0);
      await expect(newCheck.totalRulesBadge).toBeHidden();
    } finally {
      releaseResponse();
    }
    await expect(page.getByText('Загрузка настроек проверки…')).toBeHidden();
    await expect(page.locator('#categories-list .accordion-item')).toHaveCount(categories.length);
  });

  test('Параметр settings=error показывает ошибку, кнопка повторно загружает настройки', async ({
    login, page, newCheck,
  }) => {
    await login();
    await page.goto('/?settings=error');
    const error = page.locator('#settings-error');
    const retry = error.getByRole('button', { name: 'Повторить' });
    await expect(error).toBeVisible();
    await expect(newCheck.totalRulesBadge).toBeHidden();
    await retry.click();
    await expect(error).toBeVisible();

    await page.evaluate(() => {
      const url = new URL(window.location.href);
      url.searchParams.delete('settings');
      history.replaceState(null, '', url);
    });
    await retry.click();
    await expect(error).toBeHidden();
    await expect(page.locator('#categories-list .category-check strong')).toHaveText(categories);
    await expect(newCheck.totalRulesBadge).toBeVisible();
  });
});
