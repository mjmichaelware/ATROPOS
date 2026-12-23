/* SPDX-License-Identifier: AGPL-3.0-only */

import { readAddress, saveAddress, savedAddress } from '@/lib/config/saved-address';

const KEY = 'atropos.specgraph.address';

/** The SpecGraph Foundry website this installation uses, or null when nobody has named one. */
export function specGraphWebUrl(): string | null {
  return savedAddress(KEY) ?? readAddress(process.env.NEXT_PUBLIC_SPECGRAPH_WEB_URL);
}

export const saveSpecGraphWebUrl = (value: string): boolean => saveAddress(KEY, value);
