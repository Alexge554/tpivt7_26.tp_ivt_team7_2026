type Props = { user: { name: string; city: string } };

export function Greeting({ user }: Props) {
  const html = `<b>Здравствуйте, ${user.name}!</b> Ваш город: ${user.city}`;
  return <p className="greeting" dangerouslySetInnerHTML={{ __html: html }} />;
}
