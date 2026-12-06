import { useEffect, useState } from 'react';
import { cartStore } from '../store/cart';

export function CartBadge() {
  const [count, setCount] = useState(cartStore.getState().items.length);

  useEffect(() => {
    // subscribe возвращает функцию отписки, её и возвращаем как очистку.
    const stop = cartStore.subscribe(state => setCount(state.items.length));
    return stop;
  }, []);

  return <span className="badge">{count}</span>;
}
