import 'dotenv/config';
import express from 'express';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import type { NextFunction, Request, Response } from 'express';
import { GoogleGenAI, ThinkingLevel } from '@google/genai';

import fs from 'node:fs';
import { WebSocketServer, WebSocket } from 'ws';
import {
  verifyFirebaseIdToken,
  type VerifiedFirebaseCaller,
} from './server/firebaseTokenVerifier.ts';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const DEV_FALLBACK_URL =
  'https://ais-dev-3puhws3li7lokxfmbtgyz4-588877716211.asia-southeast1.run.app';
const SHARED_FALLBACK_URL =
  'https://ais-pre-3puhws3li7lokxfmbtgyz4-588877716211.asia-southeast1.run.app';

function resolveBaseUrl(req: Request): string {
  const envUrl = process.env.APP_URL?.trim();
  if (envUrl) {
    return envUrl.replace(/\/+$/, '');
  }
  const forwardedProto = req.get('x-forwarded-proto') || req.protocol || 'https';
  const host = req.get('host');
  if (host) {
    return `${forwardedProto}://${host}`;
  }
  return DEV_FALLBACK_URL;
}

function escapeHtmlLiteral(value: string): string {
  return value
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function safeScriptJson(value: unknown): string {
  return JSON.stringify(value)
    .replace(/</g, '\\u003c')
    .replace(/>/g, '\\u003e')
    .replace(/&/g, '\\u0026')
    .replace(/\u2028/g, '\\u2028')
    .replace(/\u2029/g, '\\u2029');
}

async function startServer() {
  const app = express();
  app.set('trust proxy', true);
  app.use(express.json({ limit: '256kb' }));
  app.use((_req: Request, res: Response, next) => {
    res.setHeader('X-Content-Type-Options', 'nosniff');
    res.setHeader('Referrer-Policy', 'strict-origin-when-cross-origin');
    next();
  });

  const rateBuckets = new Map<string, { count: number; resetAt: number }>();
  const isRateLimited = (bucketKey: string, maxRequests: number, windowMs: number): boolean => {
    const now = Date.now();
    const current = rateBuckets.get(bucketKey);
    if (!current || current.resetAt <= now) {
      if (rateBuckets.size > 5000) {
        for (const [k, v] of rateBuckets.entries()) {
          if (v.resetAt <= now) rateBuckets.delete(k);
        }
      }
      rateBuckets.set(bucketKey, { count: 1, resetAt: now + windowMs });
      return false;
    }
    if (current.count >= maxRequests) {
      return true;
    }
    current.count += 1;
    return false;
  };

  const getGoogleMapsApiKey = (): string =>
    process.env.GOOGLE_MAPS_API_KEY?.trim() ||
    process.env.VITE_GOOGLE_MAPS_API_KEY?.trim() ||
    '';

  let firebaseAuthDomain = 'excellent-victor-7v0ns.firebaseapp.com';
  let firebaseProjectId = process.env.FIREBASE_PROJECT_ID?.trim() || 'excellent-victor-7v0ns';
  try {
    const rawCfg = fs.readFileSync(path.join(__dirname, 'firebase-applet-config.json'), 'utf8');
    const parsedCfg = JSON.parse(rawCfg) as { authDomain?: string; projectId?: string };
    const candidate = parsedCfg.authDomain?.trim() || '';
    if (/^[a-zA-Z0-9.-]+$/.test(candidate) && candidate.includes('.')) {
      firebaseAuthDomain = candidate;
    }
    const cfgProjectId = parsedCfg.projectId?.trim() || '';
    if (/^[a-z0-9-]+$/i.test(cfgProjectId)) {
      firebaseProjectId = cfgProjectId;
    }
  } catch {
    // Keep default Safar Tracking Firebase config
  }

  const requireFirebaseAuthApi = process.env.REQUIRE_FIREBASE_AUTH_API === 'true';

  const isTrustedRequestOrigin = (req: Request): boolean => {
    const originHeader = req.get('origin')?.trim();
    if (!originHeader) return true;
    try {
      const parsedOrigin = new URL(originHeader);
      const allowedHosts = new Set<string>([
        new URL(DEV_FALLBACK_URL).host,
        new URL(SHARED_FALLBACK_URL).host,
      ]);
      const reqHost = req.get('host')?.trim();
      if (reqHost) allowedHosts.add(reqHost);
      const appUrl = process.env.APP_URL?.trim();
      if (appUrl) {
        try {
          allowedHosts.add(new URL(appUrl).host);
        } catch {
          // Ignore malformed APP_URL
        }
      }
      if (
        parsedOrigin.hostname === 'localhost' ||
        parsedOrigin.hostname === '127.0.0.1'
      ) {
        return true;
      }
      return allowedHosts.has(parsedOrigin.host);
    } catch {
      return false;
    }
  };

  const resolveApiCaller = async (
    req: Request,
    strictRequireAuth: boolean
  ): Promise<
    | { ok: true; caller: VerifiedFirebaseCaller | null }
    | { ok: false; status: number; error: string }
  > => {
    const authHeader = req.get('authorization')?.trim() || '';
    if (authHeader.toLowerCase().startsWith('bearer ')) {
      const token = authHeader.slice(7).trim();
      if (!token) {
        return {
          ok: false,
          status: 401,
          error: 'Token autentikasi kosong. Silakan login ulang.',
        };
      }
      try {
        const caller = await verifyFirebaseIdToken(token, firebaseProjectId);
        return { ok: true, caller };
      } catch {
        return {
          ok: false,
          status: 401,
          error: 'Sesi autentikasi tidak valid atau kedaluwarsa. Silakan muat ulang atau login ulang.',
        };
      }
    }

    if (strictRequireAuth) {
      return {
        ok: false,
        status: 401,
        error: 'Autentikasi akun Firebase diperlukan untuk mengakses fitur ini.',
      };
    }

    return { ok: true, caller: null };
  };

  const serverStartedAt = Date.now();
  let getRadioStats = (): { activeRadioRooms: number; activeRadioPeers: number } => ({
    activeRadioRooms: 0,
    activeRadioPeers: 0,
  });

  app.get('/api/health', (_req: Request, res: Response) => {
    res.setHeader('Cache-Control', 'no-store');
    const radioStats = getRadioStats();
    res.json({
      ok: true,
      service: 'safar-tracking',
      uptimeSec: Math.floor((Date.now() - serverStartedAt) / 1000),
      activeRadioRooms: radioStats.activeRadioRooms,
      activeRadioPeers: radioStats.activeRadioPeers,
      authEnforcementEnabled: requireFirebaseAuthApi,
      timestamp: new Date().toISOString(),
    });
  });

  app.get('/.well-known/assetlinks.json', (_req: Request, res: Response) => {
    const sha256Pattern = /^([0-9A-F]{2}:){31}[0-9A-F]{2}$/;
    const envFingerprints = (process.env.ANDROID_APP_SHA256_FINGERPRINTS || '')
      .split(',')
      .map((item) => item.trim().toUpperCase())
      .filter((item) => sha256Pattern.test(item));

    if (envFingerprints.length > 0) {
      res.setHeader('Content-Type', 'application/json; charset=utf-8');
      res.setHeader('Cache-Control', 'public, max-age=3600');
      res.json([
        {
          relation: ['delegate_permission/common.handle_all_urls'],
          target: {
            namespace: 'android_app',
            package_name: 'com.kangekie.safartracking',
            sha256_cert_fingerprints: envFingerprints,
          },
        },
      ]);
      return;
    }

    const staticAssetLinks = path.join(__dirname, 'public', '.well-known', 'assetlinks.json');
    if (fs.existsSync(staticAssetLinks)) {
      res.setHeader('Content-Type', 'application/json; charset=utf-8');
      res.setHeader('Cache-Control', 'public, max-age=3600');
      res.sendFile(staticAssetLinks);
      return;
    }

    res.status(404).json({ ok: false, error: 'assetlinks.json belum dikonfigurasi.' });
  });

  type AssistantRoleId = 'mutawwif' | 'doa_fast' | 'koordinator';

  const ROLE_CONFIGS: Record<
    AssistantRoleId,
    {
      model: 'gemini-4-hydrogen' | 'gemini-3.1-flash-lite';
      systemInstruction: string;
    }
  > = {
    mutawwif: {
      model: 'gemini-4-hydrogen',
      systemInstruction:
        'Anda adalah Ustadz / Mutawwif Pembimbing Umroh & Haji pada aplikasi Safar Tracking. Jawablah pertanyaan jamaah dalam Bahasa Indonesia yang ramah, santun, terstruktur, dan menenangkan. Jelaskan tata cara manasik (Ihram, Tawaf, Sa’i, Tahallul, Wukuf, Mabit, Jamarat), rukun/wajib, serta adab beribadah di Masjidil Haram & Masjid Nabawi secara ringkas dan akurat.',
    },
    doa_fast: {
      model: 'gemini-3.1-flash-lite',
      systemInstruction:
        'Anda adalah Pemandu Doa & Zikir Cepat Safar Tracking. Berikan bacaan niat, talbiyah, atau doa Umroh & Haji dengan sangat ringkas, cepat dibaca saat beribadah: sertakan tulisan Arab (jika relevan), transliterasi Latin, dan arti singkat dalam Bahasa Indonesia.',
    },
    koordinator: {
      model: 'gemini-4-hydrogen',
      systemInstruction:
        'Anda adalah Koordinator Safar & Keselamatan Rombongan di aplikasi Safar Tracking. Bantu Mutawwif dan jamaah mengenai titik kumpul (Ajyad, Bab Al-Malik, Mas’a, Tan’im, Bir Ali, Arafah, Muzdalifah, Mina), tips mencegah jamaah terpisah, serta langkah antisipasi saat lansia kelelahan atau terpisah dari rombongan.',
    },
  };

  app.options(['/api/gemini/chat', '/api/gemini/chat/'], (_req: Request, res: Response) => {
    res.status(204).end();
  });

  app.post(['/api/gemini/chat', '/api/gemini/chat/'], async (req: Request, res: Response) => {
    if (!isTrustedRequestOrigin(req)) {
      res.status(403).json({
        ok: false,
        error: 'Asal permintaan tidak diizinkan.',
      });
      return;
    }

    const authCheck = await resolveApiCaller(req, requireFirebaseAuthApi);
    if (authCheck.ok === false) {
      res.status(authCheck.status).json({
        ok: false,
        error: authCheck.error,
      });
      return;
    }

    const clientIp = req.ip || 'unknown';
    const rateKey = authCheck.caller
      ? `gemini:uid:${authCheck.caller.uid}`
      : `gemini:ip:${clientIp}`;
    const maxPerMinute = authCheck.caller ? 25 : 8;
    if (isRateLimited(rateKey, maxPerMinute, 60_000)) {
      res.status(429).json({
        ok: false,
        error: 'Terlalu banyak permintaan ke Asisten AI dalam 1 menit. Silakan tunggu sebentar.',
      });
      return;
    }
    const apiKey = process.env.GEMINI_API_KEY?.trim();
    if (!apiKey) {
      res.status(503).json({
        ok: false,
        error:
          'GEMINI_API_KEY belum tersedia di server. Silakan atur kunci API pada panel Settings > Secrets di AI Studio.',
      });
      return;
    }

    const body = req.body as {
      message?: unknown;
      history?: unknown;
      roleId?: unknown;
      context?: {
        guideType?: unknown;
        completedCount?: unknown;
        totalCount?: unknown;
        currentLocationText?: unknown;
      };
    };

    const userMessage =
      typeof body?.message === 'string' ? body.message.trim() : '';
    if (!userMessage || userMessage.length > 2000) {
      res.status(400).json({
        ok: false,
        error: 'Pesan tidak valid atau terlalu panjang (maksimal 2000 karakter).',
      });
      return;
    }

    const roleId: AssistantRoleId =
      body?.roleId === 'doa_fast' || body?.roleId === 'koordinator'
        ? body.roleId
        : 'mutawwif';
    const roleCfg = ROLE_CONFIGS[roleId];

    const formattedHistory: Array<{
      role: 'user' | 'model';
      parts: Array<{ text: string }>;
    }> = [];
    if (Array.isArray(body?.history)) {
      for (const item of body.history.slice(-20)) {
        if (!item || typeof item !== 'object') continue;
        const rawRole = (item as { role?: unknown }).role;
        const rawText = (item as { text?: unknown }).text;
        if (
          (rawRole === 'user' || rawRole === 'model') &&
          typeof rawText === 'string' &&
          rawText.trim().length > 0
        ) {
          const cleanText = rawText.trim().slice(0, 4000);
          if (formattedHistory.length === 0 && rawRole !== 'user') {
            continue;
          }
          const prev = formattedHistory[formattedHistory.length - 1];
          if (prev && prev.role === rawRole) {
            prev.parts.push({ text: cleanText });
          } else {
            formattedHistory.push({
              role: rawRole,
              parts: [{ text: cleanText }],
            });
          }
        }
      }
      if (
        formattedHistory.length > 0 &&
        formattedHistory[formattedHistory.length - 1].role === 'user'
      ) {
        formattedHistory.pop();
      }
    }

    const ctxParts: string[] = [];
    if (body?.context) {
      const gt = body.context.guideType;
      const done = Number(body.context.completedCount);
      const total = Number(body.context.totalCount);
      const loc =
        typeof body.context.currentLocationText === 'string'
          ? body.context.currentLocationText.trim().slice(0, 120)
          : '';
      if (gt === 'umrah' || gt === 'haji') {
        ctxParts.push(
          `Panduan aktif jamaah: ${gt === 'umrah' ? 'Umroh' : 'Haji'}${
            Number.isFinite(done) && Number.isFinite(total) && total > 0
              ? ` (${done}/${total} langkah selesai)`
              : ''
          }.`
        );
      }
      if (loc) {
        ctxParts.push(`Posisi / area jamaah saat ini: ${loc}.`);
      }
    }

    const fullSystemInstruction =
      ctxParts.length > 0
        ? `${roleCfg.systemInstruction}\n\nKonteks jamaah saat ini: ${ctxParts.join(' ')}`
        : roleCfg.systemInstruction;

    try {
      const ai = new GoogleGenAI({
        apiKey,
        httpOptions: {
          headers: {
            'User-Agent': 'aistudio-build',
          },
        },
      });

      const fallbackModel: 'gemini-4-hydrogen' | 'gemini-3.1-flash-lite' =
        roleCfg.model === 'gemini-4-hydrogen' ? 'gemini-3.1-flash-lite' : 'gemini-4-hydrogen';

      const invokeModel = async (
        targetModel: 'gemini-4-hydrogen' | 'gemini-3.1-flash-lite'
      ): Promise<string> => {
        const chat = ai.chats.create({
          model: targetModel,
          config: {
            systemInstruction: fullSystemInstruction,
            ...(targetModel === 'gemini-4-hydrogen'
              ? { thinkingConfig: { thinkingLevel: ThinkingLevel.LOW } }
              : {}),
          },
          history: formattedHistory,
        });
        const geminiTimeoutMs = 45_000;
        const response = await Promise.race([
          chat.sendMessage({ message: userMessage }),
          new Promise<never>((_, reject) => {
            setTimeout(() => {
              reject(new Error('GATEWAY_TIMEOUT: Permintaan ke Gemini API melebihi batas waktu 45 detik.'));
            }, geminiTimeoutMs);
          }),
        ]);
        return (response.text || '').trim();
      };

      const isTransientOverload = (err: unknown): boolean => {
        const msg = (err instanceof Error ? err.message : String(err)).toLowerCase();
        return (
          msg.includes('503') ||
          msg.includes('unavailable') ||
          msg.includes('high demand') ||
          msg.includes('overloaded') ||
          msg.includes('502')
        );
      };

      const attemptOrder: Array<{
        model: 'gemini-4-hydrogen' | 'gemini-3.1-flash-lite';
        delayMs: number;
      }> = [
        { model: roleCfg.model, delayMs: 0 },
        { model: fallbackModel, delayMs: 450 },
        { model: fallbackModel, delayMs: 900 },
      ];

      let replyText = '';
      let usedModel: 'gemini-4-hydrogen' | 'gemini-3.1-flash-lite' = roleCfg.model;
      let lastError: unknown = null;

      for (const attempt of attemptOrder) {
        if (attempt.delayMs > 0) {
          await new Promise((resolve) => setTimeout(resolve, attempt.delayMs));
        }
        try {
          replyText = await invokeModel(attempt.model);
          usedModel = attempt.model;
          lastError = null;
          break;
        } catch (err) {
          lastError = err;
          if (!isTransientOverload(err)) {
            throw err;
          }
        }
      }

      if (lastError) {
        throw lastError;
      }

      if (!replyText) {
        res.status(502).json({
          ok: false,
          error: 'Model tidak mengembalikan teks jawaban. Silakan coba lagi.',
        });
        return;
      }

      res.json({
        ok: true,
        reply: replyText,
        model: usedModel,
        roleId,
      });
    } catch (error) {
      const msg = error instanceof Error ? error.message : String(error);
      const lower = msg.toLowerCase();
      if (lower.includes('gateway_timeout') || lower.includes('timed out') || lower.includes('etimedout')) {
        res.status(504).json({
          ok: false,
          error: 'Permintaan ke Gemini API melebihi batas waktu (timeout). Silakan coba pertanyaan yang lebih ringkas atau ulangi sesaat lagi.',
        });
        return;
      }
      if (
        lower.includes('503') ||
        lower.includes('unavailable') ||
        lower.includes('high demand') ||
        lower.includes('overloaded')
      ) {
        res.status(503).json({
          ok: false,
          error:
            'Server AI Gemini sedang mengalami lonjakan trafik sementara (503). Silakan tunggu beberapa detik lalu tekan Kirim Ulang.',
        });
        return;
      }
      if (lower.includes('403') || lower.includes('permission_denied') || lower.includes('api_key_invalid')) {
        res.status(403).json({
          ok: false,
          error:
            'Kunci Gemini API tidak valid atau akses ditolak. Periksa API key Anda pada panel Settings > Secrets.',
        });
        return;
      }
      if (lower.includes('429') || lower.includes('resource_exhausted')) {
        res.status(429).json({
          ok: false,
          error:
            'Batas kuota Gemini API sementara tercapai. Silakan coba sesaat lagi atau cek kuota di Settings > Secrets.',
        });
        return;
      }
      console.error('[Gemini Chat Error]', msg);
      res.status(500).json({
        ok: false,
        error: 'Gagal menghubungi asisten Gemini. Silakan coba beberapa saat lagi.',
      });
    }
  });

  // Server-side Google Geocoding API proxy for reverse geocoding map clicks (with LRU+TTL cache)
  const REVERSE_CACHE_TTL_MS = 30 * 60_000;
  const REVERSE_CACHE_MAX = 500;
  const reverseGeoCache = new Map<
    string,
    { expiresAt: number; name: string; address: string }
  >();
  const inFlightReverseGeo = new Map<
    string,
    Promise<{ status: number; body: Record<string, unknown> }>
  >();

  app.get('/api/maps/reverse', async (req: Request, res: Response) => {
    const authCheck = await resolveApiCaller(req, false);
    if (authCheck.ok === false) {
      res.status(authCheck.status).json({ error: authCheck.error });
      return;
    }
    const clientIp = req.ip || 'unknown';
    const rateKey = authCheck.caller
      ? `maps_reverse:uid:${authCheck.caller.uid}`
      : `maps_reverse:ip:${clientIp}`;
    const maxPerMinute = authCheck.caller ? 60 : 30;
    if (isRateLimited(rateKey, maxPerMinute, 60_000)) {
      res.status(429).json({ error: 'Terlalu banyak permintaan lokasi. Silakan coba sebentar lagi.' });
      return;
    }
    const lat = Number(req.query.lat);
    const lng = Number(req.query.lng);
    if (!Number.isFinite(lat) || !Number.isFinite(lng)) {
      res.status(400).json({ error: 'Koordinat tidak valid.' });
      return;
    }

    const fallbackName = `Titik Peta (${lat.toFixed(3)}, ${lng.toFixed(3)})`;
    const fallbackAddress = `Koordinat GPS ${lat.toFixed(5)}, ${lng.toFixed(5)}`;
    const cacheKey = `${lat.toFixed(4)},${lng.toFixed(4)}`;

    const cached = reverseGeoCache.get(cacheKey);
    if (cached) {
      if (Date.now() <= cached.expiresAt) {
        reverseGeoCache.delete(cacheKey);
        reverseGeoCache.set(cacheKey, cached);
        res.setHeader('Cache-Control', 'public, max-age=1800');
        res.json({ name: cached.name, address: cached.address });
        return;
      }
      reverseGeoCache.delete(cacheKey);
    }

    const apiKey = getGoogleMapsApiKey();
    if (!apiKey) {
      res.json({ name: fallbackName, address: fallbackAddress });
      return;
    }

    const existingPromise = inFlightReverseGeo.get(cacheKey);
    if (existingPromise) {
      const outcome = await existingPromise;
      if (outcome.status === 200) {
        res.setHeader('Cache-Control', 'public, max-age=1800');
      }
      res.status(outcome.status).json(outcome.body);
      return;
    }

    const url = `https://maps.googleapis.com/maps/api/geocode/json?latlng=${encodeURIComponent(
      `${lat},${lng}`
    )}&language=id&key=${encodeURIComponent(apiKey)}`;

    const lookupPromise = (async (): Promise<{
      status: number;
      body: Record<string, unknown>;
    }> => {
      try {
        const upstream = await fetch(url);
        if (upstream.status === 429) {
          return {
            status: 429,
            body: {
              quotaExceeded: true,
              name: fallbackName,
              address: fallbackAddress,
            },
          };
        }

        const data = (await upstream.json()) as {
          status?: string;
          results?: Array<{
            formatted_address?: string;
            address_components?: Array<{
              long_name?: string;
              short_name?: string;
              types?: string[];
            }>;
          }>;
        };

        if (
          data.status === 'OVER_QUERY_LIMIT' ||
          data.status === 'RESOURCE_EXHAUSTED'
        ) {
          return {
            status: 429,
            body: {
              quotaExceeded: true,
              name: fallbackName,
              address: fallbackAddress,
            },
          };
        }

        const first = data.results?.[0];
        if (!upstream.ok || !first) {
          return {
            status: 200,
            body: { name: fallbackName, address: fallbackAddress },
          };
        }

        const components = first.address_components ?? [];
        const findComponent = (types: string[]) =>
          components.find((c) =>
            types.some((t) => Array.isArray(c.types) && c.types.includes(t))
          )?.long_name;

        const street = findComponent(['route', 'premise', 'point_of_interest']);
        const area = findComponent([
          'sublocality_level_1',
          'sublocality',
          'locality',
          'administrative_area_level_2',
        ]);
        const name = [street, area].filter(Boolean).join(', ') || fallbackName;
        const address =
          first.formatted_address ||
          `${name} · ${lat.toFixed(4)}, ${lng.toFixed(4)}`;

        if (reverseGeoCache.has(cacheKey)) {
          reverseGeoCache.delete(cacheKey);
        }
        reverseGeoCache.set(cacheKey, {
          expiresAt: Date.now() + REVERSE_CACHE_TTL_MS,
          name,
          address,
        });
        while (reverseGeoCache.size > REVERSE_CACHE_MAX) {
          const oldest = reverseGeoCache.keys().next().value;
          if (oldest === undefined) break;
          reverseGeoCache.delete(oldest);
        }

        return { status: 200, body: { name, address } };
      } catch {
        return {
          status: 200,
          body: { name: fallbackName, address: fallbackAddress },
        };
      }
    })();

    inFlightReverseGeo.set(cacheKey, lookupPromise);
    try {
      const outcome = await lookupPromise;
      if (outcome.status === 200) {
        res.setHeader('Cache-Control', 'public, max-age=1800');
      }
      res.status(outcome.status).json(outcome.body);
    } finally {
      inFlightReverseGeo.delete(cacheKey);
    }
  });

  app.get('/api/auth/instagram/url', (req: Request, res: Response) => {
    const clientId = process.env.INSTAGRAM_CLIENT_ID?.trim();
    const baseUrl = resolveBaseUrl(req);
    const redirectUri = `${baseUrl}/auth/callback`;
    const callbackUrls = [
      `${DEV_FALLBACK_URL}/auth/callback`,
      `${SHARED_FALLBACK_URL}/auth/callback`,
    ];

    if (!clientId) {
      res.status(200).json({
        configured: false,
        redirectUri,
        callbackUrls,
        message:
          'INSTAGRAM_CLIENT_ID belum diatur di environment server AI Studio.',
      });
      return;
    }

    const params = new URLSearchParams({
      client_id: clientId,
      redirect_uri: redirectUri,
      response_type: 'code',
      scope: process.env.INSTAGRAM_OAUTH_SCOPE?.trim() || 'user_profile',
    });

    const providerAuthUrl =
      process.env.INSTAGRAM_AUTH_URL?.trim() ||
      'https://api.instagram.com/oauth/authorize';
    const authUrl = `${providerAuthUrl}?${params.toString()}`;

    res.json({
      configured: true,
      url: authUrl,
      redirectUri,
      callbackUrls,
    });
  });

  const handleInstagramCallback = async (req: Request, res: Response) => {
    const code = typeof req.query.code === 'string' ? req.query.code : '';
    const oauthError =
      typeof req.query.error_description === 'string'
        ? req.query.error_description
        : typeof req.query.error === 'string'
          ? req.query.error
          : '';

    const clientId = process.env.INSTAGRAM_CLIENT_ID?.trim();
    const clientSecret = process.env.INSTAGRAM_CLIENT_SECRET?.trim();
    const baseUrl = resolveBaseUrl(req);
    const redirectUri = `${baseUrl}/auth/callback`;

    if (oauthError || !code) {
      const errMsg = oauthError || 'Kode otorisasi Instagram tidak ditemukan.';
      const safeJson = safeScriptJson({
        type: 'OAUTH_AUTH_ERROR',
        provider: 'instagram',
        error: errMsg,
      });
      res.status(400).send(`
        <!doctype html>
        <html lang="id">
          <body style="font-family:sans-serif;padding:24px;text-align:center;">
            <h3>Autentikasi Instagram Gagal</h3>
            <p>${escapeHtmlLiteral(errMsg)}</p>
            <script>
              if (window.opener) {
                window.opener.postMessage(${safeJson}, window.location.origin);
                setTimeout(() => window.close(), 1200);
              }
            </script>
          </body>
        </html>
      `);
      return;
    }

    if (!clientId || !clientSecret) {
      const safeJson = safeScriptJson({
        type: 'OAUTH_AUTH_ERROR',
        provider: 'instagram',
        error: 'INSTAGRAM_CLIENT_ID / INSTAGRAM_CLIENT_SECRET belum dikonfigurasi.',
      });
      res.status(500).send(`
        <!doctype html>
        <html lang="id">
          <body style="font-family:sans-serif;padding:24px;text-align:center;">
            <h3>Konfigurasi Server Belum Lengkap</h3>
            <script>
              if (window.opener) {
                window.opener.postMessage(${safeJson}, window.location.origin);
                setTimeout(() => window.close(), 1200);
              }
            </script>
          </body>
        </html>
      `);
      return;
    }

    try {
      const formBody = new URLSearchParams({
        client_id: clientId,
        client_secret: clientSecret,
        grant_type: 'authorization_code',
        redirect_uri: redirectUri,
        code,
      });

      const tokenRes = await fetch('https://api.instagram.com/oauth/access_token', {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body: formBody.toString(),
      });

      const tokenData = (await tokenRes.json()) as {
        access_token?: string;
        user_id?: string | number;
        error_message?: string;
      };

      if (!tokenRes.ok || !tokenData.access_token) {
        throw new Error(
          tokenData.error_message || 'Gagal menukar token OAuth Instagram.'
        );
      }

      const profileRes = await fetch(
        `https://graph.instagram.com/me?fields=id,username,name,profile_picture_url&access_token=${encodeURIComponent(tokenData.access_token)}`
      );
      const profileJson = (await profileRes.json()) as {
        id?: string;
        username?: string;
        name?: string;
        profile_picture_url?: string;
      };

      const username = profileJson.username || `ig_jamaah_${String(tokenData.user_id || '').slice(-4)}`;
      const fullName = profileJson.name || `@${username}`;
      const payload = {
        type: 'OAUTH_AUTH_SUCCESS',
        provider: 'instagram',
        profile: {
          id: String(profileJson.id || tokenData.user_id || ''),
          username,
          fullName,
          avatarPhotoUrl: profileJson.profile_picture_url || '',
        },
      };

      res.send(`
        <!doctype html>
        <html lang="id">
          <body style="font-family:sans-serif;padding:24px;text-align:center;">
            <h3>Instagram Terhubung!</h3>
            <p>Menyinkronkan akun @${escapeHtmlLiteral(username)} ke Safar Tracking...</p>
            <script>
              if (window.opener) {
                window.opener.postMessage(${safeScriptJson(payload)}, window.location.origin);
                window.close();
              } else {
                window.location.href = '/';
              }
            </script>
          </body>
        </html>
      `);
    } catch (error) {
      const message =
        error instanceof Error
          ? error.message
          : 'Terjadi kesalahan saat memverifikasi akun Instagram.';
      res.status(500).send(`
        <!doctype html>
        <html lang="id">
          <body style="font-family:sans-serif;padding:24px;text-align:center;">
            <h3>Verifikasi Instagram Gagal</h3>
            <p>${escapeHtmlLiteral(message)}</p>
            <script>
              if (window.opener) {
                window.opener.postMessage(${safeScriptJson({
                  type: 'OAUTH_AUTH_ERROR',
                  provider: 'instagram',
                  error: message,
                })}, window.location.origin);
                setTimeout(() => window.close(), 1500);
              }
            </script>
          </body>
        </html>
      `);
    }
  };

  app.get(['/auth/callback', '/auth/callback/'], handleInstagramCallback);

  app.all(['/__/auth/*', '/__/firebase/*'], async (req: Request, res: Response) => {
    const rawPath = req.originalUrl || '';
    if (
      (!rawPath.startsWith('/__/auth/') && !rawPath.startsWith('/__/firebase/')) ||
      rawPath.includes('..') ||
      rawPath.includes('@')
    ) {
      res.status(400).json({ ok: false, error: 'Path proxy Firebase tidak valid.' });
      return;
    }
    const targetUrl = `https://${firebaseAuthDomain}${rawPath}`;
    try {
      const headers: Record<string, string> = {};
      const accept = req.get('accept');
      const contentType = req.get('content-type');
      if (accept) headers['accept'] = accept;
      if (contentType) headers['content-type'] = contentType;

      const hasBody = req.method !== 'GET' && req.method !== 'HEAD';
      const isJsonBody = Boolean(contentType && contentType.toLowerCase().includes('application/json'));
      const upstream = await fetch(targetUrl, {
        method: req.method,
        headers,
        body:
          hasBody && isJsonBody && req.body && typeof req.body === 'object' && Object.keys(req.body).length > 0
            ? JSON.stringify(req.body)
            : undefined,
        redirect: 'manual',
      });

      const location = upstream.headers.get('location');
      if (location) {
        res.setHeader('Location', location);
      }
      const upstreamType = upstream.headers.get('content-type');
      if (upstreamType) {
        res.setHeader('Content-Type', upstreamType);
      }
      const buf = Buffer.from(await upstream.arrayBuffer());
      res.status(upstream.status).send(buf);
    } catch {
      res.redirect(302, targetUrl);
    }
  });

  app.all('/api/*', (_req: Request, res: Response) => {
    res.status(404).json({ ok: false, error: 'Endpoint API tidak ditemukan.' });
  });

  const distPath = path.join(__dirname, 'dist');
  const hasBuiltDist = fs.existsSync(path.join(distPath, 'index.html'));
  const useProdStatic =
    process.env.NODE_ENV === 'production' ||
    (process.env.NODE_ENV !== 'development' && hasBuiltDist);

  if (!useProdStatic) {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  } else {
    app.use(
      express.static(distPath, {
        setHeaders: (res, filePath) => {
          const baseName = path.basename(filePath);
          if (
            baseName === 'index.html' ||
            baseName === 'sw.js' ||
            baseName === 'registerSW.js' ||
            baseName === 'manifest.webmanifest' ||
            /^workbox-.*\.js$/.test(baseName)
          ) {
            res.setHeader('Cache-Control', 'no-cache, no-store, must-revalidate');
            return;
          }
          if (filePath.includes(`${path.sep}assets${path.sep}`)) {
            res.setHeader('Cache-Control', 'public, max-age=604800, immutable');
            return;
          }
          res.setHeader('Cache-Control', 'public, max-age=3600');
        },
      })
    );
    app.get('*', (_req: Request, res: Response) => {
      res.setHeader('Cache-Control', 'no-cache, no-store, must-revalidate');
      res.sendFile(path.join(distPath, 'index.html'));
    });
  }

  app.use((err: unknown, _req: Request, res: Response, _next: NextFunction) => {
    console.error('Unhandled server error:', err instanceof Error ? err.message : err);
    if (res.headersSent) return;
    res.status(500).json({
      ok: false,
      error: 'Terjadi gangguan internal pada server. Silakan coba beberapa saat lagi.',
    });
  });

  const PORT = Number(process.env.PORT) || 3000;
  const server = app.listen(PORT, '0.0.0.0', () => {
    console.log(`Safar Tracking server listening on http://0.0.0.0:${PORT}`);
  });
  server.requestTimeout = 90_000;
  server.headersTimeout = 65_000;

  // Ephemeral Walkie-Talkie / Radio Relay (/ws/radio) — no audio stored or persisted
  type RadioRole = 'transmitter' | 'receiver';
  type RadioCodec = 'opus16' | 'ulaw16' | 'pcm16';
  interface RadioPeer {
    ws: WebSocket;
    roomId: string;
    clientId: string;
    userName: string;
    role: RadioRole;
    codec: RadioCodec;
    supportedCodecs: Set<RadioCodec>;
    transmitting: boolean;
    speaking: boolean;
    receiverEnabled: boolean;
    isAlive: boolean;
    lastAliveAtMs: number;
  }

  const RADIO_FRAME_MAGIC_0 = 0x53; // 'S'
  const RADIO_FRAME_MAGIC_1 = 0x52; // 'R'
  const RADIO_FRAME_HEADER_BYTES = 10;
  const RADIO_CODEC_ID_ULAW16 = 0x01;
  const RADIO_CODEC_ID_OPUS16 = 0x02;
  const RADIO_CODEC_ID_PCM16 = 0x03;

  // Strict per-codec WebSocket send buffer caps (~800 ms max to prevent lag buildup)
  const RADIO_MAX_BUFFERED_OPUS_BYTES = 2_048; // ~800 ms @ 20 kbps
  const RADIO_MAX_BUFFERED_ULAW_BYTES = 12_800; // 800 ms @ 16 kHz 8-bit
  const RADIO_MAX_BUFFERED_PCM_BYTES = 25_600; // 800 ms @ 16 kHz 16-bit

  // Aggressive ping-pong heartbeat (7 s interval, terminate if silent > 12 s)
  const RADIO_HEARTBEAT_INTERVAL_MS = 7_000;
  const RADIO_HEARTBEAT_TIMEOUT_MS = 12_000;

  const parseRadioCodec = (raw: unknown): RadioCodec => {
    if (raw === 'opus16') return 'opus16';
    if (raw === 'ulaw16') return 'ulaw16';
    return 'pcm16';
  };

  const parseSupportedCodecs = (raw: unknown, primary: RadioCodec): Set<RadioCodec> => {
    const out = new Set<RadioCodec>([primary]);
    if (Array.isArray(raw)) {
      for (const item of raw) {
        if (item === 'opus16' || item === 'ulaw16' || item === 'pcm16') {
          out.add(item);
        }
      }
    }
    return out;
  };

  const getMaxBufferedBytes = (codec: RadioCodec): number => {
    if (codec === 'opus16') return RADIO_MAX_BUFFERED_OPUS_BYTES;
    if (codec === 'ulaw16') return RADIO_MAX_BUFFERED_ULAW_BYTES;
    return RADIO_MAX_BUFFERED_PCM_BYTES;
  };

  const unwrapRadioFrame = (
    buf: Buffer,
    fallbackCodec: RadioCodec
  ): { codec: RadioCodec; isFramed: boolean; header: Buffer | null; payload: Buffer } => {
    if (
      buf.length >= RADIO_FRAME_HEADER_BYTES &&
      buf[0] === RADIO_FRAME_MAGIC_0 &&
      buf[1] === RADIO_FRAME_MAGIC_1
    ) {
      const id = buf[2];
      const detected: RadioCodec | null =
        id === RADIO_CODEC_ID_ULAW16
          ? 'ulaw16'
          : id === RADIO_CODEC_ID_OPUS16
            ? 'opus16'
            : id === RADIO_CODEC_ID_PCM16
              ? 'pcm16'
              : null;
      if (detected) {
        return {
          codec: detected,
          isFramed: true,
          header: buf.subarray(0, RADIO_FRAME_HEADER_BYTES),
          payload: buf.subarray(RADIO_FRAME_HEADER_BYTES),
        };
      }
    }
    return { codec: fallbackCodec, isFramed: false, header: null, payload: buf };
  };

  const wrapRadioFrame = (
    sourceHeader: Buffer | null,
    codec: RadioCodec,
    payload: Buffer
  ): Buffer => {
    if (!sourceHeader) return payload;
    const out = Buffer.allocUnsafe(RADIO_FRAME_HEADER_BYTES + payload.length);
    sourceHeader.copy(out, 0, 0, RADIO_FRAME_HEADER_BYTES);
    out[2] =
      codec === 'opus16'
        ? RADIO_CODEC_ID_OPUS16
        : codec === 'ulaw16'
          ? RADIO_CODEC_ID_ULAW16
          : RADIO_CODEC_ID_PCM16;
    payload.copy(out, RADIO_FRAME_HEADER_BYTES);
    return out;
  };

  const ULAW_BIAS = 0x84;
  const ULAW_CLIP = 32635;
  const ULAW_DECODE_TABLE = new Int16Array(256);
  for (let i = 0; i < 256; i++) {
    const u = ~i & 0xff;
    const sign = u & 0x80;
    const exponent = (u >> 4) & 0x07;
    const mantissa = u & 0x0f;
    let sample = ((mantissa << 3) + ULAW_BIAS) << exponent;
    sample -= ULAW_BIAS;
    ULAW_DECODE_TABLE[i] = sign !== 0 ? -sample : sample;
  }

  const ulawToPcm16Buffer = (ulawBuf: Buffer): Buffer => {
    const pcm = Buffer.allocUnsafe(ulawBuf.length * 2);
    for (let i = 0; i < ulawBuf.length; i++) {
      pcm.writeInt16LE(ULAW_DECODE_TABLE[ulawBuf[i]], i * 2);
    }
    return pcm;
  };

  const pcm16ToUlawBuffer = (pcmBuf: Buffer): Buffer => {
    const sampleCount = Math.floor(pcmBuf.length / 2);
    const ulaw = Buffer.allocUnsafe(sampleCount);
    for (let i = 0; i < sampleCount; i++) {
      let sample = pcmBuf.readInt16LE(i * 2);
      const sign = (sample >> 8) & 0x80;
      if (sign !== 0) sample = -sample;
      if (sample > ULAW_CLIP) sample = ULAW_CLIP;
      sample += ULAW_BIAS;
      let exponent = 7;
      for (
        let expMask = 0x4000;
        (sample & expMask) === 0 && exponent > 0;
        exponent--, expMask >>= 1
      ) {
        // Locate exponent bit
      }
      const mantissa = (sample >> (exponent + 3)) & 0x0f;
      ulaw[i] = ~(sign | (exponent << 4) | mantissa) & 0xff;
    }
    return ulaw;
  };

  const radioRooms = new Map<string, Set<RadioPeer>>();
  getRadioStats = () => {
    let activeRadioPeers = 0;
    for (const peers of radioRooms.values()) {
      activeRadioPeers += peers.size;
    }
    return {
      activeRadioRooms: radioRooms.size,
      activeRadioPeers,
    };
  };
  const radioWss = new WebSocketServer({
    noServer: true,
    maxPayload: 65_536,
  });

  const sanitizeRoomChannel = (raw: unknown): string => {
    if (typeof raw !== 'string') return '';
    return raw.trim().toUpperCase().replace(/[^A-Z0-9-]/g, '').slice(0, 32);
  };

  const sanitizeDisplayName = (raw: unknown, fallback: string): string => {
    if (typeof raw !== 'string') return fallback;
    const cleaned = raw.trim().slice(0, 50);
    return cleaned || fallback;
  };

  const computeRecommendedRoomCodec = (peers: Set<RadioPeer>): RadioCodec => {
    let hasOpenTx = false;
    let txSupportsOpus = false;
    let hasEnabledRx = false;
    let allEnabledRxSupportOpus = true;
    for (const peer of peers) {
      if (peer.ws.readyState !== WebSocket.OPEN) continue;
      if (peer.role === 'transmitter') {
        hasOpenTx = true;
        if (peer.supportedCodecs.has('opus16')) {
          txSupportsOpus = true;
        }
      }
      if (peer.role === 'receiver' && peer.receiverEnabled) {
        hasEnabledRx = true;
        if (!peer.supportedCodecs.has('opus16')) {
          allEnabledRxSupportOpus = false;
        }
      }
    }
    if (hasOpenTx && !txSupportsOpus) return 'ulaw16';
    if (hasEnabledRx && !allEnabledRxSupportOpus) return 'ulaw16';
    return 'opus16';
  };

  const broadcastRadioRoomState = (roomId: string) => {
    const peers = radioRooms.get(roomId);
    if (!peers || peers.size === 0) return;

    let activeTransmitter: RadioPeer | null = null;
    let listenerCount = 0;
    for (const peer of peers) {
      if (peer.ws.readyState !== WebSocket.OPEN) continue;
      if (peer.role === 'transmitter' && peer.transmitting) {
        activeTransmitter = peer;
      }
      if (peer.role === 'receiver' && peer.receiverEnabled) {
        listenerCount += 1;
      }
    }

    const recommendedCodec = computeRecommendedRoomCodec(peers);
    const activeCodec: RadioCodec = activeTransmitter
      ? activeTransmitter.codec
      : recommendedCodec;

    const payload = JSON.stringify({
      type: 'radio:state',
      roomId,
      isTransmitting: Boolean(activeTransmitter),
      isTransmitterSpeaking: Boolean(activeTransmitter && activeTransmitter.speaking),
      transmitterName: activeTransmitter ? activeTransmitter.userName : '',
      listenerCount,
      onlineCount: peers.size,
      activeCodec,
      recommendedCodec,
    });

    for (const peer of peers) {
      if (peer.ws.readyState === WebSocket.OPEN) {
        peer.ws.send(payload);
      }
    }
  };

  const detachRadioPeer = (peer: RadioPeer | null) => {
    if (!peer || !peer.roomId) return;
    const peers = radioRooms.get(peer.roomId);
    if (!peers) return;
    peers.delete(peer);
    if (peers.size === 0) {
      radioRooms.delete(peer.roomId);
    } else {
      broadcastRadioRoomState(peer.roomId);
    }
  };

  server.on('upgrade', (req, socket, head) => {
    try {
      const host = req.headers.host || 'localhost';
      const parsed = new URL(req.url || '/', `http://${host}`);
      if (parsed.pathname !== '/ws/radio' && parsed.pathname !== '/ws/radio/') {
        return;
      }
      radioWss.handleUpgrade(req, socket, head, (ws) => {
        radioWss.emit('connection', ws);
      });
    } catch {
      socket.destroy();
    }
  });

  radioWss.on('connection', (ws: WebSocket) => {
    let currentPeer: RadioPeer | null = null;

    ws.on('pong', () => {
      if (currentPeer) {
        currentPeer.isAlive = true;
        currentPeer.lastAliveAtMs = Date.now();
      }
    });

    ws.on('message', (data, isBinary) => {
      if (currentPeer) {
        currentPeer.isAlive = true;
        currentPeer.lastAliveAtMs = Date.now();
      }
      if (isBinary) {
        if (
          !currentPeer ||
          !currentPeer.roomId ||
          currentPeer.role !== 'transmitter' ||
          !currentPeer.transmitting
        ) {
          return;
        }
        const buf = Buffer.isBuffer(data)
          ? data
          : Array.isArray(data)
            ? Buffer.concat(data)
            : Buffer.from(data as ArrayBuffer);
        if (buf.length === 0 || buf.length > 32_768) {
          return;
        }
        const peers = radioRooms.get(currentPeer.roomId);
        if (!peers) return;

        const unwrapped = unwrapRadioFrame(buf, currentPeer.codec);
        if (unwrapped.payload.length === 0) return;

        if (unwrapped.codec === 'opus16') {
          // Passthrough Opus frame verbatim (zero server CPU transcoding)
          for (const target of peers) {
            if (
              target !== currentPeer &&
              target.role === 'receiver' &&
              target.receiverEnabled &&
              target.supportedCodecs.has('opus16') &&
              target.ws.readyState === WebSocket.OPEN &&
              target.ws.bufferedAmount <= getMaxBufferedBytes('opus16')
            ) {
              target.ws.send(buf, { binary: true });
            }
          }
          return;
        }

        // Legacy/fallback u-law 16 kHz / PCM16 relay with strict 800 ms buffer cap
        let lazyUlawPayload: Buffer | null =
          unwrapped.codec === 'ulaw16' ? unwrapped.payload : null;
        let lazyPcm16Payload: Buffer | null =
          unwrapped.codec === 'pcm16' ? unwrapped.payload : null;
        let lazyUlawFramed: Buffer | null = null;
        let lazyPcm16Framed: Buffer | null = null;

        for (const target of peers) {
          if (
            target === currentPeer ||
            target.role !== 'receiver' ||
            !target.receiverEnabled ||
            target.ws.readyState !== WebSocket.OPEN
          ) {
            continue;
          }
          const wantsUlaw =
            target.codec === 'ulaw16' || target.supportedCodecs.has('ulaw16');
          const outCodec: RadioCodec = wantsUlaw ? 'ulaw16' : 'pcm16';
          if (target.ws.bufferedAmount > getMaxBufferedBytes(outCodec)) {
            continue; // Drop frame for congested receiver to keep latency < 1 s
          }

          if (outCodec === 'ulaw16') {
            if (unwrapped.isFramed && unwrapped.codec === 'ulaw16') {
              target.ws.send(buf, { binary: true });
            } else {
              if (!lazyUlawPayload) {
                lazyUlawPayload = pcm16ToUlawBuffer(unwrapped.payload);
              }
              if (unwrapped.isFramed) {
                if (!lazyUlawFramed) {
                  lazyUlawFramed = wrapRadioFrame(unwrapped.header, 'ulaw16', lazyUlawPayload);
                }
                target.ws.send(lazyUlawFramed, { binary: true });
              } else if (lazyUlawPayload.length > 0) {
                target.ws.send(lazyUlawPayload, { binary: true });
              }
            }
          } else {
            if (unwrapped.isFramed && unwrapped.codec === 'pcm16') {
              target.ws.send(buf, { binary: true });
            } else {
              if (!lazyPcm16Payload) {
                lazyPcm16Payload = ulawToPcm16Buffer(unwrapped.payload);
              }
              if (unwrapped.isFramed) {
                if (!lazyPcm16Framed) {
                  lazyPcm16Framed = wrapRadioFrame(unwrapped.header, 'pcm16', lazyPcm16Payload);
                }
                target.ws.send(lazyPcm16Framed, { binary: true });
              } else if (lazyPcm16Payload.length > 0) {
                target.ws.send(lazyPcm16Payload, { binary: true });
              }
            }
          }
        }
        return;
      }

      const rawText = typeof data === 'string' ? data : data.toString('utf8');
      if (rawText.length > 4096) return;
      let msg: Record<string, unknown>;
      try {
        const parsed = JSON.parse(rawText);
        if (!parsed || typeof parsed !== 'object') return;
        msg = parsed as Record<string, unknown>;
      } catch {
        return;
      }

      const msgType = typeof msg.type === 'string' ? msg.type : '';
      if (msgType === 'radio:ping') {
        if (ws.readyState === WebSocket.OPEN) {
          ws.send(JSON.stringify({ type: 'radio:pong', serverTimeMs: Date.now() }));
        }
        return;
      }

      if (msgType === 'radio:join') {
        const roomId = sanitizeRoomChannel(msg.roomId);
        if (roomId.length < 3) {
          if (ws.readyState === WebSocket.OPEN) {
            ws.send(
              JSON.stringify({
                type: 'radio:error',
                error: 'Kode room radio tidak valid.',
              })
            );
          }
          return;
        }
        const role: RadioRole =
          msg.role === 'transmitter' ? 'transmitter' : 'receiver';
        const codec: RadioCodec = parseRadioCodec(msg.codec);
        const supportedCodecs = parseSupportedCodecs(msg.supportedCodecs, codec);
        const clientId =
          typeof msg.clientId === 'string'
            ? msg.clientId.trim().slice(0, 64)
            : `peer-${Date.now()}`;
        const userName = sanitizeDisplayName(
          msg.userName,
          role === 'transmitter' ? 'Ketua Rombongan' : 'Anggota'
        );
        const enabled = Boolean(msg.enabled);

        if (currentPeer && currentPeer.roomId !== roomId) {
          detachRadioPeer(currentPeer);
          currentPeer = null;
        }

        const nowMs = Date.now();
        if (!currentPeer) {
          currentPeer = {
            ws,
            roomId,
            clientId,
            userName,
            role,
            codec,
            supportedCodecs,
            transmitting: role === 'transmitter' && enabled,
            speaking: false,
            receiverEnabled: role === 'receiver' && enabled,
            isAlive: true,
            lastAliveAtMs: nowMs,
          };
          let peers = radioRooms.get(roomId);
          if (!peers) {
            peers = new Set<RadioPeer>();
            radioRooms.set(roomId, peers);
          }
          peers.add(currentPeer);
        } else {
          currentPeer.role = role;
          currentPeer.codec = codec;
          currentPeer.supportedCodecs = supportedCodecs;
          currentPeer.userName = userName;
          currentPeer.clientId = clientId;
          currentPeer.transmitting = role === 'transmitter' && enabled;
          if (!currentPeer.transmitting) {
            currentPeer.speaking = false;
          }
          currentPeer.receiverEnabled = role === 'receiver' && enabled;
          currentPeer.isAlive = true;
          currentPeer.lastAliveAtMs = nowMs;
        }

        if (currentPeer.role === 'transmitter' && currentPeer.transmitting) {
          const peers = radioRooms.get(roomId);
          if (peers) {
            for (const other of peers) {
              if (other !== currentPeer && other.role === 'transmitter') {
                other.transmitting = false;
                other.speaking = false;
              }
            }
          }
        }

        broadcastRadioRoomState(roomId);
        return;
      }

      if (msgType === 'radio:toggle' && currentPeer) {
        const enabled = Boolean(msg.enabled);
        if (currentPeer.role === 'transmitter') {
          currentPeer.transmitting = enabled;
          if (!enabled) {
            currentPeer.speaking = false;
          }
          if (enabled) {
            const peers = radioRooms.get(currentPeer.roomId);
            if (peers) {
              for (const other of peers) {
                if (other !== currentPeer && other.role === 'transmitter') {
                  other.transmitting = false;
                  other.speaking = false;
                }
              }
            }
          }
        } else {
          currentPeer.receiverEnabled = enabled;
        }
        broadcastRadioRoomState(currentPeer.roomId);
        return;
      }

      if (msgType === 'radio:speaking' && currentPeer) {
        if (currentPeer.role !== 'transmitter' || !currentPeer.transmitting) {
          return;
        }
        const nextSpeaking = Boolean(msg.speaking);
        if (currentPeer.speaking !== nextSpeaking) {
          currentPeer.speaking = nextSpeaking;
          broadcastRadioRoomState(currentPeer.roomId);
        }
      }
    });

    ws.on('close', () => {
      detachRadioPeer(currentPeer);
      currentPeer = null;
    });

    ws.on('error', () => {
      detachRadioPeer(currentPeer);
      currentPeer = null;
    });
  });

  const radioHeartbeat = setInterval(() => {
    const nowMs = Date.now();
    for (const [roomId, peers] of radioRooms.entries()) {
      let peerRemoved = false;
      for (const peer of peers) {
        const stale =
          !peer.isAlive || nowMs - peer.lastAliveAtMs > RADIO_HEARTBEAT_TIMEOUT_MS;
        if (peer.ws.readyState !== WebSocket.OPEN || stale) {
          peers.delete(peer);
          peerRemoved = true;
          try {
            peer.ws.terminate();
          } catch {
            // Ignore terminate errors
          }
          continue;
        }
        peer.isAlive = false;
        try {
          peer.ws.ping();
        } catch {
          peers.delete(peer);
          peerRemoved = true;
        }
      }
      if (peers.size === 0) {
        radioRooms.delete(roomId);
      } else if (peerRemoved) {
        broadcastRadioRoomState(roomId);
      }
    }
  }, RADIO_HEARTBEAT_INTERVAL_MS);

  let isShuttingDown = false;
  const shutdownGracefully = () => {
    if (isShuttingDown) return;
    isShuttingDown = true;
    clearInterval(radioHeartbeat);
    for (const peers of radioRooms.values()) {
      for (const peer of peers) {
        try {
          peer.ws.close(1001, 'Server restarting');
        } catch {
          // Ignore close errors
        }
      }
    }
    radioWss.close();
    server.close(() => {
      process.exit(0);
    });
    setTimeout(() => process.exit(0), 5_000).unref();
  };

  process.once('SIGTERM', shutdownGracefully);
  process.once('SIGINT', shutdownGracefully);

  server.on('close', () => {
    clearInterval(radioHeartbeat);
    radioWss.close();
  });
}

startServer().catch((err) => {
  console.error('Failed to start Safar Tracking server:', err);
  process.exit(1);
});
