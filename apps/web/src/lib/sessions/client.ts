/* SPDX-License-Identifier: AGPL-3.0-only */

import { readEngine, writeEngine, type EngineFailure, type EngineResult } from '@/lib/engine/client';

/**
 * The bridge conversation list (F-WEB-002).
 *
 * Mirrors `BridgeSessionHandler.sessionJson` exactly: id, title, turnCount,
 * createdAt, updatedAt. A session-first home needs a session list that is the
 * engine's own — a locally invented list would show conversations the engine
 * does not know it had, and hide ones it did.
 */

export interface BridgeSession {
  readonly id: string;
  readonly title: string;
  readonly turnCount: number;
  readonly createdAt: string;
  readonly updatedAt: string;
}

export type SessionsResult =
  | { ok: true; data: BridgeSession[] }
  | ({ ok: false } & Omit<EngineFailure, 'ok'>);

export async function readSessions(): Promise<SessionsResult> {
  const result = await readEngine<{ count: number; sessions: BridgeSession[] }>('/v1/sessions');
  if (!result.ok) return result;
  // The wire carries a count beside the list; the surface consumes the list.
  return { ok: true, data: result.data.sessions ?? [] };
}

export const sessions = { read: readSessions };

/** Most recently updated first — what an operator returns to. */
export function mostRecentFirst(list: readonly BridgeSession[]): BridgeSession[] {
  return [...list].sort((a, b) => b.updatedAt.localeCompare(a.updatedAt));
}

/** One turn of a conversation, as `GET /v1/messages` sends it. */
export interface ConversationTurn {
  readonly id: string;
  readonly author: 'operator' | 'engine';
  readonly text: string;
  readonly at: string;
}

export interface TurnsPayload {
  readonly count: number;
  readonly turns: readonly ConversationTurn[];
}

/** The engine refuses a longer message. */
export const MESSAGE_LIMIT = 8000;

const TITLE_LENGTH = 60;

export function messagesPath(sessionId: string): string {
  return `/v1/messages?session=${encodeURIComponent(sessionId)}`;
}

/** Opens a conversation named after the first thing said in it. */
export function openSession(firstMessage: string): Promise<EngineResult<{ ok: true; session: BridgeSession }>> {
  const title = firstMessage.trim().replace(/\s+/g, ' ').slice(0, TITLE_LENGTH);
  return writeEngine(`/v1/sessions?title=${encodeURIComponent(title)}`, {});
}

export function sendMessage(sessionId: string, text: string): Promise<EngineResult<{ ok: true; reply: ConversationTurn }>> {
  return writeEngine(`/v1/message?session=${encodeURIComponent(sessionId)}`, { text });
}
