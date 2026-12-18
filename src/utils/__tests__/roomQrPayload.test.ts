import { describe, expect, it } from 'vitest';
import { buildRoomQrPayload, parseRoomQrInput } from '../roomQrPayload';

describe('roomQrPayload', () => {
  it('builds QR URL with webOrigin and omits password when includePassword is false', () => {
    const url = buildRoomQrPayload({
      roomId: ' umr-8492 ',
      webOrigin: 'https://safartracking.id/',
      roomPassword: 'rahasia',
      includePassword: false,
    });
    expect(url).toBe('https://safartracking.id/?room=UMR-8492');
  });

  it('builds QR URL with encoded password when includePassword is true', () => {
    const url = buildRoomQrPayload({
      roomId: 'UMR-9A2K',
      webOrigin: 'https://app.safar.id',
      roomPassword: 'Umrah 2026!',
      includePassword: true,
    });
    expect(url).toBe('https://app.safar.id/?room=UMR-9A2K&pwd=Umrah%202026!');

    const parsed = parseRoomQrInput(url);
    expect(parsed).toEqual({
      roomId: 'UMR-9A2K',
      roomPassword: 'Umrah 2026!',
    });
  });

  it('parses deep-link safartracking://join/... and fallback domain URLs', () => {
    expect(parseRoomQrInput('safartracking://join/UMR-7731?pwd=9988')).toEqual({
      roomId: 'UMR-7731',
      roomPassword: '9988',
    });

    expect(parseRoomQrInput('https://safartracking.id/join/umr-4201')).toEqual({
      roomId: 'UMR-4201',
      roomPassword: '',
    });
  });

  it('parses plain room code and structured JSON payloads cleanly', () => {
    expect(parseRoomQrInput('umr-1010')).toEqual({
      roomId: 'UMR-1010',
      roomPassword: '',
    });

    expect(parseRoomQrInput('{"roomId":"umr-2233","password":"madinah"}')).toEqual({
      roomId: 'UMR-2233',
      roomPassword: 'madinah',
    });
  });
});
