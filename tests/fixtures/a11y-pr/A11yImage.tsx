export function Avatar({ url }: { url: string }) {
  return <img src={url} className="avatar" />;
}

export function Divider() {
  return <img src="/line.svg" alt="" />;
}

export function Photo({ item }: { item: { url: string; title: string } }) {
  return <img src={item.url} alt={item.title} />;
}

export function Search() {
  return (
    <form>
      <img
        src="/logo.png"
        width={32}
      />
      <input type="image" src="/search.png" />
    </form>
  );
}

export function Icon(props: React.ImgHTMLAttributes<HTMLImageElement>) {
  return (
    <span>
      <img {...props} />
      <img src="/star.svg" aria-hidden="true" />
    </span>
  );
}
