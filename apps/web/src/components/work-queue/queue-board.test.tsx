/* SPDX-License-Identifier: AGPL-3.0-only */
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { QueueBoard } from './queue-board';

const waiting = {
  id: 'q-1', task: 'Write the parser', state: 'QUEUED', checkpoint: 'CREATED', attempts: 0, maxAttempts: 3,
  terminal: false, failureReason: '', evidence: '', createdAt: '2026-01-02T00:00:00Z', updatedAt: '2026-01-02T00:00:00Z',
};

/** Answers each engine address with its own reply and remembers what was sent. */
function engineAnswers(replies: Record<string, { status?: number; body: unknown }>) {
  const sent: Array<{ path: string; body: unknown }> = [];
  vi.stubGlobal('fetch', vi.fn(async (address: string, init?: RequestInit) => {
    const path = new URL(address).pathname;
    if (init?.method === 'POST') sent.push({ path, body: JSON.parse(String(init.body)) });
    const reply = replies[path] ?? { status: 404, body: { detail: 'no such address', remedy: 'none' } };
    return new Response(JSON.stringify(reply.body), { status: reply.status ?? 200 });
  }));
  return sent;
}

afterEach(() => vi.unstubAllGlobals());

describe('the queue board', () => {
  it('shows the entries the engine has, in the lane of their state', async () => {
    engineAnswers({ '/v1/queue': { body: { count: 1, throttled: false, entries: [waiting] } } });
    render(<QueueBoard />);
    const lane = await screen.findByRole('region', { name: 'Waiting' });
    expect(lane).toHaveTextContent('Write the parser');
    expect(screen.getByRole('region', { name: 'Finished' })).toHaveTextContent('Finished (0)');
  });

  it('says why when the engine refuses, and shows no work', async () => {
    engineAnswers({ '/v1/queue': { status: 503, body: { detail: 'The queue cannot be read.', remedy: 'Check the disk.' } } });
    render(<QueueBoard />);
    expect(await screen.findByText('The queue cannot be read.')).toBeInTheDocument();
    expect(screen.getByText('Check the disk.')).toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Waiting' })).toBeNull();
  });

  it('adds work through the engine and keeps what was typed when it is refused', async () => {
    const sent = engineAnswers({
      '/v1/queue': { body: { count: 0, throttled: false, entries: [] } },
      '/v1/command': { body: { ok: false, command: '/agent enqueue', output: '', failure: 'The queue is full.' } },
    });
    render(<QueueBoard />);
    const box = screen.getByLabelText('What should be done?');
    fireEvent.change(box, { target: { value: 'Fix the\nlogin page' } });
    fireEvent.click(screen.getByRole('button', { name: 'Add to the queue' }));
    expect(await screen.findByText('The queue is full.')).toBeInTheDocument();
    expect(box).toHaveValue('Fix the\nlogin page');
    await waitFor(() => expect(sent[0].body).toMatchObject({ command: '/agent enqueue Fix the login page' }));
  });
});
