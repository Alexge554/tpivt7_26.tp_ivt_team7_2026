import { useEffect } from 'react';

export function Example() {
  useEffect(() => {
    setInterval(() => console.log('tick'), 1000);
  }, []);
  fetch('/status');
  return null;
}
