export function RealLink({ url, track }: { url: string; track: () => void }) {
  return <a href={url} onClick={track}>Перейти</a>;
}

export function EmptyAction() {
  return <button />;
}

export function StaticField({ fieldId }: { fieldId: string }) {
  return (
    <>
      <label htmlFor={fieldId}>Поле</label>
      <input id={fieldId} />
      <input id="plain" aria-label="Поле" />
      <input type="hidden" name="csrf" />
      <input type="submit" value="Отправить" />
      <input aria-hidden="true" />
    </>
  );
}

export function ImageVariants({ props }: { props: object }) {
  return (
    <div>
      <img {...props} />
      <img role="presentation" src="/bg.png" />
      <img role="none" src="/decoration.png" />
      <img src="/hidden.png" aria-hidden="true" />
      <input type="image" src="/send.png" aria-label="Отправить" />
      <area href="#map" />
    </div>
  );
}

export function EmptyAlt({ url }: { url: string }) {
  return (
    <>
      <img src={url} alt={undefined} />
      <img src={url} alt={null} />
    </>
  );
}

export function KeyboardOnly({ open }: { open: () => void }) {
  return <div onKeyDown={handleKey} onClick={open}>Открыть</div>;
}

export function SpreadClick({ props, open }: { props: object; open: () => void }) {
  return <div {...props} onClick={open}>Открыть</div>;
}

export function NamedButtons({ close }: { close: () => void }) {
  return (
    <div>
      <button type="button" onClick={close} title="Закрыть"><CloseIcon /></button>
      <button type="button" onClick={close}>{/* только комментарий */}</button>
      <button type="button" onClick={close}><img alt="" src="/icon.png" /></button>
      <button type="button" onClick={close}><img alt="Закрыть" src="/icon.png" /></button>
    </div>
  );
}

export function LinkActions({ open }: { open: () => void }) {
  return (
    <div>
      <a href="javascript:void(0)" onClick={open}>Открыть</a>
      <a href="#" role="button" tabIndex={0} onKeyDown={handleKey} onClick={open}>Открыть</a>
      <a href="#" onClick={open}>Открыть</a>
    </div>
  );
}

export function FocusOrder({ order }: { order: number }) {
  return (
    <div>
      <div tabIndex={0}>Первый</div>
      <div tabIndex={-1}>Второй</div>
      <div tabIndex={order}>Третий</div>
      <span tabindex="1">Четвёртый</span>
    </div>
  );
}

export function SuppressedImage({ url }: { url: string }) {
  return (
    <>
      {/* reviewer-ignore: A11Y-001 декоративное изображение */}
      <img src={url} />
      <img src={url} /> {/* reviewer-ignore: A11Y-001 встроенное */}
      <span />
      <img src={url} />
    </>
  );
}

export function SuppressedLine({ url }: { url: string }) {
  // reviewer-ignore: A11Y-001 декоративное изображение
  return <img src={url} />;
}
