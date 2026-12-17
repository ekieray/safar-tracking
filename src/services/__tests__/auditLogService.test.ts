import { describe, expect, it, vi } from 'vitest';

vi.mock('../../firebase', () => ({
  auth: { currentUser: null },
  db: {},
}));

import { buildAdminAuditPayload } from '../auditLogService';

describe('auditLogService.buildAdminAuditPayload', () => {
  it('normalizes action codes, preserves valid target types, and truncates long fields', () => {
    const payload = buildAdminAuditPayload({
      id: 'aud-123!@#$',
      actorUid: 'x'.repeat(200),
      actorEmail: `  ${'e'.repeat(200)}  `,
      actorRole: 'ADMIN_TRAVEL',
      action: 'umrah payment-approved!!',
      targetType: 'UMRAH_BOOKING',
      targetId: 't'.repeat(200),
      summary: 's'.repeat(400),
    });

    expect(payload.id).toBe('aud-123');
    expect(payload.actorUid).toHaveLength(128);
    expect(payload.actorEmail).toHaveLength(160);
    expect(payload.actorRole).toBe('ADMIN_TRAVEL');
    expect(payload.action).toBe('UMRAH_PAYMENT_APPROVED__');
    expect(payload.targetType).toBe('UMRAH_BOOKING');
    expect(payload.targetId).toHaveLength(128);
    expect(payload.summary).toHaveLength(280);
  });

  it('applies safe fallbacks when optional text fields are blank', () => {
    const payload = buildAdminAuditPayload({
      id: '   ',
      actorUid: 'uid-1',
      actorEmail: 'admin@safar.id',
      actorRole: 'SUPER_ADMIN',
      action: '   ',
      targetType: 'GLOBAL_CONFIG',
      targetId: '   ',
      summary: '   ',
    });

    expect(payload.id).toMatch(/^aud-/);
    expect(payload.action).toBe('ADMIN_ACTION');
    expect(payload.targetId).toBe('-');
    expect(payload.summary).toBe('Aktivitas admin dicatat.');
  });
});
