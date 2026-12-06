import express from 'express';
import { pool } from './db';
import { requireAuth } from './auth';

export const app = express();

app.delete('/posts/:id', requireAuth, async (req, res) => {
  const { rows } = await pool.query('SELECT author_id FROM posts WHERE id = $1', [req.params.id]);
  if (rows.length === 0) return res.sendStatus(404);
  if (rows[0].author_id !== req.user.id) return res.sendStatus(403);
  await pool.query('DELETE FROM posts WHERE id = $1', [req.params.id]);
  res.sendStatus(204);
});
