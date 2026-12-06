import { expect, test } from '../fixtures';

const categories = [
  'Безопасность',
  'Надёжность',
  'Производительность',
  'Сопровождаемость',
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
      `Категорий: ${enabledCategories} из ${categories.length} · правил: ${enabled.length} из ${staticRules.length}`
    );

    await newCheck.openGroup('Security');
    await newCheck.openGroup('Reliability');
    for (const id of ['SEC-003', 'REL-002']) {
      const checkbox = panel.getByRole('checkbox', { name: new RegExp(id) });
      await expect(checkbox).toBeVisible();
      await expect(checkbox).toBeDisabled();
      await expect(checkbox).not.toBeChecked();
    }

    // Категория «Надёжность»: REL-001 выбирается, REL-002 помечено как LLM после MVP
    const reliability = panel.locator('[data-category="Reliability"]');
    const ruleRow = (id: string) => reliability.locator('.rule-item').filter({ hasText: id });
    await expect(ruleRow('REL-001').locator('input[type=checkbox]')).toBeEnabled();
    await expect(ruleRow('REL-001').locator('.badge')).toHaveText('Код');
    await expect(ruleRow('REL-002').locator('.badge')).toHaveText('LLM · После MVP');
    await expect(ruleRow('REL-002').locator('.rule-unavailable-hint')).toHaveText('недоступно');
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
    expect(totalRules).toBeGreaterThan(1);

    // Клик по частично отмеченной категории также включает все её правила.
    if (!(await category.isChecked())) await category.click();
    await expect(category).toBeChecked();
    await expect(count).toHaveText(`Включено ${totalRules} из ${totalRules}`);
    const fullCategories = await panel.locator('.accordion-item:not(.category-off)').count();
    const fullRules = await panel.locator('.rules-list input:checked').count();
    const allRules = await panel.locator('.rules-list input:enabled').count();
    const allCategories = categories.length;
    const fullSelection = `Категорий: ${fullCategories} из ${allCategories} · правил: ${fullRules} из ${allRules}`;
    await expect(newCheck.totalRulesBadge).toHaveText(fullSelection);

    const rule = rules.first();
    await rule.uncheck();
    await expect(category).toHaveJSProperty('indeterminate', true);
    await expect(count).toHaveText(`Включено ${totalRules - 1} из ${totalRules}`);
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
    await expect(count).toHaveText(`Включено 0 из ${totalRules}`);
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
    await expect(newCheck.totalRulesBadge).toHaveText(/^Категорий: 0 из 4 · правил: 0 из \d+$/);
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
