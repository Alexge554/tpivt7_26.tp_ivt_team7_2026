// Форматирование для экранов анализа и отчёта («Описание страниц», общие правила интерфейса)
const Format = {
  // Дата и время в часовом поясе пользователя: 05.10.2026 14:30
  dateTime(iso) {
    const date = new Date(iso);
    const pad = (n) => String(n).padStart(2, '0');
    return `${pad(date.getDate())}.${pad(date.getMonth() + 1)}.${date.getFullYear()} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
  },

  // Длительность: «38 с», «1 мин 38 с», «1 ч 5 мин»
  duration(seconds) {
    const total = Math.max(0, Math.round(seconds ?? 0));
    const h = Math.floor(total / 3600);
    const m = Math.floor((total % 3600) / 60);
    const s = total % 60;
    if (h) return `${h} ч ${m} мин`;
    if (m) return `${m} мин ${s} с`;
    return `${s} с`;
  },

  // plural(21, 'правило', 'правила', 'правил') → «правило»
  plural(count, one, few, many) {
    const mod10 = count % 10;
    const mod100 = count % 100;
    if (mod10 === 1 && mod100 !== 11) return one;
    if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) return few;
    return many;
  }
};
