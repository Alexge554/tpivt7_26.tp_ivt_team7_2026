import { createReadStream } from 'node:fs';
import { stat } from 'node:fs/promises';
import { createServer } from 'node:http';
import { dirname, extname, join, resolve, sep } from 'node:path';
import { fileURLToPath } from 'node:url';
import { config as loadEnv } from 'dotenv';

/**
 * Статический сервер для web/ на время E2E-прогона.
 *
 * Playwright поднимает его через webServer (см. playwright.config.ts), поэтому
 * `npm run test:e2e` не требует отдельно запущенного frontend. Если на BASE_URL
 * уже отвечает другой сервер (docker compose frontend), Playwright его переиспользует.
 *
 * Запуск вручную: node ./scripts/serve-web.mjs
 * Переменные: BASE_URL (адрес и порт, по умолчанию http://localhost:3000).
 */
const testsRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..');
loadEnv({ path: resolve(testsRoot, '.env') });

const webRoot = resolve(testsRoot, '..', 'web');
const baseUrl = new URL(process.env.BASE_URL ?? 'http://localhost:3000');
const host = baseUrl.hostname || 'localhost';
const port = Number(baseUrl.port || (baseUrl.protocol === 'https:' ? 443 : 80));

const CONTENT_TYPES = {
  '.css': 'text/css; charset=utf-8',
  '.html': 'text/html; charset=utf-8',
  '.ico': 'image/x-icon',
  '.js': 'text/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.png': 'image/png',
  '.svg': 'image/svg+xml',
  '.webp': 'image/webp',
};

/** URL → файл внутри web/; null, если путь пытается выйти за пределы каталога. */
function resolveFile(requestUrl) {
  let pathname;
  try {
    pathname = decodeURIComponent(new URL(requestUrl, 'http://localhost').pathname);
  } catch {
    return null;
  }

  const relative = pathname === '/' ? 'index.html' : pathname.replace(/^\/+/, '');
  const file = resolve(webRoot, relative);
  if (file !== webRoot && !file.startsWith(webRoot + sep)) return null;
  return file;
}

const server = createServer(async (request, response) => {
  if (request.method !== 'GET' && request.method !== 'HEAD') {
    response.writeHead(405, { Allow: 'GET, HEAD' }).end();
    return;
  }

  const resolved = resolveFile(request.url ?? '/');
  if (!resolved) {
    response.writeHead(403).end('Forbidden');
    return;
  }

  let file = resolved;
  try {
    let info = await stat(file);
    if (info.isDirectory()) {
      file = join(file, 'index.html');
      info = await stat(file);
    }

    response.writeHead(200, {
      'Content-Type': CONTENT_TYPES[extname(file).toLowerCase()] ?? 'application/octet-stream',
      'Content-Length': info.size,
      // Тесты должны видеть свежие файлы, а не кэш браузера
      'Cache-Control': 'no-store',
    });

    if (request.method === 'HEAD') {
      response.end();
      return;
    }
    createReadStream(file).pipe(response);
  } catch {
    response.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' }).end('Not Found');
  }
});

server.listen(port, host, () => {
  console.log(`web: http://${host}:${port} → ${webRoot}`);
});

for (const signal of ['SIGINT', 'SIGTERM']) {
  process.on(signal, () => server.close(() => process.exit(0)));
}
