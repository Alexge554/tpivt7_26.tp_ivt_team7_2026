import { expect, test } from '../fixtures';

/**
 * Блок «Файлы Pull Request» на экране «Новая проверка».
 * Демонстрационный проект без UUID: ответ GET .../pull-requests/{number}/files берёт PrFilesMock,
 * состояния переключаются параметром ?pr_files=… (web/js/services/pr-files-mock.js).
 */
test.describe('E2E: файлы Pull Request', () => {
  test('E2E-PRFILES-01: выбранный PR показывает файлы, пропуски и итог запуска', async ({
    authenticated, newCheck,
  }) => {
    await expect(newCheck.prFilesRows).toHaveCount(8);
    await expect(newCheck.prFilesSummary).toContainText('Изменено 8 файлов');
    await expect(newCheck.prFilesSummary).toContainText('будет проверено 4');
    await expect(newCheck.prFilesCard).toContainText('пропущен: больше 1 МБ');
    await expect(newCheck.launchHint).toContainText('Будет проверено 4 файла');
    await expect(newCheck.startCheckButton).toBeEnabled();
  });

  test('E2E-PRFILES-02: без выбранного проекта файлов нет и запуск недоступен', async ({
    authenticated, newCheck,
  }) => {
    await newCheck.projectSelect.selectOption('');
    await expect(newCheck.prFilesRows).toHaveCount(0);
    await expect(newCheck.prFilesCard).toContainText('Выберите проект и Pull Request');
    await expect(newCheck.startCheckButton).toBeDisabled();
  });

  test('E2E-PRFILES-03: больше 50 файлов — «Показать ещё»', async ({ authenticated, page, newCheck }) => {
    await page.goto('/?pr_files=many');
    await expect(newCheck.prFilesRows).toHaveCount(50);
    await expect(newCheck.prFilesMore).toHaveText('Показать ещё 13 файлов');
    await newCheck.prFilesMore.click();
    await expect(newCheck.prFilesRows).toHaveCount(63);
    await expect(newCheck.prFilesMore).toBeHidden();
  });

  test('E2E-PRFILES-04: нечего проверять — предупреждение и запуск недоступен', async ({
    authenticated, page, newCheck,
  }) => {
    await page.goto('/?pr_files=nothing');
    await expect(newCheck.prFilesNothing).toBeVisible();
    await expect(newCheck.prFilesSummary).toContainText('будет проверено 0');
    await expect(newCheck.startCheckButton).toBeDisabled();
  });

  test('E2E-PRFILES-05: GitHub недоступен — ошибка с кнопкой «Повторить»', async ({
    authenticated, page, newCheck,
  }) => {
    await page.goto('/?pr_files=unavailable');
    await expect(newCheck.prFilesError).toContainText('GitHub недоступен');
    await expect(newCheck.prFilesRetry).toBeVisible();
    await expect(newCheck.startCheckButton).toBeDisabled();
  });

  test('E2E-PRFILES-06: App отключён — ошибка без повтора', async ({ authenticated, page, newCheck }) => {
    await page.goto('/?pr_files=app');
    await expect(newCheck.prFilesError).toContainText('Нет доступа к репозиторию');
    await expect(newCheck.prFilesRetry).toBeHidden();
  });
});
