// Демонстрационный ответ GET /api/v1/projects/{id}/pull-requests/{number}/files («3. API», «Проекты и Pull Request»).
// Используется, пока в вебе демонстрационный список проектов без UUID: тогда Api.getPullRequestFiles
// не обращается к бэкенду, а берёт данные отсюда. Для проекта с UUID запрос уходит в core.
//
// Демонстрация состояний блока «Файлы Pull Request» (параметр в адресе до #):
//   ?pr_files=many        — 63 файла: показаны первые 50 и кнопка «Показать ещё 13 файлов»
//   ?pr_files=nothing     — нечего проверять: нет файлов Java/TypeScript (ответ 200, to_check: 0)
//   ?pr_files=not-found   — 404 pull_request_not_found
//   ?pr_files=app         — 409 app_not_installed
//   ?pr_files=too-large   — 413 pr_too_large
//   ?pr_files=unavailable — 502 github_unavailable (кнопка «Повторить»)
const PrFilesMock = (() => {
  const DELAY_MS = 400;

  const PULL_REQUEST = {
    repo: 'acme/shop-backend',
    number: 128,
    title: 'Оплата заказа картой',
    state: 'open',
    head_ref: 'feature/card-payment',
    base_ref: 'main',
    head_sha: '3f9c2a1e0b7d4c6a8e5f1b2d3c4a5e6f7a8b9c0d',
    author: 'ivanov',
    updated_at: '2026-10-22T08:40:00Z'
  };

  // Файлы с макета «01 Новая проверка»
  const FILES = [
    { path: 'src/main/java/shop/order/OrderService.java', change: 'modified', additions: 42, deletions: 7, size_bytes: 18210, platform: 'java', skip_reason: null },
    { path: 'src/main/java/shop/order/PaymentClient.java', change: 'added', additions: 118, deletions: 0, size_bytes: 6120, platform: 'java', skip_reason: null },
    { path: 'src/main/java/shop/user/UserRepository.java', change: 'modified', additions: 3, deletions: 3, size_bytes: 4410, platform: 'java', skip_reason: null },
    { path: 'web/src/app/orders/orders.component.ts', change: 'modified', additions: 25, deletions: 9, size_bytes: 3980, platform: 'angular', skip_reason: null },
    { path: 'web/src/app/orders/orders.component.html', change: 'modified', additions: 12, deletions: 4, size_bytes: 2210, platform: null, skip_reason: 'not_java_ts' },
    { path: 'web/src/api/generated-api.ts', change: 'modified', additions: 2103, deletions: 0, size_bytes: 1468006, platform: null, skip_reason: 'file_too_large' },
    { path: 'src/main/java/shop/legacy/OldCart.java', change: 'removed', additions: 0, deletions: 210, size_bytes: 0, platform: null, skip_reason: 'removed' },
    { path: 'web/package.json', change: 'modified', additions: 1, deletions: 1, size_bytes: 1630, platform: null, skip_reason: 'service_file' }
  ];

  const ERRORS = {
    'not-found': [404, 'pull_request_not_found', 'Pull Request не найден: возможно, он закрыт или удалён.'],
    app: [409, 'app_not_installed', 'Репозиторий недоступен или GitHub App авторевьюера отключён. Проверьте доступ и подключение приложения.'],
    'too-large': [413, 'pr_too_large', 'В Pull Request больше 3000 файлов.'],
    unavailable: [502, 'github_unavailable', 'Не удалось получить данные из GitHub. Попробуйте ещё раз через минуту.']
  };

  function totals(files) {
    const toCheck = files.filter(file => file.skip_reason === null).length;
    return { changed: files.length, to_check: toCheck };
  }

  function manyFiles() {
    const files = [];
    for (let i = 1; i <= 63; i++) {
      const java = i % 3 !== 0;
      files.push({
        path: java ? `src/main/java/shop/module${i}/Service${i}.java` : `docs/module${i}/README.md`,
        change: 'modified', additions: i, deletions: i % 4, size_bytes: 1000 + i,
        platform: java ? 'java' : null, skip_reason: java ? null : 'not_java_ts'
      });
    }
    return files;
  }

  function response(state) {
    let files = FILES;
    if (state === 'many') files = manyFiles();
    if (state === 'nothing') files = FILES.filter(file => file.skip_reason !== null);
    return { ...PULL_REQUEST, totals: totals(files), files };
  }

  return {
    // Состояние из ?pr_files=… или null
    state() {
      return new URLSearchParams(window.location.search).get('pr_files');
    },

    async get(number) {
      await new Promise(resolve => setTimeout(resolve, DELAY_MS));
      const state = this.state();
      const error = ERRORS[state];
      if (error) {
        const [status, code, message] = error;
        throw Object.assign(new Error(message), { status, code });
      }
      // Демонстрационный PR в списке один — #128; для другого номера ответ как у бэкенда
      if (Number(number) !== PULL_REQUEST.number) {
        const [status, code, message] = ERRORS['not-found'];
        throw Object.assign(new Error(message), { status, code });
      }
      return response(state);
    }
  };
})();
