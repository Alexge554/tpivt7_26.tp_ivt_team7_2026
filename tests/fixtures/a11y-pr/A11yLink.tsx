export function Logout({ onLogout }: { onLogout: () => void }) {
  return <a href="#" onClick={onLogout}>Выйти</a>;
}

export function More({ onMore }: { onMore: () => void }) {
  return <a className="more" onClick={onMore}>Показать ещё</a>;
}

export function DocsLink({ track }: { track: () => void }) {
  return <a href="/docs" onClick={track}>Документация</a>;
}
