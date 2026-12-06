import express from 'express';
import { pool } from './db';

export const router = express.Router();

router.post('/orders', async (req, res) => {
  const { productId, quantity, comment } = req.body;
  if (typeof productId !== 'number') return res.status(422).json({ message: 'productId' });
  await pool.query(
    'INSERT INTO orders (product_id, quantity, comment) VALUES ($1, $2, $3)',
    [productId, quantity, comment]);
  res.sendStatus(201);
});
