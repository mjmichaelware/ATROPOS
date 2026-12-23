/* SPDX-License-Identifier: AGPL-3.0-only */
import { afterEach, describe, expect, it, vi } from 'vitest';
import { engineBaseUrl, saveEngineAddress } from '@/lib/engine/address';
import { saveSpecGraphWebUrl, specGraphWebUrl } from '@/lib/specgraph/web-address';
import { readAddress } from './saved-address';

afterEach(() => {
  window.localStorage.clear();
  vi.unstubAllEnvs();
});

describe('addresses a person sets in this browser', () => {
  it('keeps only what a browser can call', () => {
    expect(readAddress(' https://engine.example/path ')).toBe('https://engine.example');
    expect(readAddress('javascript:alert(1)')).toBeNull();
    expect(readAddress('https://me:secret@engine.example')).toBeNull();
    expect(readAddress('not an address')).toBeNull();
  });

  it('uses the saved engine, then the one the site was built with, then this device', () => {
    vi.stubEnv('NEXT_PUBLIC_ATROPOS_BRIDGE_URL', '');
    expect(engineBaseUrl()).toBe('http://127.0.0.1:4317');
    vi.stubEnv('NEXT_PUBLIC_ATROPOS_BRIDGE_URL', 'https://built.example');
    expect(engineBaseUrl()).toBe('https://built.example');
    expect(saveEngineAddress('https://mine.example')).toBe(true);
    expect(engineBaseUrl()).toBe('https://mine.example');
  });

  it('refuses a wrong address without losing the saved one, and an empty one removes it', () => {
    saveEngineAddress('https://mine.example');
    expect(saveEngineAddress('nonsense')).toBe(false);
    expect(engineBaseUrl()).toBe('https://mine.example');
    expect(saveEngineAddress('')).toBe(true);
    expect(engineBaseUrl()).not.toBe('https://mine.example');
  });

  it('names no SpecGraph website until somebody does', () => {
    vi.stubEnv('NEXT_PUBLIC_SPECGRAPH_WEB_URL', '');
    expect(specGraphWebUrl()).toBeNull();
    saveSpecGraphWebUrl('https://graph.example');
    expect(specGraphWebUrl()).toBe('https://graph.example');
  });
});
