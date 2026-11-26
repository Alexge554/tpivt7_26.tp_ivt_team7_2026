// Общие помощники для работы с DOM
const Dom = {
  byId(id) {
    return document.getElementById(id);
  },

  escapeHtml(value) {
    if (value === null || value === undefined) return '';
    return String(value)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#039;');
  },

  // Безопасный внешний URL: только разрешённые протоколы, иначе пустая строка
  safeUrl(value, protocols = ['https:']) {
    if (!value) return '';
    try {
      const origin = window.location?.origin;
      const base = origin && origin !== 'null' ? origin : 'https://localhost';
      const url = new URL(String(value), base);
      return protocols.includes(url.protocol) ? url.href : '';
    } catch (e) {
      return '';
    }
  }
};
