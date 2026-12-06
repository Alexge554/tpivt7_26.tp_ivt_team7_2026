import { useEffect, useState } from 'react';

export function Clock() {
  const [now, setNow] = useState(new Date());

  useEffect(() => {
    const id = setInterval(() => setNow(new Date()), 1000);
  }, []);

  return <time>{now.toLocaleTimeString()}</time>;
}
