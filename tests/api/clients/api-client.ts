import { APIRequestContext } from '@playwright/test';
import { config } from '../../shared/config';

export interface ApiResponse {
  status: number;
  data: unknown;
}

/**
 * Тонкая обёртка над request: возвращает статус и данные ответа.
 * Ожидаемые статусы и тексты ошибок пишутся прямо в спеке:
 *   const res = await api.sendPost(REGISTER, payload);
 *   expect(res.status, JSON.stringify(res.data)).toBe(201);
 * Клиент не содержит assertions — проверки остаются в тестах.
 */
export class ApiClient {
  constructor(
    private readonly request: APIRequestContext,
    private readonly baseUrl: string = config.apiUrl,
  ) {}

  private async send(method: string, url: string, body: unknown): Promise<ApiResponse> {
    const res = await this.request.fetch(`${this.baseUrl}${url}`, { method, data: body });
    const text = await res.text();

    let data: unknown = text;
    try {
      data = text ? JSON.parse(text) : undefined;
    } catch {
      /* ответ не JSON: оставляем текст */
    }
    return { status: res.status(), data };
  }

  sendPost(url: string, body?: unknown) {
    return this.send('POST', url, body);
  }
  sendGet(url: string) {
    return this.send('GET', url, undefined);
  }
  sendDelete(url: string) {
    return this.send('DELETE', url, undefined);
  }
}
