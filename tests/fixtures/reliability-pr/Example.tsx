import { useEffect } from 'react';

export function Example() {
  useEffect(() => {
    const timer = setInterval(() => console.log('tick'), 1000);
    const otherTimer = window.setInterval(() => console.log('other tick'), 2000);
    return () => window.clearInterval(otherTimer);
  }, []);
  fetch('/status');
  return null;
}
