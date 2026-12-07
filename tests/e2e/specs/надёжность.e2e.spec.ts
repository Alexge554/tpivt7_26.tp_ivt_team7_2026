import { randomUUID } from 'node:crypto';
import { expect, test } from '../fixtures';
import { RulesPage } from '../pages/rules-page';

const recommendations = {
  'REL-001': 'Логировать ошибку с контекстом',
  'REL-002': 'декларативную валидацию',
  'REL-003': 'try-with-resources',
  'REL-004': 'функцию очистки',
  'REL-005': 'цикл for...of с await',
  'REL-006': 'orElseThrow',
  'REL-007': 'Objects.equals',
};
const staticRules = Object.keys(recommendations).filter(id => id !== 'REL-002');

test('E2E-REL-01: семь правил открываются из каталога, карточки показывают рекомендации', async ({
  login, page,
}, testInfo) => {
  await login();
  const response = page.waitForResponse(res =>
    new URL(res.url()).pathname === '/api/v1/rules' && res.request().method() === 'GET'
  );
  const rules = new RulesPage(page);
  await page.goto('/#/rules');
  const catalogResponse = await response;
  expect(catalogResponse.ok()).toBe(true);
  const catalogue: { items: { id: string; available: boolean }[] } = await catalogResponse.json();
  const llmRule = catalogue.items.find(rule => rule.id === 'REL-002');
  expect(llmRule).toBeDefined();
  await rules.filter('category', 'Reliability');
  await expect(rules.rows.locator('.catalog-id')).toHaveText(Object.keys(recommendations));

  for (const [id, recommendation] of Object.entries(recommendations)) {
    await rules.openRule(id);
    await expect(rules.detail.locator('.rule-title-id')).toHaveText(id);
    await expect(rules.detail.getByText('Надёжность', { exact: true })).toBeVisible();
    await expect(rules.detail.getByText('Условия срабатывания', { exact: true })).toBeVisible();
    await expect(rules.detail.locator('.rule-recommendation-card')).toContainText(recommendation);
    if (id === 'REL-002') {
      await expect(rules.detail.locator('.rule-llm-banner')).toContainText(llmRule?.available
        ? 'Правило выполняется с LLM.'
        : 'LLM на сервере не настроена.');
      await testInfo.attach('rel-54-card', { body: await page.screenshot(), contentType: 'image/png' });
    }
    await rules.back();
    await expect(rules.catalog).toBeVisible();
  }
});

test('E2E-REL-02: выбор категории сохраняется в проекте и восстанавливается после перезагрузки', async ({
  login, page, dbPool, newCheck,
}, testInfo) => {
  const { user } = await login();
  const projectId = randomUUID();
  await dbPool.query(
    'insert into projects (id, owner_id, name, repo_full_name) values ($1, $2, $3, $4)',
    [projectId, user.id, 'Reliability fixture', 'example/reliability'],
  );
  const settingsPath = '/api/v1/projects/' + projectId + '/check-settings';
  const category = page.locator('#categories-list [data-category="Reliability"]');
  const toggle = category.getByRole('checkbox', { name: 'Надёжность', exact: true });
  const save = page.getByRole('button', { name: 'Сохранить в профиль проекта' }).first();
  const waitForSettings = (method: string) => page.waitForResponse(res =>
    new URL(res.url()).pathname === settingsPath && res.request().method() === method
  );

  try {
    await page.route(/\/pull-requests(?:\?|$)/, route => route.fulfill({ json: { items: [] } }));
    const initial = waitForSettings('GET');
    await page.goto('/');
    expect((await initial).ok()).toBe(true);
    await newCheck.openGroup('Reliability');
    await expect(category.locator('.rules-list input:checked')).toHaveCount(staticRules.length);
    await expect(category.getByRole('checkbox', { name: /REL-002/ })).toBeDisabled();

    for (const enabled of [false, true]) {
      await toggle.setChecked(enabled);
      const put = waitForSettings('PUT');
      await save.click();
      const saved = await put;
      expect(saved.ok()).toBe(true);
      expect(saved.request().postDataJSON().categories.includes('Reliability')).toBe(enabled);
      await expect(page.locator('#settings-saved')).toBeVisible();

      const reloaded = waitForSettings('GET');
      await page.reload();
      expect((await reloaded).ok()).toBe(true);
      await expect(toggle).toHaveJSProperty('checked', enabled);
      await newCheck.openGroup('Reliability');
      await expect(category.locator('.rules-list input:checked')).toHaveCount(enabled ? staticRules.length : 0);
      if (!enabled) {
        await category.scrollIntoViewIfNeeded();
        await testInfo.attach('rel-54-settings', { body: await page.screenshot(), contentType: 'image/png' });
      }
    }
  } finally {
    await dbPool.query('delete from projects where id = $1', [projectId]);
  }
});
