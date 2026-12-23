/* SPDX-License-Identifier: AGPL-3.0-only */
/**
 * ATOM EX13: SUPABASE POSTGRESQL DIRECT SCHEMA AND QUERY INTEGRATION
 *
 * Lists the tables of the user's own Supabase project and calls its RPC functions from an IDE tab.
 * The project and its keys come from the caller. None is built in, and a service-role key must never
 * reach a browser: it passes every row-level rule.
 */

export interface SupabaseProjectConfig {
  projectUrl: string;
  anonKey: string;
  /** The signed-in user's token. Without one, requests run as the anonymous role. */
  accessToken?: string;
}

export interface TableSchemaInfo {
  tableName: string;
  columnNames: string[];
}

export interface SchemaInspection {
  tables: TableSchemaInfo[];
  error?: string;
}

export interface SqlQueryResult<T = unknown> {
  rows: T[];
  rowCount: number;
  durationMs: number;
  error?: string;
}

interface OpenApiSpec {
  definitions?: Record<string, { properties?: Record<string, unknown> }>;
}

export class SupabaseDirectQueryIntegration {
  constructor(private readonly config: SupabaseProjectConfig) {
    if (!config.projectUrl || !config.anonKey) {
      throw new Error("A Supabase project URL and its publishable key are required.");
    }
  }

  public getProjectUrl(): string {
    return this.config.projectUrl;
  }

  /** The tables this user may see. When the project does not answer, the error says so and the list is empty. */
  public async inspectSchemaTables(): Promise<SchemaInspection> {
    try {
      const res = await fetch(`${this.config.projectUrl}/rest/v1/`, { headers: this.headers() });
      if (!res.ok) {
        return { tables: [], error: `Supabase answered ${res.status}` };
      }
      const spec = (await res.json()) as OpenApiSpec;
      return {
        tables: Object.entries(spec.definitions ?? {}).map(([tableName, definition]) => ({
          tableName,
          columnNames: Object.keys(definition.properties ?? {}),
        })),
      };
    } catch (err) {
      return { tables: [], error: messageOf(err) };
    }
  }

  public async executeSqlRpc<T = unknown>(
    rpcFunctionName: string,
    params: Record<string, unknown> = {},
  ): Promise<SqlQueryResult<T>> {
    const startTime = Date.now();
    const failed = (error: string): SqlQueryResult<T> => ({
      rows: [],
      rowCount: 0,
      durationMs: Date.now() - startTime,
      error,
    });
    try {
      const res = await fetch(`${this.config.projectUrl}/rest/v1/rpc/${encodeURIComponent(rpcFunctionName)}`, {
        method: "POST",
        headers: { "Content-Type": "application/json", ...this.headers() },
        body: JSON.stringify(params),
      });
      if (!res.ok) {
        return failed(await res.text());
      }
      const data = (await res.json()) as T | T[];
      const rows = Array.isArray(data) ? data : [data];
      return { rows, rowCount: rows.length, durationMs: Date.now() - startTime };
    } catch (err) {
      return failed(messageOf(err));
    }
  }

  private headers(): Record<string, string> {
    return {
      apikey: this.config.anonKey,
      Authorization: `Bearer ${this.config.accessToken ?? this.config.anonKey}`,
    };
  }
}

function messageOf(err: unknown): string {
  return err instanceof Error ? err.message : String(err);
}
