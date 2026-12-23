/* SPDX-License-Identifier: AGPL-3.0-only */

import type { SyntaxErrorDetail } from './wasm-engine';

const CLOSER: Readonly<Record<string, string>> = { '{': '}', '[': ']', '(': ')' };

/** Comments and quoted text, blanked out so that a bracket inside them is not counted. Line breaks stay. */
const NOT_CODE = /\/\*[\s\S]*?\*\/|\/\/[^\n]*|"""[\s\S]*?"""|"(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'/g;

interface Place {
  readonly bracket: string;
  readonly line: number;
  readonly column: number;
}

/** Every bracket of the source that has no partner. */
export function unmatchedBrackets(source: string): SyntaxErrorDetail[] {
  const code = source.replace(NOT_CODE, (text) => text.replace(/[^\n]/g, ' '));
  const open: Place[] = [];
  const alone: Place[] = [];

  code.split('\n').forEach((text, row) => {
    for (let column = 0; column < text.length; column += 1) {
      const bracket = text[column];
      if (bracket in CLOSER) {
        open.push({ bracket, line: row + 1, column });
      } else if (bracket === '}' || bracket === ']' || bracket === ')') {
        const last = open.at(-1);
        if (last && CLOSER[last.bracket] === bracket) open.pop();
        else alone.push({ bracket, line: row + 1, column });
      }
    }
  });

  return [...alone, ...open].map(({ bracket, line, column }) => ({
    message: `'${bracket}' has no matching bracket`,
    line,
    column,
    length: 1,
    severity: 'error',
  }));
}
