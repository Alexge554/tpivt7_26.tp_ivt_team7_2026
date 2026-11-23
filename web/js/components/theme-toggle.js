// Применяем сохранённую тему до загрузки стилей.
(() => {
  const storageKey = 'autoreview-theme';
  const root = document.documentElement;

  try {
    root.dataset.theme = localStorage.getItem(storageKey) === 'dark' ? 'dark' : 'light';
  } catch {
    root.dataset.theme = 'light';
  }

  document.addEventListener('DOMContentLoaded', () => {
    const toggle = document.getElementById('theme-toggle');
    const updateSwitch = () => {
      const isDark = root.dataset.theme === 'dark';
      toggle.setAttribute('aria-checked', String(isDark));
      toggle.title = isDark ? 'Включить светлую тему' : 'Включить тёмную тему';
    };

    updateSwitch();
    toggle.addEventListener('click', () => {
      root.dataset.theme = root.dataset.theme === 'dark' ? 'light' : 'dark';
      updateSwitch();

      try {
        localStorage.setItem(storageKey, root.dataset.theme);
      } catch {
        // Если хранилище недоступно, тема меняется до перезагрузки страницы.
      }
    });
  });
})();
