/* SPDX-License-Identifier: AGPL-3.0-only */

/** Web addresses a person may set in this browser, over the ones the site was built with. */

/** The address as it is called, or null when it is not one a browser can call. */
export function readAddress(value: string | null | undefined): string | null {
  if (!value?.trim()) return null;
  try {
    const url = new URL(value.trim());
    if (url.protocol !== 'http:' && url.protocol !== 'https:') return null;
    if (url.username || url.password) return null;
    return url.origin;
  } catch {
    return null;
  }
}

export function savedAddress(key: string): string | null {
  if (typeof window === 'undefined') return null;
  try {
    return readAddress(window.localStorage.getItem(key));
  } catch {
    return null; // A browser may forbid storage; the built-in address still works.
  }
}

/** Remembers an address; an empty one goes back to the site's own. False when it is not an address or cannot be kept. */
export function saveAddress(key: string, value: string): boolean {
  const address = readAddress(value);
  if (!address && value.trim()) return false;
  try {
    if (address) window.localStorage.setItem(key, address);
    else window.localStorage.removeItem(key);
    return true;
  } catch {
    return false;
  }
}
