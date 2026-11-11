// Адрес отчёта: #/analyses/:id?severity=HIGH&severity=CRITICAL&rule=SEC-002&page=2.
// Фильтры хранятся в адресе («Описание страниц», раздел 3; «Меню и навигация»): ссылкой можно поделиться,
// «Назад» в браузере возвращает отчёт с теми же фильтрами. Адрес в hash не требует настройки сервера.
const ReportRoute = {
  // { analysisId, query: URLSearchParams } | null — адрес не относится к отчёту
  parse(hash = window.location.hash) {
    const match = /^#\/analyses\/([^/?#]+)\/?(?:\?(.*))?$/.exec(hash);
    if (!match) return null;
    let analysisId = match[1];
    try {
      analysisId = decodeURIComponent(analysisId);
    } catch (e) {
      // Битая кодировка — отчёт покажет «Анализ не найден»
    }
    return { analysisId, query: new URLSearchParams(match[2] ?? '') };
  },

  href(analysisId, query) {
    const search = query ? query.toString() : '';
    return `#/analyses/${encodeURIComponent(analysisId)}${search ? `?${search}` : ''}`;
  }
};
