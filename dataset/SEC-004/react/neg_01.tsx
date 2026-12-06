import DOMPurify from 'dompurify';

type Props = { comment: { id: number; text: string } };

export function CommentBody({ comment }: Props) {
  return (
    <div
      className="comment-body"
      dangerouslySetInnerHTML={{ __html: DOMPurify.sanitize(comment.text) }}
    />
  );
}
