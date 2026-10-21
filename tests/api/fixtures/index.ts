import { test as base } from '@playwright/test';
import { UserFactory } from '../../shared/user-factory';
import { ApiClient } from '../clients/api-client';

type ApiFixtures = {
  api: ApiClient;
  users: UserFactory;
};

export const test = base.extend<ApiFixtures>({
  api: async ({ request }, use) => {
    await use(new ApiClient(request));
  },
  users: async ({ request }, use) => {
    const factory = new UserFactory(request);
    await use(factory);
    await factory.cleanup();
  },
});

export { expect } from '@playwright/test';
