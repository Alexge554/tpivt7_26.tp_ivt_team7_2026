import express from 'express';
import { pool } from './db';

export const router = express.Router();

router.get('/products', async (req, res) => {
  const limit = Number(req.query.limit);
  const offset = Number(req.query.offset);
  const { rows } = await pool.query('SELECT * FROM products ORDER BY id LIMIT $1 OFFSET $2', [limit, offset]);
  res.json(rows);
});
