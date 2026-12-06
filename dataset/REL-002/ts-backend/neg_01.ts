import express from 'express';
import { z } from 'zod';
import { pool } from './db';

const createPost = z.object({
  title: z.string().min(1).max(200),
  body: z.string().min(1).max(10000),
});

export const router = express.Router();

router.post('/posts', async (req, res) => {
  const parsed = createPost.safeParse(req.body);
  if (!parsed.success) return res.status(422).json(parsed.error.flatten());
  const dto = parsed.data;
  await pool.query('INSERT INTO posts (title, body) VALUES ($1, $2)', [dto.title, dto.body]);
  res.sendStatus(201);
});
