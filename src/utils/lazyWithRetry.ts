import { ComponentType, lazy } from 'react';

export function isDynamicImportError(error: unknown): boolean {
  const msg = error instanceof Error ? error.message : String(error || '');
  return (
    msg.includes('Failed to fetch dynamically imported module') ||
    msg.includes('Importing a module script failed') ||
    msg.includes('error loading dynamically imported module') ||
    msg.includes('ChunkLoadError') ||
    msg.includes('Loading chunk')
  );
}

export function lazyWithRetry<T extends ComponentType<any>>(
  factory: () => Promise<{ default: T }>,
  moduleKey: string
) {
  return lazy(async () => {
    const delaysMs = [0, 450, 1100];
    let lastError: unknown;
    for (let i = 0; i < delaysMs.length; i += 1) {
      if (delaysMs[i] > 0) {
        await new Promise((resolve) => setTimeout(resolve, delaysMs[i]));
      }
      try {
        return await factory();
      } catch (err) {
        lastError = err;
        if (!isDynamicImportError(err)) {
          throw err;
        }
      }
    }

    if (typeof window !== 'undefined' && typeof sessionStorage !== 'undefined') {
      const guardKey = `safar_chunk_reload_${moduleKey}`;
      try {
        const lastReload = Number(sessionStorage.getItem(guardKey) || '0');
        if (!lastReload || Date.now() - lastReload > 30_000) {
          sessionStorage.setItem(guardKey, String(Date.now()));
          window.location.reload();
          return await new Promise<{ default: T }>(() => {});
        }
      } catch {
        // Ignore sessionStorage restrictions
      }
    }

    throw lastError;
  });
}
