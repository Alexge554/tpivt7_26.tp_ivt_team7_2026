import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { config as loadEnv } from 'dotenv';

// .env берём из tests/, а не из cwd: скрипт могут запустить из корня репозитория
loadEnv({ path: resolve(dirname(fileURLToPath(import.meta.url)), '../.env') });

/**
 * Ждёт готовности backend после `docker compose up`: сама команда возвращается
 * раньше, чем Spring Boot закончит старт, и API-тесты падали бы «backend недоступен».
 *
 * Запуск: node ./scripts/wait-for-backend.mjs
 * Переменные: API_URL (origin backend), BACKEND_WAIT_TIMEOUT_MS (по умолчанию 120000).
 */
const origin = (process.env.API_URL ?? 'http://localhost:8080').replace(/\/+$/, '');
const timeoutMs = Number(process.env.BACKEND_WAIT_TIMEOUT_MS ?? 120_000);
const pollIntervalMs = 2_000;
const startedAt = Date.now();

async function isReady() {
  try {
    // /health возвращает 503, пока очередь и сервис типов не настроены.
    const response = await fetch(`${origin}/api/v1/config`, { signal: AbortSignal.timeout(3_000) });
    return response.ok;
  } catch {
    return false;
  }
}

process.stdout.write(`Ожидаю backend ${origin}/api/v1/config ...\n`);

while (Date.now() - startedAt < timeoutMs) {
  if (await isReady()) {
    console.log('Backend готов');
    process.exit(0);
  }
  await new Promise((resolve) => setTimeout(resolve, pollIntervalMs));
}

console.error(`Backend не поднялся за ${timeoutMs} мс. Проверьте: docker compose logs backend`);
process.exit(1);
