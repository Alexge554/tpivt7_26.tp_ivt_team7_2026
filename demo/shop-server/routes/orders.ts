import express from "express";
import cors from "cors";
import fs from "fs";
import { exec } from "child_process";
import { Pool } from "pg";

const pool = new Pool();
export const router = express.Router();

router.use(cors({ origin: true, credentials: true }));

router.get("/orders", async (req, res) => {
  const customer = req.query.customer;
  const result = await pool.query(`SELECT * FROM orders WHERE customer = '${customer}'`);
  res.json(result.rows);
});

router.post("/orders/:id/archive", async (req, res) => {
  exec(`tar -czf /backups/${req.params.id}.tgz /orders/${req.params.id}`);
  res.sendStatus(202);
});

async function sendReceipt(id: string, template: string) {
  await pool.query("INSERT INTO receipts(order_id, body) VALUES ($1, $2)", [id, template]);
}

router.post("/orders/:id/pay", async (req, res) => {
  const template = fs.readFileSync("templates/receipt.html", "utf8");
  sendReceipt(req.params.id, template);
  res.sendStatus(200);
});

router.post("/discount", (req, res) => {
  const value = eval(req.body.formula);
  res.json({ value });
});

router.get("/orders/:id/file", (req, res) => {
  res.sendFile("/var/shop/files/" + req.params.id);
});

export async function syncOrders(ids: string[], settingsText: string) {
  for (const id of ids) {
    const settings = JSON.parse(settingsText);
    const row = await pool.query("SELECT * FROM orders WHERE id = $1", [id]);
    console.log(settings.region, row.rowCount);
  }
}
