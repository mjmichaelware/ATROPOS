/* SPDX-License-Identifier: AGPL-3.0-only */
import { fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SovereignConversationWorkstation } from './sovereign-conversation-workstation';

afterEach(() => vi.unstubAllGlobals());

describe('conversations with the engine', () => {
  it('starts one by writing, and shows what the engine kept of it', async () => {
    const session = { id: 's-1', title: 'Hello engine', turnCount: 2, createdAt: '2026-01-02T00:00:00Z', updatedAt: '2026-01-02T00:00:00Z' };
    const turns = [
      { id: 't-1', author: 'operator', text: 'Hello engine', at: '2026-01-02T00:00:00Z' },
      { id: 't-2', author: 'engine', text: 'Queued as q-7.', at: '2026-01-02T00:00:01Z' },
    ];
    let opened = false;
    const sent: string[] = [];
    vi.stubGlobal('fetch', vi.fn(async (address: string, init?: RequestInit) => {
      const url = new URL(address);
      let body: unknown;
      if (init?.method === 'POST') {
        sent.push(`${url.pathname}${url.search} ${String(init.body)}`);
        opened = true;
        body = url.pathname === '/v1/sessions' ? { ok: true, session } : { ok: true, accepted: turns[0], reply: turns[1] };
      } else {
        body = url.pathname === '/v1/sessions' ? { count: 0, sessions: opened ? [session] : [] } : { count: 2, turns };
      }
      return new Response(JSON.stringify(body), { status: 200 });
    }));

    render(<SovereignConversationWorkstation />);
    fireEvent.change(await screen.findByLabelText('Message to the engine'), { target: { value: 'Hello engine' } });
    fireEvent.click(screen.getByRole('button', { name: 'Send' }));

    expect(await screen.findByText('Queued as q-7.')).toBeInTheDocument();
    expect(sent).toEqual([
      '/v1/sessions?title=Hello%20engine {}',
      '/v1/message?session=s-1 {"text":"Hello engine"}',
    ]);
  });
});
