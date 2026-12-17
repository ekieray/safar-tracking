import { describe, expect, it } from 'vitest';
import {
  parseJwtSegment,
  validateFirebaseClaims,
} from '../firebaseTokenVerifier';

function encodeSegment(obj: unknown): string {
  return Buffer.from(JSON.stringify(obj), 'utf8').toString('base64url');
}

describe('firebaseTokenVerifier', () => {
  const projectId = 'excellent-victor-7v0ns';
  const nowSec = 1_800_000_000;

  it('parses valid JWT base64url JSON segments and rejects malformed input', () => {
    const seg = encodeSegment({ alg: 'RS256', kid: 'abc-123' });
    expect(parseJwtSegment(seg)).toEqual({ alg: 'RS256', kid: 'abc-123' });

    expect(() => parseJwtSegment('')).toThrow();
    expect(() => parseJwtSegment(encodeSegment(['not', 'object']))).toThrow();
  });

  it('validates legitimate Firebase ID token claims', () => {
    const caller = validateFirebaseClaims(
      {
        aud: projectId,
        iss: `https://securetoken.google.com/${projectId}`,
        sub: 'user-uid-123',
        exp: nowSec + 3600,
        iat: nowSec - 60,
        auth_time: nowSec - 60,
        email: '  jamaah@example.com ',
        email_verified: true,
      },
      projectId,
      nowSec
    );

    expect(caller).toEqual({
      uid: 'user-uid-123',
      email: 'jamaah@example.com',
      emailVerified: true,
    });
  });

  it('rejects expired, mismatched aud/iss, missing sub, and future iat claims', () => {
    const base = {
      aud: projectId,
      iss: `https://securetoken.google.com/${projectId}`,
      sub: 'user-uid-123',
      exp: nowSec + 3600,
      iat: nowSec - 60,
      auth_time: nowSec - 60,
    };

    expect(() =>
      validateFirebaseClaims({ ...base, exp: nowSec - 60 }, projectId, nowSec)
    ).toThrow(/expired/i);

    expect(() =>
      validateFirebaseClaims({ ...base, aud: 'other-project' }, projectId, nowSec)
    ).toThrow(/audience/i);

    expect(() =>
      validateFirebaseClaims(
        { ...base, iss: 'https://securetoken.google.com/other-project' },
        projectId,
        nowSec
      )
    ).toThrow(/issuer/i);

    expect(() =>
      validateFirebaseClaims({ ...base, sub: '   ' }, projectId, nowSec)
    ).toThrow(/subject/i);

    expect(() =>
      validateFirebaseClaims({ ...base, iat: nowSec + 600 }, projectId, nowSec)
    ).toThrow(/future/i);

    expect(() => validateFirebaseClaims(base, '  ', nowSec)).toThrow(
      /project id/i
    );
  });
});
