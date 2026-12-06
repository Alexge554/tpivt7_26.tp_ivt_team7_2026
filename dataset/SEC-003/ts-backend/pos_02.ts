import express from 'express';
import { pool } from './db';

export const router = express.Router();

router.put('/users/:id/role', async (req, res) => {
  await pool.query('UPDATE users SET role = $1 WHERE id = $2', [req.body.role, req.params.id]);
  res.sendStatus(204);
});
