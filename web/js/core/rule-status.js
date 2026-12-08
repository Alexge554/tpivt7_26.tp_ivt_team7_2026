// Статус выполнения правила по данным бэкенда: available из GET /api/v1/rules.
// Один источник для каталога и карточки правила, чтобы статусы совпадали.
// Правило из локального снимка без ответа бэкенда (available не пришёл) статуса не получает.
const RuleStatus = {
  of(rule) {
    if (typeof rule?.available !== 'boolean') return null;
    const llm = rule.check_type === 'llm';
    if (rule.available) {
      return llm
        ? { key: 'ready', label: 'Выполняется с LLM', text: 'Правило выполняется, если при запуске анализа включены проверки с LLM.' }
        : { key: 'ready', label: 'Выполняется', text: 'Правило выполняется при анализе PR. Оно включено по умолчанию; его можно выключить для отдельного запуска в блоке «Что проверять» на экране «Новая проверка».' };
    }
    return llm
      ? { key: 'pending', label: 'Пока не выполняется', text: 'LLM на сервере не настроена, поэтому правило сейчас не выполняется.' }
      : { key: 'pending', label: 'Пока не выполняется', text: 'Проверка ещё не подключена к анализу PR: правило не даёт замечаний, и в настройках проверки его нельзя выбрать.' };
  },

  badge(rule) {
    const status = this.of(rule);
    if (!status) return '';
    return `<span class="rule-status rule-status--${status.key}">${Dom.escapeHtml(status.label)}</span>`;
  }
};
