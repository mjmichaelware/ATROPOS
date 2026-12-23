/* SPDX-License-Identifier: AGPL-3.0-only */

export interface ResolvedSpecGraphEndpoint {
  baseUrl: string;
  isProduction: boolean;
  isHttps: boolean;
}

/** ATOM 19.2: which SpecGraph server a request goes to. Nothing is assumed: an installation that names none has none. */
export class ProductionEndpointResolutionEngine {
  public static resolveEndpoint(overrideUrl?: string): ResolvedSpecGraphEndpoint {
    const address = overrideUrl || process.env.NEXT_PUBLIC_SPECGRAPH_API_URL;
    if (!address) {
      throw new Error('No SpecGraph server is set. Set NEXT_PUBLIC_SPECGRAPH_API_URL to its address.');
    }
    const url = new URL(address);
    const isProduction = process.env.NODE_ENV === 'production';
    if (isProduction && (url.hostname === 'localhost' || url.hostname === '127.0.0.1')) {
      throw new Error(`A published site cannot use a SpecGraph server on the visitor's own device: ${address}`);
    }
    return { baseUrl: url.origin, isProduction, isHttps: url.protocol === 'https:' };
  }
}
