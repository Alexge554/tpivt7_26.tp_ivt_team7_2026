import { test as base } from '@playwright/test';
import { UserFactory } from '../../shared/user-factory';
import { Header } from '../pages/header';
import { LoginPage } from '../pages/login-page';
import { RegisterPage } from '../pages/register-page';

type E2EFixtures = {
  header: Header;
  loginPage: LoginPage;
  registerPage: RegisterPage;
  /** Создание и автоочистка пользователей через API (быстрые предусловия для UI-тестов) */
  users: UserFactory;
};

export const test = base.extend<E2EFixtures>({
  // Каждый тест начинается с главной страницы
  page: async ({ page }, use) => {
    await page.goto('/');
    await use(page);
  },
  header: async ({ page }, use) => {
    await use(new Header(page));
  },
  loginPage: async ({ page }, use) => {
    await use(new LoginPage(page));
  },
  registerPage: async ({ page, loginPage }, use) => {
    await use(new RegisterPage(page, loginPage));
  },
  users: async ({ request }, use) => {
    const factory = new UserFactory(request);
    await use(factory);
    await factory.cleanup();
  },
});

export { expect } from '@playwright/test';
