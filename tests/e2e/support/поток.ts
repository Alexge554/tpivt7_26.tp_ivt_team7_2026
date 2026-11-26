import { expect } from '@playwright/test';
import { App } from '../pages/app';
import { NewCheckPage } from '../pages/new-check-page';

/**
 * Выбирает демонстрационный проект/PR и запускает переход к отчёту.
 * Страница должна быть открыта с ?demo=1: анализ и отчёт берутся из ReportMock.
 * Это проверка интерфейса, а не анализа кода.
 */
export async function startAnalysis(app: App, newCheck: NewCheckPage): Promise<void> {
  await newCheck.selectPullRequest('shop-backend', '128');
  await expect(newCheck.totalRulesBadge).toBeVisible();
  await expect(newCheck.startCheckButton).toBeEnabled();
  await newCheck.start();

  await expect(app.analysisView).toBeVisible();
  await expect(app.reportView).toBeVisible({ timeout: 20_000 });
  await expect(app.page.locator('#report-table-body tr')).toHaveCount(6);
}
