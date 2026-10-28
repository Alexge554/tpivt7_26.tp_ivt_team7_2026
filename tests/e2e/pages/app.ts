import { expect, Locator, Page, Response } from '@playwright/test';
import { config } from '../../shared/config';

export type AuthState = 'guest' | 'authenticated';

export interface BootResult {
  /** Ответ backend на стартовый GET /api/v1/auth/me */
  me: Response;
  /** Ответ GET /api/v1/auth/csrf — frontend запрашивает его после успешного входа */
  csrf?: Response;
}

/**
 * Само приложение: экраны и запуск.
 *
 * Старт детерминирован: тест ждёт ответ /auth/me и отметку data-app-ready, которую
 * app.js ставит после проверки сессии. Без этого гостевая страница видна ещё до
 * ответа backend, и проверка «остался гостем» могла бы пройти раньше времени.
 */
export class App {
  readonly page: Page;
  readonly guestView: Locator;
  readonly newCheckView: Locator;
  readonly analysisView: Locator;
  readonly reportView: Locator;
  readonly detailView: Locator;
  readonly rulesCatalogView: Locator;
  readonly ruleDetailView: Locator;

  constructor(page: Page) {
    this.page = page;
    this.guestView = page.locator('#view-guest-login');
    this.newCheckView = page.locator('#view-new-check');
    this.analysisView = page.locator('#view-analysis');
    this.reportView = page.locator('#view-report');
    this.detailView = page.locator('#view-detail');
    this.rulesCatalogView = page.locator('#view-rules-catalog');
    this.ruleDetailView = page.locator('#view-rule-detail');
  }

  /** Открыть приложение и дождаться завершения проверки сессии. */
  open(state: AuthState): Promise<BootResult> {
    return this.boot(() => this.page.goto('/'), state);
  }

  /** Перезагрузить страницу и снова дождаться проверки сессии. */
  reload(state: AuthState): Promise<BootResult> {
    return this.boot(() => this.page.reload(), state);
  }

  /** Виден ровно один из двух стартовых экранов: гость или рабочая область. */
  async expectStartScreen(state: AuthState): Promise<void> {
    if (state === 'guest') {
      await expect(this.guestView).toBeVisible();
      await expect(this.newCheckView).toBeHidden();
    } else {
      await expect(this.newCheckView).toBeVisible();
      await expect(this.guestView).toBeHidden();
    }
  }

  private async boot(action: () => Promise<unknown>, state: AuthState): Promise<BootResult> {
    // Ожидание ответов регистрируем до навигации, иначе /auth/me успеет уйти раньше
    const mePromise = this.page.waitForResponse(
      (response) => response.url() === `${config.apiUrl}/auth/me` && response.request().method() === 'GET',
      { timeout: 20_000 },
    );

    // После успешного /me AuthStore всегда запрашивает CSRF; его отсутствие — дефект связки
    const csrfPromise = state === 'authenticated'
      ? this.page.waitForResponse(
          (response) => response.url() === `${config.apiUrl}/auth/csrf` && response.status() === 200,
          { timeout: 20_000 },
        ).catch(() => undefined)
      : undefined;

    await action();

    const me = await mePromise.catch((error: Error) => {
      throw new Error(
        `[e2e] frontend не получил ответ ${config.apiUrl}/auth/me от backend ${config.apiOrigin}. ` +
        'Проверьте, что backend и его PostgreSQL запущены (npm run backend:up), ' +
        `а FRONTEND_ORIGIN=${config.frontendOrigin} совпадает с настройкой backend. ` +
        `Исходная ошибка: ${error.message}`,
      );
    });

    await this.page.locator('body[data-app-ready="true"]').waitFor({ state: 'attached', timeout: 15_000 });
    await this.expectStartScreen(state);

    const csrf = csrfPromise ? await csrfPromise : undefined;
    if (state === 'authenticated' && !csrf) {
      throw new Error(
        '[e2e] после успешного /auth/me frontend не получил CSRF-токен ' +
        `(${config.apiUrl}/auth/csrf): без него не работает выход. Проверьте CORS backend.`,
      );
    }

    return { me, csrf };
  }
}
