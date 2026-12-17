import { describe, expect, it } from 'vitest';
import { isDynamicImportError } from '../lazyWithRetry';

describe('lazyWithRetry.isDynamicImportError', () => {
  it('detects dynamic module fetch and chunk load errors', () => {
    expect(
      isDynamicImportError(
        new TypeError(
          'Failed to fetch dynamically imported module: https://example.com/src/components/screens/AdminBackendView.tsx'
        )
      )
    ).toBe(true);
    expect(
      isDynamicImportError(new Error('Importing a module script failed.'))
    ).toBe(true);
    expect(
      isDynamicImportError(new Error('ChunkLoadError: Loading chunk 42 failed.'))
    ).toBe(true);
  });

  it('does not treat unrelated runtime or permission errors as chunk errors', () => {
    expect(
      isDynamicImportError(new Error('Missing or insufficient permissions.'))
    ).toBe(false);
    expect(isDynamicImportError(new SyntaxError('Unexpected token'))).toBe(false);
    expect(isDynamicImportError(null)).toBe(false);
  });
});
