import express from 'express';
import { requireAuth, requireRole } from './auth';
import { pool } from './db';

export const router = express.Router();
router.use(requireAuth, requireRole('admin'));

router.post('/admin/announcements', async (req, res) => {
  await pool.query('INSERT INTO announcements (text) VALUES ($1)', [req.body.text]);
  res.sendStatus(201);
});
