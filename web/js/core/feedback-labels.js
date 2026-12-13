// Метки отметок и подавления у замечания: строка отчёта и карточка замечания.
// Тексты — вики «Требования к отметкам замечаний и подавлению», раздел «Тексты интерфейса».
const FeedbackLabels = {
  TYPES: { false_positive: 'Ложное срабатывание', fixed: 'Исправлено' },
  SUPPRESSION: {
    comment: 'Подавлено комментарием в коде',
    feedback: 'Ложное срабатывание (отмечено ранее)'
  },

  // item — замечание в формате API: feedback, found_again, suppressed, suppression_reason.
  // Возвращает [{ text, kind }]; kind задаёт цвет: mark, fixed, ok, again, suppressed
  of(item) {
    const labels = [];
    const feedback = item?.feedback;
    if (item?.suppressed && this.SUPPRESSION[item.suppression_reason]) {
      labels.push({ text: this.SUPPRESSION[item.suppression_reason], kind: 'suppressed' });
    }
    if (feedback?.type === 'false_positive') labels.push({ text: this.TYPES.false_positive, kind: 'mark' });
    if (feedback?.type === 'fixed') {
      if (feedback.fix_status === 'confirmed') labels.push({ text: 'Исправление подтверждено', kind: 'ok' });
      else labels.push({ text: this.TYPES.fixed, kind: 'fixed' });
    }
    if (item?.found_again || feedback?.fix_status === 'found_again') labels.push({ text: 'Найдено снова', kind: 'again' });
    return labels;
  },

  html(item, className = 'feedback-label') {
    return this.of(item)
      .map(label => `<span class="${className} ${className}-${label.kind}">${Dom.escapeHtml(label.text)}</span>`)
      .join('');
  }
};
