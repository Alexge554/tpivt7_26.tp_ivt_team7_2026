export function Card({ onOpen }: { onOpen: () => void }) {
  return <div className="card" onClick={onOpen}>Подробнее</div>;
}

export function CardButton({ onOpen }: { onOpen: () => void }) {
  return <button type="button" className="card" onClick={onOpen}>Подробнее</button>;
}

export function Row({ onSelect }: { onSelect: () => void }) {
  return (
    <li role="option" tabIndex={0} onClick={onSelect}
        onKeyDown={(e) => e.key === "Enter" && onSelect()}>
      Москва
    </li>
  );
}

export function Toggle({ onToggle }: { onToggle: () => void }) {
  return <span role="button" tabIndex={0} onClick={onToggle}>Свернуть</span>;
}

export function Backdrop({ onClose }: { onClose: () => void }) {
  return <div className="backdrop" role="presentation" aria-hidden="true" onClick={onClose} />;
}
