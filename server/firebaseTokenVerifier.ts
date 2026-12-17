import crypto from 'node:crypto';

const FIREBASE_CERTS_URL =
  'https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com';

export interface VerifiedFirebaseCaller {
  uid: string;
  email: string;
  emailVerified: boolean;
}

interface CertCacheState {
  certs: Record<string, string>;
  expiresAtMs: number;
}

let certCache: CertCacheState = {
  certs: {},
  expiresAtMs: 0,
};

function decodeBase64UrlToBuffer(segment: string): Buffer {
  const normalized = segment.replace(/-/g, '+').replace(/_/g, '/');
  const padLen = (4 - (normalized.length % 4)) % 4;
  return Buffer.from(normalized + '='.repeat(padLen), 'base64');
}

export function parseJwtSegment(segment: string): Record<string, unknown> {
  if (!segment || typeof segment !== 'string') {
    throw new Error('Token segment missing');
  }
  const json = decodeBase64UrlToBuffer(segment).toString('utf8');
  const parsed = JSON.parse(json) as unknown;
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    throw new Error('Invalid JWT JSON segment');
  }
  return parsed as Record<string, unknown>;
}

export function validateFirebaseClaims(
  claims: Record<string, unknown>,
  projectId: string,
  nowSec = Math.floor(Date.now() / 1000)
): VerifiedFirebaseCaller {
  const cleanProjectId = projectId.trim();
  if (!cleanProjectId) {
    throw new Error('Firebase project ID is not configured');
  }

  const aud = typeof claims.aud === 'string' ? claims.aud : '';
  const iss = typeof claims.iss === 'string' ? claims.iss : '';
  const sub = typeof claims.sub === 'string' ? claims.sub.trim() : '';
  const exp = typeof claims.exp === 'number' ? claims.exp : 0;
  const iat = typeof claims.iat === 'number' ? claims.iat : 0;
  const authTime = typeof claims.auth_time === 'number' ? claims.auth_time : iat;

  if (aud !== cleanProjectId) {
    throw new Error('Token audience mismatch');
  }
  if (iss !== `https://securetoken.google.com/${cleanProjectId}`) {
    throw new Error('Token issuer mismatch');
  }
  if (!sub || sub.length > 128) {
    throw new Error('Token subject invalid');
  }
  if (!Number.isFinite(exp) || exp <= nowSec - 30) {
    throw new Error('Token expired');
  }
  if (!Number.isFinite(iat) || iat > nowSec + 300) {
    throw new Error('Token issued in the future');
  }
  if (!Number.isFinite(authTime) || authTime > nowSec + 300) {
    throw new Error('Token auth_time invalid');
  }

  const email = typeof claims.email === 'string' ? claims.email.trim().slice(0, 160) : '';
  const emailVerified = Boolean(claims.email_verified);

  return {
    uid: sub,
    email,
    emailVerified,
  };
}

function parseMaxAgeSeconds(cacheControlHeader: string | null): number {
  if (!cacheControlHeader) return 3600;
  const match = /max-age=(\d+)/i.exec(cacheControlHeader);
  if (!match) return 3600;
  const parsed = Number(match[1]);
  if (!Number.isFinite(parsed) || parsed < 60) return 300;
  return Math.min(86_400, parsed);
}

async function getFirebasePublicCerts(forceRefresh = false): Promise<Record<string, string>> {
  const now = Date.now();
  if (!forceRefresh && now < certCache.expiresAtMs && Object.keys(certCache.certs).length > 0) {
    return certCache.certs;
  }

  const response = await fetch(FIREBASE_CERTS_URL);
  if (!response.ok) {
    if (Object.keys(certCache.certs).length > 0) {
      return certCache.certs;
    }
    throw new Error(`Failed to fetch Firebase public certs (${response.status})`);
  }

  const certs = (await response.json()) as Record<string, string>;
  const maxAgeSec = parseMaxAgeSeconds(response.headers.get('cache-control'));
  certCache = {
    certs,
    expiresAtMs: now + maxAgeSec * 1000,
  };
  return certs;
}

export async function verifyFirebaseIdToken(
  token: string,
  projectId: string
): Promise<VerifiedFirebaseCaller> {
  const cleanToken = token.trim();
  const parts = cleanToken.split('.');
  if (parts.length !== 3) {
    throw new Error('Invalid JWT format');
  }
  const [headerB64, payloadB64, signatureB64] = parts;
  const header = parseJwtSegment(headerB64);
  const claims = parseJwtSegment(payloadB64);

  if (header.alg !== 'RS256') {
    throw new Error('Unsupported token algorithm');
  }
  const kid = typeof header.kid === 'string' ? header.kid.trim() : '';
  if (!kid) {
    throw new Error('Token key ID missing');
  }

  let certs = await getFirebasePublicCerts(false);
  let pem = certs[kid];
  if (!pem) {
    certs = await getFirebasePublicCerts(true);
    pem = certs[kid];
  }
  if (!pem) {
    throw new Error('Unknown signing certificate');
  }

  const verifier = crypto.createVerify('RSA-SHA256');
  verifier.update(`${headerB64}.${payloadB64}`);
  verifier.end();
  const signatureBuf = decodeBase64UrlToBuffer(signatureB64);
  if (!verifier.verify(pem, signatureBuf)) {
    throw new Error('Invalid token signature');
  }

  return validateFirebaseClaims(claims, projectId);
}
