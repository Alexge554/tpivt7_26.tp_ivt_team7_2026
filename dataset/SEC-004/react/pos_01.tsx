import { useEffect, useState } from 'react';
import { api } from '../api';

type Comment = { id: number; author: string; text: string };

export function CommentList({ postId }: { postId: number }) {
  const [comments, setComments] = useState<Comment[]>([]);

  useEffect(() => {
    api.get<Comment[]>(`/posts/${postId}/comments`).then(setComments);
  }, [postId]);

  return (
    <ul>
      {comments.map(comment => (
        <li key={comment.id}>
          <b>{comment.author}</b>
          <div dangerouslySetInnerHTML={{ __html: comment.text }} />
        </li>
      ))}
    </ul>
  );
}
