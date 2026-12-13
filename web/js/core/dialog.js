// Модальное окно поверх страницы: подтверждение действия или ввод комментария.
// Promise: подтверждение — true или текст поля, «Отмена», Esc и щелчок по фону — null.
const Dialog = {
  open({ title, text = '', confirmLabel, cancelLabel = 'Отмена', field = null, danger = false }) {
    return new Promise((resolve) => {
      const previousFocus = document.activeElement;
      const overlay = document.createElement('div');
      overlay.className = 'app-dialog-overlay';
      overlay.innerHTML = `
        <form class="app-dialog" role="dialog" aria-modal="true" aria-labelledby="app-dialog-title">
          <h3 class="app-dialog-title" id="app-dialog-title">${Dom.escapeHtml(title)}</h3>
          ${text ? `<p class="app-dialog-text" id="app-dialog-text">${Dom.escapeHtml(text)}</p>` : ''}
          ${field ? `
            <label class="app-dialog-label" for="app-dialog-field">${Dom.escapeHtml(field.label)}</label>
            <textarea class="app-dialog-field" id="app-dialog-field" rows="4" maxlength="${field.maxLength}"></textarea>
            <div class="app-dialog-counter" id="app-dialog-counter" aria-live="polite">0 / ${field.maxLength}</div>` : ''}
          <div class="app-dialog-actions">
            <button type="button" class="secondary-btn" data-dialog="cancel">${Dom.escapeHtml(cancelLabel)}</button>
            <button type="submit" class="${danger ? 'danger-btn' : 'primary-btn'}" data-dialog="confirm">${Dom.escapeHtml(confirmLabel)}</button>
          </div>
        </form>`;
      document.body.appendChild(overlay);

      const form = overlay.querySelector('form');
      const textarea = overlay.querySelector('textarea');
      const counter = overlay.querySelector('#app-dialog-counter');
      const finish = (value) => {
        document.removeEventListener('keydown', onKey, true);
        overlay.remove();
        previousFocus?.focus?.();
        resolve(value);
      };
      const onKey = (e) => {
        if (e.key === 'Escape') {
          e.stopPropagation();
          finish(null);
        }
      };

      textarea?.addEventListener('input', () => {
        counter.textContent = `${textarea.value.length} / ${field.maxLength}`;
      });
      form.addEventListener('submit', (e) => {
        e.preventDefault();
        finish(textarea ? textarea.value.trim() : true);
      });
      form.addEventListener('click', (e) => e.stopPropagation());
      overlay.querySelector('[data-dialog="cancel"]').addEventListener('click', () => finish(null));
      overlay.addEventListener('click', () => finish(null));
      document.addEventListener('keydown', onKey, true);
      (textarea ?? overlay.querySelector('[data-dialog="confirm"]')).focus();
    });
  }
};
