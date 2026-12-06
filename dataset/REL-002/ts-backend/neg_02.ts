import express from 'express';
import Joi from 'joi';
import { pool } from './db';

const pageQuery = Joi.object({
  limit: Joi.number().integer().min(1).max(100).default(20),
  offset: Joi.number().integer().min(0).default(0),
});

export const router = express.Router();

router.get('/products', async (req, res) => {
  const { error, value } = pageQuery.validate(req.query);
  if (error) return res.status(422).json({ message: error.message });
  const { rows } = await pool.query('SELECT * FROM products ORDER BY id LIMIT $1 OFFSET $2', [value.limit, value.offset]);
  res.json(rows);
});
