import { Request, Response } from "express";

export const TOKEN_STORAGE_KEY = "refresh_token";
const TOKEN_CLAIM = "access_token";

export function readSession(req: Request, res: Response) {
  const token = req.cookies[TOKEN_STORAGE_KEY];
  res.json({ claim: TOKEN_CLAIM, present: Boolean(token) });
}
