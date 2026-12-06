// Текст страницы «О проекте» собирается из Markdown при сборке (vite-plugin-markdown).
// Пользователи его не редактируют.
import { html as aboutHtml } from '../content/about.md';

export function AboutPage() {
  return (
    <main className="about">
      <h1>О проекте</h1>
      <article dangerouslySetInnerHTML={{ __html: aboutHtml }} />
    </main>
  );
}
