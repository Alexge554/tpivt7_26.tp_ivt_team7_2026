import { useEffect, useState } from 'react';

export function Countdown({ seconds }: { seconds: number }) {
  const [left, setLeft] = useState(seconds);

  useEffect(() => {
    const id = setInterval(() => setLeft(value => Math.max(0, value - 1)), 1000);
    return () => clearInterval(id);
  }, []);

  return <span>{left}</span>;
}
