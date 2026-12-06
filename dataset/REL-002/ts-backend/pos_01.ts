import express from 'express';
import { pool } from './db';

type CreatePostDto = { title: string; body: string };

export const router = express.Router();

router.post('/posts', async (req, res) => {
  const dto = req.body as CreatePostDto;
  await pool.query('INSERT INTO posts (title, body) VALUES ($1, $2)', [dto.title, dto.body]);
  res.sendStatus(201);
});
