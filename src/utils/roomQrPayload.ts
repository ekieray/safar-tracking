import { extractRoomId } from './convoyHelpers';

export interface BuildRoomQrOptions {
  roomId: string;
  webOrigin?: string;
  roomPassword?: string;
  includePassword?: boolean;
}

export interface ParsedRoomQrPayload {
  roomId: string;
  roomPassword: string;
}

/**
 * Membangun payload URL standar untuk QR Code Room agar kompatibel
 * saat dipindai langsung lewat kamera aplikasi, browser, atau deep-link APK.
 */
export function buildRoomQrPayload({
  roomId,
  webOrigin,
  roomPassword,
  includePassword = false,
}: BuildRoomQrOptions): string {
  const cleanId = extractRoomId(roomId) || roomId.trim().toUpperCase();
  if (!cleanId) return '';

  const baseOrigin = webOrigin?.trim().replace(/\/+$/, '');
  const baseUrl = baseOrigin
    ? `${baseOrigin}/?room=${encodeURIComponent(cleanId)}`
    : `https://safartracking.id/join/${encodeURIComponent(cleanId)}`;

  const cleanPwd = includePassword ? (roomPassword ?? '').trim().slice(0, 32) : '';
  if (!cleanPwd) return baseUrl;

  const separator = baseUrl.includes('?') ? '&' : '?';
  return `${baseUrl}${separator}pwd=${encodeURIComponent(cleanPwd)}`;
}

/**
 * Mengekstrak Kode Room dan (opsional) Password Room dari hasil scan QR Code,
 * link browser (?room=...&pwd=...), deep-link APK (safartracking://join/...), maupun JSON.
 */
export function parseRoomQrInput(rawInput: string): ParsedRoomQrPayload {
  const trimmed = rawInput.trim();
  if (!trimmed) {
    return { roomId: '', roomPassword: '' };
  }

  // Cek format JSON jika suatu saat di-scan dari payload terstruktur
  if (trimmed.startsWith('{') && trimmed.endsWith('}')) {
    try {
      const parsed = JSON.parse(trimmed) as Record<string, unknown>;
      const rawCode = String(
        parsed.roomId ?? parsed.room ?? parsed.code ?? ''
      ).trim();
      const rawPwd = String(
        parsed.pwd ?? parsed.password ?? parsed.roomPassword ?? ''
      )
        .trim()
        .slice(0, 32);
      const roomId = extractRoomId(rawCode);
      if (roomId) {
        return { roomId, roomPassword: rawPwd };
      }
    } catch {
      // Lanjutkan ke parser URL/teks biasa
    }
  }

  // Ekstrak query parameter pwd / password jika ada
  let roomPassword = '';
  const pwdMatch = trimmed.match(/[?&](?:pwd|password)=([^&#\s]+)/i);
  if (pwdMatch?.[1]) {
    try {
      roomPassword = decodeURIComponent(pwdMatch[1]).trim().slice(0, 32);
    } catch {
      roomPassword = pwdMatch[1].trim().slice(0, 32);
    }
  }

  const roomId = extractRoomId(trimmed);
  return {
    roomId,
    roomPassword,
  };
}
