export function CloseButton({ onClose }: { onClose: () => void }) {
  return (
    <button type="button" onClick={onClose}>
      <CloseIcon />
    </button>
  );
}

export function CloseButtonWithLabel({ onClose }: { onClose: () => void }) {
  return (
    <button type="button" onClick={onClose} aria-label="Закрыть">
      <CloseIcon />
    </button>
  );
}

export function Actions({ label }: { label: string }) {
  return (
    <div>
      <button type="submit"><span className="sr-only">Сохранить</span><SaveIcon /></button>
      <button type="button">{label}</button>
    </div>
  );
}

export function Logo() {
  return (
    <a href="/">
      <img src="/logo.svg" />
    </a>
  );
}
