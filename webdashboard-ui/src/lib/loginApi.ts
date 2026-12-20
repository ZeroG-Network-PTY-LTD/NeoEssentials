import type { AuthUser } from './auth';

/**
 * The login calls of the mod's /api/auth/* (see docs/dashboard-login.md). These run before there
 * is a session, so they use plain fetch() with no Authorization header (a stale session token
 * must never be sent as a Bearer here: the mod would take it for an API key attempt).
 */

/** An error answer from the mod: a stable code ("not_online", "rate_limited" ...) and a text. */
export class LoginError extends Error {
  constructor(
    public code: string,
    message: string,
    public status: number,
  ) {
    super(message);
  }
}

async function call<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(path, {
    ...init,
    headers: { 'Content-Type': 'application/json', ...(init?.headers ?? {}) },
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok || data.success === false) {
    throw new LoginError(String(data.error ?? 'error'), data.message ?? data.error ?? `Request failed (${res.status}).`, res.status);
  }
  return data as T;
}

export interface LoginOptions {
  discordLogin: boolean;
}

/** What the login page may offer. Falls back to "no Discord" when the mod cannot say. */
export async function loginOptions(): Promise<LoginOptions> {
  try {
    const data = await call<{ discordLogin?: boolean }>('/api/auth/options');
    return { discordLogin: Boolean(data.discordLogin) };
  } catch {
    return { discordLogin: false };
  }
}

export interface ConfirmStarted {
  requestId: string;
  matchCode: string;
  expiresIn: number;
}

/** Asks the mod to show Confirm/Deny to this player in game. */
export function confirmStart(minecraftName: string, method: 'minecraft' | 'discord' = 'minecraft'): Promise<ConfirmStarted> {
  return call<ConfirmStarted>('/api/auth/confirm/start', {
    method: 'POST',
    body: JSON.stringify({ minecraftName, ...(method === 'discord' ? { method } : {}) }),
  });
}

export interface SessionAnswer {
  sessionId: string;
  user: AuthUser;
}

export type ConfirmStatus = { status: 'pending' | 'denied' | 'expired' } | ({ status: 'confirmed' } & SessionAnswer);

export function confirmStatus(requestId: string): Promise<ConfirmStatus> {
  return call<ConfirmStatus>(`/api/auth/confirm/status?requestId=${encodeURIComponent(requestId)}`);
}

/** Uses the one-time link token from /dashboard. */
export function redeemLink(token: string): Promise<SessionAnswer> {
  return call<SessionAnswer>('/api/auth/link/redeem', { method: 'POST', body: JSON.stringify({ token }) });
}
