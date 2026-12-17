import {
  collection,
  doc,
  limit,
  onSnapshot,
  orderBy,
  query,
  serverTimestamp,
  setDoc,
  Timestamp,
} from 'firebase/firestore';
import { auth, db } from '../firebase';

export type AdminAuditTargetType =
  | 'STAFF_ACCESS'
  | 'SUBSCRIPTION'
  | 'GLOBAL_CONFIG'
  | 'CONVOY_ROOM'
  | 'UMRAH_PACKAGE'
  | 'UMRAH_BOOKING'
  | 'STORE_PRODUCT'
  | 'STORE_DISCOUNT'
  | 'STORE_ORDER'
  | 'STORE_SETTINGS';

export type AdminAuditRoleLabel =
  | 'SUPER_ADMIN'
  | 'CO_SUPER_ADMIN'
  | 'ADMIN_TRAVEL';

export interface AdminAuditLogEntry {
  id: string;
  actorUid: string;
  actorEmail: string;
  actorRole: AdminAuditRoleLabel;
  action: string;
  targetType: AdminAuditTargetType;
  targetId: string;
  summary: string;
  createdAtMs: number;
  createdAtLabel: string;
}

export function buildAdminAuditPayload(input: {
  id: string;
  actorUid: string;
  actorEmail: string;
  actorRole: AdminAuditRoleLabel;
  action: string;
  targetType: AdminAuditTargetType;
  targetId: string;
  summary: string;
}): {
  id: string;
  actorUid: string;
  actorEmail: string;
  actorRole: AdminAuditRoleLabel;
  action: string;
  targetType: AdminAuditTargetType;
  targetId: string;
  summary: string;
} {
  const cleanId =
    input.id.trim().replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 64) ||
    `aud-${Date.now().toString(36)}`;
  return {
    id: cleanId,
    actorUid: input.actorUid.trim().slice(0, 128),
    actorEmail: input.actorEmail.trim().slice(0, 160),
    actorRole: input.actorRole,
    action: input.action.trim().toUpperCase().replace(/[^A-Z0-9_]/g, '_').slice(0, 64) || 'ADMIN_ACTION',
    targetType: input.targetType,
    targetId: input.targetId.trim().slice(0, 128) || '-',
    summary: input.summary.trim().slice(0, 280) || 'Aktivitas admin dicatat.',
  };
}

export async function recordAdminAuditLog(input: {
  actorRole: AdminAuditRoleLabel;
  action: string;
  targetType: AdminAuditTargetType;
  targetId: string;
  summary: string;
}): Promise<void> {
  const user = auth.currentUser;
  if (!user) return;

  const rand = Math.random().toString(36).slice(2, 8);
  const id = `aud-${Date.now().toString(36)}-${rand}`;
  const clean = buildAdminAuditPayload({
    id,
    actorUid: user.uid,
    actorEmail: user.email || '',
    actorRole: input.actorRole,
    action: input.action,
    targetType: input.targetType,
    targetId: input.targetId,
    summary: input.summary,
  });

  try {
    await setDoc(doc(db, 'admin_audit_logs', clean.id), {
      ...clean,
      createdAt: serverTimestamp(),
    });
  } catch (err) {
    console.warn('Gagal mencatat audit log admin:', err);
  }
}

export function subscribeToAdminAuditLogs(
  onUpdate: (logs: AdminAuditLogEntry[]) => void,
  onError?: (msg: string) => void,
  maxEntries = 60
): () => void {
  const boundedLimit = Math.max(10, Math.min(100, Math.round(maxEntries)));
  const q = query(
    collection(db, 'admin_audit_logs'),
    orderBy('createdAt', 'desc'),
    limit(boundedLimit)
  );
  return onSnapshot(
    q,
    (snap) => {
      const items: AdminAuditLogEntry[] = snap.docs.map((docSnap) => {
        const d = docSnap.data();
        const ts = d.createdAt instanceof Timestamp ? d.createdAt : null;
        return {
          id: String(d.id || docSnap.id),
          actorUid: String(d.actorUid || ''),
          actorEmail: String(d.actorEmail || '-'),
          actorRole:
            d.actorRole === 'CO_SUPER_ADMIN' || d.actorRole === 'ADMIN_TRAVEL'
              ? d.actorRole
              : 'SUPER_ADMIN',
          action: String(d.action || 'ADMIN_ACTION'),
          targetType: (d.targetType as AdminAuditTargetType) || 'GLOBAL_CONFIG',
          targetId: String(d.targetId || '-'),
          summary: String(d.summary || ''),
          createdAtMs: ts ? ts.toMillis() : 0,
          createdAtLabel: ts
            ? ts.toDate().toLocaleString('id-ID', {
                day: '2-digit',
                month: 'short',
                hour: '2-digit',
                minute: '2-digit',
              })
            : 'Baru saja',
        };
      });
      onUpdate(items);
    },
    (err) => {
      onError?.(`Gagal memuat log audit admin: ${err.message}`);
    }
  );
}
