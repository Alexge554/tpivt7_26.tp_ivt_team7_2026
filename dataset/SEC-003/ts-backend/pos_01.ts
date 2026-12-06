import express from 'express';
import { pool } from './db';

export const app = express();
app.use(express.json());

app.delete('/posts/:id', async (req, res) => {
  await pool.query('DELETE FROM posts WHERE id = $1', [req.params.id]);
  res.sendStatus(204);
});
