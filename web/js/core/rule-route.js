// Адреса каталога и страницы правила: #/rules и #/rules/:ruleId.
// Адрес в hash работает без настройки сервера: и на стенде, и при открытии index.html локально,
// поэтому ссылку на правило можно открыть в новой вкладке, переслать, а «Назад» в браузере работает.
const RuleRoute = {
  // { page: 'catalog' } | { page: 'rule', ruleId } | null — адрес не относится к правилам
  parse(hash = window.location.hash) {
    const match = /^#\/rules(?:\/([^/?#]*))?\/?$/.exec(hash);
    if (!match) return null;
    if (match[1] === undefined || match[1] === '') return { page: 'catalog' };
    let ruleId = match[1];
    try {
      ruleId = decodeURIComponent(ruleId);
    } catch (e) {
      // Битая кодировка в адресе — покажем «Правило не найдено» с исходной строкой
    }
    return { page: 'rule', ruleId: ruleId.toUpperCase() };
  },

  href(ruleId) {
    return ruleId ? `#/rules/${encodeURIComponent(ruleId)}` : '#/rules';
  },

  // Полный адрес страницы правила — для открытия в новой вкладке
  // (не через location.origin: при открытии файла с диска он равен "null")
  url(ruleId) {
    return window.location.href.split('#')[0] + this.href(ruleId);
  }
};
