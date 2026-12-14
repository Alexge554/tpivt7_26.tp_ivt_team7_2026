import { createHash, generateKeyPairSync } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';

const keyPath = process.argv[2];
if (!keyPath) throw new Error('Укажите путь временного ключа GitHub App.');

const { privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
writeFileSync(keyPath, privateKey.export({ type: 'pkcs8', format: 'pem' }), { mode: 0o600 });

/** Читает файлы фикстуры и строит ответы GitHub для PR, где все они добавлены целиком. */
function readFixture(directory, entries) {
  return entries.map(([diskName, path]) => {
    const source = readFileSync(new URL('../fixtures/' + directory + '/' + diskName, import.meta.url), 'utf8');
    const bytes = Buffer.from(source);
    const size = bytes.length;
    const sha = createHash('sha1').update('blob ' + size + '\0').update(bytes).digest('hex');
    const additions = source.trimEnd().split(/\r?\n/);
    const patch = ['@@ -0,0 +1,' + additions.length + ' @@', ...additions.map(line => '+' + line)].join('\n');
    return { path, sha, size, bytes, additions: additions.length, patch };
  });
}

/** Маршруты локальной заглушки GitHub API для одного репозитория и PR. */
function repositoryRoutes({ repo, prNumber, title, user, files }) {
  const repoPath = '/repos/' + repo;
  const prPath = repoPath + '/pulls/' + prNumber;
  const head = 'a'.repeat(40);
  return [
    ['GET ' + repoPath + '/installation', { id: 1 }],
    ['POST /app/installations/1/access_tokens', { token: 'local-test-installation' }],
    ['GET ' + prPath, {
      number: prNumber, state: 'open', draft: true, title, changed_files: files.length,
      head: { sha: head, ref: 'fixture' }, base: { sha: 'b'.repeat(40), ref: 'master' },
      user: { login: user }, updated_at: '2026-12-14T08:00:00Z',
    }],
    ['GET ' + prPath + '/files', files.map(file => ({
      filename: file.path, status: 'added', sha: file.sha,
      additions: file.additions, deletions: 0, patch: file.patch,
    }))],
    ['GET ' + repoPath + '/git/trees/' + head, {
      truncated: false,
      tree: files.map(({ path, sha, size }) => ({ path, sha, size, mode: '100644', type: 'blob' })),
    }],
    ...files.map(({ sha, size, bytes }) => ['GET ' + repoPath + '/git/blobs/' + sha, {
      sha, size, encoding: 'base64', content: bytes.toString('base64'),
    }]),
  ];
}

const reliabilityFiles = readFixture('reliability-pr', [
  ['Example.java', 'tests/fixtures/reliability-pr/Example.java'],
  ['Example.tsx', 'tests/fixtures/reliability-pr/Example.tsx'],
]);

// Пути в PR намеренно вне tests/fixtures: анализатор доступности пропускает
// каталоги test/tests/__tests__/fixtures и файлы *.spec.tsx, *.test.tsx, *.stories.tsx.
const accessibilityFiles = readFixture('a11y-pr', [
  ['A11yImage.tsx', 'src/a11y/A11yImage.tsx'],
  ['A11yClick.tsx', 'src/a11y/A11yClick.tsx'],
  ['A11yLabel.tsx', 'src/a11y/A11yLabel.tsx'],
  ['A11yName.tsx', 'src/a11y/A11yName.tsx'],
  ['A11yLink.tsx', 'src/a11y/A11yLink.tsx'],
  ['A11yTabIndex.tsx', 'src/a11y/A11yTabIndex.tsx'],
  ['A11yBoundaries.tsx', 'src/a11y/A11yBoundaries.tsx'],
  ['IgnoredInTestsDir.tsx', 'src/__tests__/IgnoredInTestsDir.tsx'],
  ['IgnoredInFixturesDir.tsx', 'src/fixtures/IgnoredInFixturesDir.tsx'],
  ['IgnoredStories.tsx', 'src/a11y/IgnoredStories.stories.tsx'],
  ['IgnoredSpec.tsx', 'src/a11y/IgnoredSpec.spec.tsx'],
  ['IgnoredTest.tsx', 'src/a11y/IgnoredTest.test.tsx'],
]);

const responses = new Map([
  ['GET /health', { status: 'ok' }],
  ...repositoryRoutes({
    repo: 'fixture/reliability', prNumber: 54, title: 'Reliability fixture',
    user: 'reliability-test', files: reliabilityFiles,
  }),
  ...repositoryRoutes({
    repo: 'fixture/accessibility', prNumber: 111, title: 'Accessibility fixture',
    user: 'accessibility-test', files: accessibilityFiles,
  }),
]);

const port = Number(process.env.GITHUB_FIXTURE_PORT || process.env.RELIABILITY_GITHUB_PORT || 8089);
const host = process.env.GITHUB_FIXTURE_HOST || '127.0.0.1';
createServer((request, response) => {
  const url = new URL(request.url, 'http://localhost');
  // Проект хранит repo_full_name с GitHub ID владельца: fixture/accessibility-<id>.
  const owner = /^\/repos\/fixture\/(reliability|accessibility)-(\d+)(\/|$)/.exec(url.pathname);
  const ownerId = owner?.[2];
  const path = owner
    ? url.pathname.replace(`/repos/fixture/${owner[1]}-${ownerId}`, `/repos/fixture/${owner[1]}`)
    : url.pathname;
  const body = request.method === 'GET' && owner && ownerId
    && path === `/repos/fixture/${owner[1]}`
    ? { private: false, owner: { id: Number(ownerId) } }
    : responses.get(request.method + ' ' + path);
  response.writeHead(body ? 200 : 404, { 'Content-Type': 'application/json' });
  response.end(JSON.stringify(body ?? { message: 'Fixture route not found' }));
}).listen(port, host, () => process.stdout.write(`GitHub fixture ready on ${host}:${port}\n`));
