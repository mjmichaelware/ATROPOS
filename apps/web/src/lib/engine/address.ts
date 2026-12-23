/* SPDX-License-Identifier: AGPL-3.0-only */

import { readAddress, saveAddress, savedAddress } from '@/lib/config/saved-address';

const KEY = 'atropos.engine.address';
const LOCAL = 'http://127.0.0.1:4317';

/** Which engine this browser talks to: the address saved here, else the one this site was built with. */
export function engineBaseUrl(): string {
  return savedAddress(KEY) ?? readAddress(process.env.NEXT_PUBLIC_ATROPOS_BRIDGE_URL) ?? LOCAL;
}

export const saveEngineAddress = (value: string): boolean => saveAddress(KEY, value);
