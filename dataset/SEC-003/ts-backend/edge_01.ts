import express from 'express';
import { pool } from './db';
import { requireAuth } from './auth';

export const router = express.Router();

router.delete('/notes/:id', requireAuth, async (req, res) => {
  await pool.query('DELETE FROM notes WHERE id = $1', [req.params.id]);
  res.sendStatus(204);
});
