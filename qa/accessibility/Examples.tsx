export function AccessibilitySamples({ open }: { open: () => void }) {
  return (
    <div>
      <img src="/photo.png" />
      <div onClick={open}>Открыть</div>
      <input type="email" placeholder="Email" />
      <button type="button" onClick={open}><CloseIcon /></button>
      <a href="#" onClick={open}>Выйти</a>
      <input aria-label="Логин" tabIndex={2} />
    </div>
  );
}
