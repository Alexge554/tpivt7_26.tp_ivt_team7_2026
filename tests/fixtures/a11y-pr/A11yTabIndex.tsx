export function Login() {
  return (
    <form>
      <input aria-label="Логин" tabIndex={3} />
    </form>
  );
}

export function Panel() {
  return (
    <div>
      <div role="region" aria-label="Итоги" tabIndex={0}>Итоги</div>
      <h2 tabIndex={-1}>Результаты</h2>
    </div>
  );
}
