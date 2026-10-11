import { APIRequestContext } from '@playwright/test';
import { config } from './config';
import { buildRegisterPayload, Credentials, RegisterPayload } from './test-data';

/**
 * Создаёт пользователей через API (быстрое предусловие для тестов) и удаляет их после теста.
 * TODO: пути /auth/register и /users/:login заменить на реальные из контракта.
 */
export class UserFactory {
  private readonly created: string[] = [];

  constructor(private readonly request: APIRequestContext) {}

  async create(overrides: Partial<RegisterPayload> = {}): Promise<Credentials> {
    const payload = buildRegisterPayload(overrides);
    const res = await this.request.post(`${config.apiUrl}/auth/register`, { data: payload });
    // Предусловие, а не assertion: падение фабрики должно быть обычной ошибкой с телом ответа
    if (res.status() !== 201) {
      throw new Error(`не удалось создать пользователя "${payload.login}": статус ${res.status()}, тело: ${await res.text()}`);
    }
    this.created.push(payload.login);
    return { login: payload.login, password: payload.password };
  }

  /** Запомнить логин, созданный в самом тесте, чтобы он удалился после теста */
  track(login: string): void {
    this.created.push(login);
  }

  /**
   * Удалить пользователя сразу, не дожидаясь teardown. Нужен для изоляции граничных
   * тестов с коротким логином (TC-REG-14): таких логинов мало, и они могут остаться
   * от прошлого прогона. Логи в пред- и пост-условиях — см. cleanup().
   */
  async remove(login: string): Promise<void> {
    try {
      // Допустимые статусы: 200/204 — удалено; 404 — записи и не было (норма), остальное — сбой
      const res = await this.request.delete(`${config.apiUrl}/users/${encodeURIComponent(login)}`);
      if (res.status() !== 204 && res.status() !== 200 && res.status() !== 404) {
        console.warn(`[remove] не удалось удалить пользователя "${login}": статус ${res.status()}, тело: ${await res.text()}`);
      }
    } catch (error) {
      console.warn(`[remove] ошибка удаления пользователя "${login}":`, error);
    }
  }

  /**
   * Вызывается автоматически после теста. Ошибки не пробрасываем, чтобы очистка не роняла тесты,
   * но каждый нештатный статус/исключение логируем: иначе проскальзнувший пользователь
   * останется незамеченным и будет накапливаться между прогонами.
   */
  async cleanup(): Promise<void> {
    while (this.created.length) {
      const login = this.created.pop() as string;
      try {
        // Допустимые статусы: 200/204 — удалено; 404 — записи и не было (норма), остальное — сбой
        const res = await this.request.delete(`${config.apiUrl}/users/${encodeURIComponent(login)}`);
        if (res.status() !== 204 && res.status() !== 200 && res.status() !== 404) {
          console.warn(`[cleanup] не удалось удалить пользователя "${login}": статус ${res.status()}, тело: ${await res.text()}`);
        }
      } catch (error) {
        console.warn(`[cleanup] ошибка удаления пользователя "${login}":`, error);
      }
    }
  }
}
