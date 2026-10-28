import { expect } from '@playwright/test';
import { App } from '../pages/app';
import { NewCheckPage, UploadFile } from '../pages/new-check-page';

/** Файлы для загрузки: содержимое не важно, проверяется клиентская логика формы. */
export const SAMPLE_FILES: UploadFile[] = [
  {
    name: 'UserRepository.java',
    mimeType: 'text/x-java-source',
    buffer: Buffer.from('class UserRepository { String find(String id) { return id; } }\n'),
  },
  {
    name: 'CommentView.tsx',
    mimeType: 'text/plain',
    buffer: Buffer.from('export const CommentView = () => null;\n'),
  },
];

/**
 * Запускает анализ с экрана «Новая проверка» и ждёт отчёт.
 * Прогресс на frontend имитируется таймером (~3 c), поэтому таймаут больше обычного.
 */
export async function startAnalysis(
  app: App,
  newCheck: NewCheckPage,
  files: UploadFile[] = SAMPLE_FILES,
): Promise<void> {
  await newCheck.addFiles(files);
  await expect(newCheck.startCheckButton).toBeEnabled();
  await newCheck.start();

  await expect(app.analysisView).toBeVisible();
  await expect(app.reportView).toBeVisible({ timeout: 20_000 });
  await expect(app.page.locator('#report-table-body tr')).toHaveCount(6);
}
