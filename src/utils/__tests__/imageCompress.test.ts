import { describe, expect, it } from 'vitest';
import { sanitizeProofImageDataUrl } from '../imageCompress';

describe('imageCompress.sanitizeProofImageDataUrl', () => {
  it('accepts valid JPEG and PNG base64 data URLs and empty strings', () => {
    const jpeg = 'data:image/jpeg;base64,/9j/4AAQSkZJRgABAQEASABIAAD/';
    const png = 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAAB';

    expect(sanitizeProofImageDataUrl(jpeg)).toBe(jpeg);
    expect(sanitizeProofImageDataUrl(`  ${png}  `)).toBe(png);
    expect(sanitizeProofImageDataUrl('')).toBe('');
    expect(sanitizeProofImageDataUrl('   ')).toBe('');
  });

  it('rejects non-strings, SVG/HTML/WebP data URLs, invalid characters, and oversized payloads', () => {
    expect(sanitizeProofImageDataUrl(null)).toBe('');
    expect(sanitizeProofImageDataUrl(12345)).toBe('');
    expect(
      sanitizeProofImageDataUrl('data:image/svg+xml;base64,PHN2Zz48L3N2Zz4=')
    ).toBe('');
    expect(
      sanitizeProofImageDataUrl('data:text/html;base64,PHNjcmlwdD4=')
    ).toBe('');
    expect(
      sanitizeProofImageDataUrl('data:image/webp;base64,UklGRh4AAABXRUJQ')
    ).toBe('');
    expect(
      sanitizeProofImageDataUrl('data:image/jpeg;base64,abc<script>alert(1)')
    ).toBe('');
    expect(
      sanitizeProofImageDataUrl(`data:image/jpeg;base64,${'A'.repeat(120_000)}`)
    ).toBe('');
  });
});
