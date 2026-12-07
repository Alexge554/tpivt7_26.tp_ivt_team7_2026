import { createHash, generateKeyPairSync } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';

const keyPath = process.argv[2];
if (!keyPath) throw new Error('Укажите путь временного ключа GitHub App.');

const { privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
writeFileSync(keyPath, privateKey.export({ type: 'pkcs8', format: 'pem' }), { mode: 0o600 });

const repo = '/repos/fixture/reliability';
const pr = repo + '/pulls/54';
const head = 'a'.repeat(40);
const files = ['Example.java', 'Example.tsx'].map(name => {
  const path = 'tests/fixtures/reliability-pr/' + name;
  const source = readFileSync(new URL('../fixtures/reliability-pr/' + name, import.meta.url), 'utf8');
  const bytes = Buffer.from(source);
  const size = bytes.length;
  const sha = createHash('sha1').update('blob ' + size + '\0').update(bytes).digest('hex');
  const additions = source.trimEnd().split(/\r?\n/);
  const patch = ['@@ -0,0 +1,' + additions.length + ' @@', ...additions.map(line => '+' + line)].join('\n');
  return { path, sha, size, bytes, additions: additions.length, patch };
});

const responses = new Map([
  ['GET /health', { status: 'ok' }],
  ['GET ' + repo + '/installation', { id: 1 }],
  ['POST /app/installations/1/access_tokens', { token: 'local-test-installation' }],
  ['GET ' + pr, {
    number: 54, state: 'open', draft: true, title: 'Reliability fixture', changed_files: files.length,
    head: { sha: head, ref: 'fixture' }, base: { sha: 'b'.repeat(40), ref: 'master' },
    user: { login: 'reliability-test' }, updated_at: '2026-12-07T08:00:00Z',
  }],
  ['GET ' + pr + '/files', files.map(file => ({
    filename: file.path, status: 'added', sha: file.sha,
    additions: file.additions, deletions: 0, patch: file.patch,
  }))],
  ['GET ' + repo + '/git/trees/' + head, {
    truncated: false,
    tree: files.map(({ path, sha, size }) => ({ path, sha, size, mode: '100644', type: 'blob' })),
  }],
  ...files.map(({ sha, size, bytes }) => ['GET ' + repo + '/git/blobs/' + sha, {
    sha, size, encoding: 'base64', content: bytes.toString('base64'),
  }]),
]);
const port = Number(process.env.RELIABILITY_GITHUB_PORT || 8089);
createServer((request, response) => {
  const url = new URL(request.url, 'http://localhost');
  const ownerId = /^\/repos\/fixture\/reliability-(\d+)(\/|$)/.exec(url.pathname)?.[1];
  const path = ownerId ? url.pathname.replace('reliability-' + ownerId, 'reliability') : url.pathname;
  const body = request.method === 'GET' && path === repo && ownerId
    ? { private: false, owner: { id: Number(ownerId) } }
    : responses.get(request.method + ' ' + path);
  response.writeHead(body ? 200 : 404, { 'Content-Type': 'application/json' });
  response.end(JSON.stringify(body ?? { message: 'Fixture route not found' }));
}).listen(port, '127.0.0.1', () => process.stdout.write('GitHub fixture ready\n'));
