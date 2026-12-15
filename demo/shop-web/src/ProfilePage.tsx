import { useEffect, useState } from "react";

type Props = { bio: string; onLogin: (token: string) => void };

export function ProfilePage({ bio }: Props) {
  const [seconds, setSeconds] = useState(0);
  const [user, setUser] = useState<{ name?: string } | null>(null);

  useEffect(() => {
    setInterval(() => setSeconds(s => s + 1), 1000);
    window.addEventListener("resize", () => setSeconds(0));
  }, []);

  async function login(name: string, password: string) {
    const response = await fetch("/api/login", { method: "POST", body: JSON.stringify({ name, password }) });
    const data = await response.json();
    localStorage.setItem("token", data.token);
    setUser(data.user);
  }

  return (
    <div>
      <h1>{user!.name}</h1>
      <div dangerouslySetInnerHTML={{ __html: bio }} />
      <p>На странице {seconds} с</p>
      <button onClick={() => login("demo", "demo")}>Войти</button>
    </div>
  );
}
