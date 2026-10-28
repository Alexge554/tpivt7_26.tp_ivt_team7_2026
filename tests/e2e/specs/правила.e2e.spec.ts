import { expect, test } from '../fixtures';

/** Навигация по каталогу правил и карточке правила. */
test.describe('E2E: правила', () => {
  test('E2E-RULES-01: авторизованный пользователь открывает каталог правил', async ({
    app, header, authenticated,
  }) => {
    await expect(app.newCheckView).toBeVisible();

    await header.navRules.click();

    await expect(app.rulesCatalogView).toBeVisible();
    await expect(app.newCheckView).toBeHidden();
    await expect(header.navRules).toHaveClass(/active/);
    await expect(app.rulesCatalogView).toContainText('SEC-002');
  });

  test('E2E-RULES-02: из каталога открывается карточка правила и возвращается назад', async ({
    app, header, authenticated,
  }) => {
    await header.navRules.click();
    await app.rulesCatalogView.locator('.view-rule-btn').click();

    await expect(app.ruleDetailView).toBeVisible();
    await expect(app.rulesCatalogView).toBeHidden();
    await expect(app.ruleDetailView.locator('.rule-title'))
      .toHaveText('SEC-002 Конкатенация данных в SQL-запросе');
    await expect(app.ruleDetailView).toContainText('CWE-89');

    await app.ruleDetailView.locator('#rule-detail-back-btn').click();

    await expect(app.rulesCatalogView).toBeVisible();
    await expect(app.ruleDetailView).toBeHidden();
  });

  test('E2E-RULES-03: «Подробнее» в настройках проверки открывает то же правило', async ({
    app, authenticated, newCheck,
  }) => {
    const rule = app.newCheckView.locator('.rule-item').filter({ hasText: 'SEC-002' });

    await newCheck.openGroup('sec-rules-list');
    await rule.locator('.text-btn').click();

    await expect(app.ruleDetailView).toBeVisible();
    await expect(app.newCheckView).toBeHidden();
    await expect(app.ruleDetailView.locator('.rule-title'))
      .toHaveText('SEC-002 Конкатенация данных в SQL-запросе');

    await app.ruleDetailView.locator('#rule-detail-back-btn').click();
    await expect(app.rulesCatalogView).toBeVisible();
  });
});
