export function Subscribe() {
  return <input type="email" placeholder="Ваш email" />;
}

export function SubscribeWithLabel() {
  return (
    <>
      <label htmlFor="email">Email</label>
      <input id="email" type="email" />
    </>
  );
}

export function Agree() {
  return (
    <form>
      <label>
        <input type="checkbox" name="agree" /> Согласен с условиями
      </label>
      <input type="hidden" name="csrf" value="x" />
    </form>
  );
}

export function Feedback() {
  return (
    <form>
      <select name="topic">
        <option>Ошибка</option>
      </select>
      <textarea name="text" aria-label="Текст сообщения" />
    </form>
  );
}
