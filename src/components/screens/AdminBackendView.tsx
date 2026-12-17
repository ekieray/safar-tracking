import { useEffect, useMemo, useState } from 'react';
import {
  Activity,
  AlertTriangle,
  ArrowLeft,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Compass,
  Crown,
  Database,
  Eye,
  EyeOff,
  Globe,
  History,
  Mail,
  Megaphone,
  Pencil,
  Plane,
  Power,
  RefreshCw,
  Save,
  Search,
  Settings,
  ShieldAlert,
  ShieldCheck,
  ShoppingBag,
  Smartphone,
  Trash2,
  UserPlus,
  Users,
  Wrench,
  X,
} from 'lucide-react';
import { User } from 'firebase/auth';
import {
  PLAN_ENTITLEMENTS,
  resolveEffectivePlanTier,
} from '../../data/subscriptionPlans';
import {
  AdminRoomOverview,
  AdminTravelPermissions,
  AdminUserSummary,
  GlobalAppConfig,
  MyStaffAccessState,
  PlanTier,
  StaffAccessEntry,
  StaffAccessRole,
  UserPresenceRecord,
  UserSubscription,
} from '../../types/convoy';
import {
  AdminAuditLogEntry,
  AdminAuditRoleLabel,
  recordAdminAuditLog,
  subscribeToAdminAuditLogs,
} from '../../services/auditLogService';
import {
  ADMIN_EMAIL,
  adminDeleteRoom,
  adminResolveRoomSos,
  adminSaveUserSubscription,
  adminSetRoomStatus,
  DEFAULT_ADMIN_TRAVEL_PERMISSIONS,
  DEFAULT_GLOBAL_APP_CONFIG,
  isValidTourLeaderEmail,
  isVerifiedAdminSession,
  isVerifiedFullAdmin,
  removeStaffAccessEntry,
  removeSyncedMember,
  saveGlobalAppConfig,
  saveStaffAccessEntry,
  subscribeToAdminMonitoring,
  subscribeToAllSubscriptions,
  subscribeToStaffAccessList,
} from '../../services/convoySyncService';
import { ConvoyAvatar } from '../ConvoyAvatar';
import { StoreAdminBackendPanel } from '../StoreAdminBackendPanel';
import { UmrahAdminBackendPanel } from '../UmrahAdminBackendPanel';

interface AdminBackendViewProps {
  authUser: User | null;
  staffAccess?: MyStaffAccessState | null;
  globalConfig: GlobalAppConfig;
  isSigningIn: boolean;
  onGoogleSignIn: () => void;
  onInspectRoom?: (roomId: string) => void;
  onBack: () => void;
}

const TRAVEL_PERMISSION_ITEMS: Array<{
  key: keyof AdminTravelPermissions;
  shortLabel: string;
  label: string;
  desc: string;
}> = [
  {
    key: 'umrahBookings',
    shortLabel: 'Booking Umroh',
    label: 'Kelola Pemesanan, Cicilan & Tiket Umroh',
    desc: 'Verifikasi transfer DP/cicilan, paspor, visa, vaksin & terbitkan e-tiket jamaah',
  },
  {
    key: 'umrahPackages',
    shortLabel: 'Paket Umroh',
    label: 'Kelola Katalog & Jadwal Paket Umroh',
    desc: 'Tambah, ubah, aktif/nonaktifkan paket, kuota & kloter keberangkatan',
  },
  {
    key: 'storeOrders',
    shortLabel: 'Order Toko',
    label: 'Kelola Penjualan, Resi & Roaming',
    desc: 'Verifikasi bayar order Toko Safar, input nomor resi & aktivasi eSIM/kuota',
  },
  {
    key: 'storeCatalog',
    shortLabel: 'Katalog Toko',
    label: 'Kelola Produk, Diskon & Tarif Ongkir',
    desc: 'Tambah/ubah produk oleh-oleh, kode promo & ongkos kirim kurir',
  },
  {
    key: 'convoyMonitor',
    shortLabel: 'Pantau Room',
    label: 'Pantau Room Rombongan, Jamaah & Paket',
    desc: 'Lihat presence live, selesaikan SOS, tutup room & kelola paket langganan',
  },
  {
    key: 'featureVisibility',
    shortLabel: 'Hide Fitur',
    label: 'Atur Hide/Unhide Fitur & Info Global',
    desc: 'Sembunyikan/tampilkan fitur sementara, kirim pengumuman & parameter room',
  },
  {
    key: 'canCreateRooms',
    shortLabel: 'Buat Room',
    label: 'Izin Buat Room Rombongan Baru (Mutawwif)',
    desc: 'Izinkan Admin Travel ini juga membuat room tracking rombongan baru',
  },
];

const ROLE_META: Record<
  StaffAccessRole,
  { label: string; shortLabel: string; badgeClass: string; desc: string }
> = {
  MUTAWWIF: {
    label: 'Mutawwif / Ketua Rombongan',
    shortLabel: 'MUTAWWIF',
    badgeClass:
      'bg-sky-100 text-sky-800 dark:bg-sky-950/60 dark:text-sky-300',
    desc: 'Dapat membuat & memimpin room tracking rombongan baru.',
  },
  ADMIN_TRAVEL: {
    label: 'Admin Travel (Akses Khusus)',
    shortLabel: 'ADMIN TRAVEL',
    badgeClass:
      'bg-[#ECFDF5] text-[#047857] dark:bg-[#064E3B] dark:text-[#6EE7B7]',
    desc: 'Mendapat Backend Khusus Admin Travel dengan fitur sesuai izin di bawah.',
  },
  CO_SUPER_ADMIN: {
    label: 'Co Super Admin',
    shortLabel: 'CO SUPER ADMIN',
    badgeClass:
      'bg-[#FEF3C7] text-[#B45309] dark:bg-[#451A03] dark:text-[#FCD34D]',
    desc: 'Akses penuh ke Admin Console (monitoring, umroh, toko, mutawwif & admin travel).',
  },
};

function formatAgeLabel(lastSeenMs: number): { label: string; isOnline: boolean } {
  const diffSec = Math.max(0, Math.floor((Date.now() - lastSeenMs) / 1000));
  if (diffSec <= 90) return { label: 'Online sekarang', isOnline: true };
  if (diffSec <= 180) return { label: `${Math.floor(diffSec / 60)} mnt lalu`, isOnline: true };
  if (diffSec < 3600) return { label: `${Math.floor(diffSec / 60)} mnt lalu`, isOnline: false };
  return { label: `${Math.floor(diffSec / 3600)} jam lalu`, isOnline: false };
}

export function AdminBackendView({
  authUser,
  staffAccess,
  globalConfig,
  isSigningIn,
  onGoogleSignIn,
  onBack,
}: AdminBackendViewProps) {
  const isPrimarySuperAdmin = isVerifiedAdminSession(authUser);
  const isVerifiedAdmin = isVerifiedFullAdmin(authUser, staffAccess);
  const actorRole: AdminAuditRoleLabel = isPrimarySuperAdmin
    ? 'SUPER_ADMIN'
    : 'CO_SUPER_ADMIN';

  const [activeTab, setActiveTab] = useState<'monitoring' | 'umrah' | 'store' | 'settings'>(
    'monitoring'
  );
  const [presenceList, setPresenceList] = useState<UserPresenceRecord[]>([]);
  const [rooms, setRooms] = useState<AdminRoomOverview[]>([]);
  const [users, setUsers] = useState<AdminUserSummary[]>([]);
  const [monitorError, setMonitorError] = useState<string | null>(null);
  const [expandedRoomId, setExpandedRoomId] = useState<string | null>(null);
  const [userSearch, setUserSearch] = useState('');
  const [actionBusyKey, setActionBusyKey] = useState<string | null>(null);

  // Global config draft state
  const [configDraft, setConfigDraft] = useState<GlobalAppConfig>(
    globalConfig || DEFAULT_GLOBAL_APP_CONFIG
  );
  const [isSavingConfig, setIsSavingConfig] = useState(false);
  const [configFeedback, setConfigFeedback] = useState<string | null>(null);

  // Multi-role staff access management state
  const [staffEntries, setStaffEntries] = useState<StaffAccessEntry[]>([]);
  const [editingStaffId, setEditingStaffId] = useState<string | null>(null);
  const [staffEmailInput, setStaffEmailInput] = useState('');
  const [staffLabelInput, setStaffLabelInput] = useState('');
  const [staffRoleInput, setStaffRoleInput] = useState<StaffAccessRole>('MUTAWWIF');
  const [staffPermsInput, setStaffPermsInput] = useState<AdminTravelPermissions>(
    DEFAULT_ADMIN_TRAVEL_PERMISSIONS
  );
  const [staffActiveInput, setStaffActiveInput] = useState(true);
  const [isSavingStaff, setIsSavingStaff] = useState(false);
  const [staffFeedback, setStaffFeedback] = useState<string | null>(null);
  const [staffError, setStaffError] = useState<string | null>(null);

  const [subscriptionsByUid, setSubscriptionsByUid] = useState<
    Record<string, UserSubscription>
  >({});
  const [subFeedback, setSubFeedback] = useState<string | null>(null);
  const [auditLogs, setAuditLogs] = useState<AdminAuditLogEntry[]>([]);
  const [auditError, setAuditError] = useState<string | null>(null);
  const [, setClockTick] = useState(0);

  useEffect(() => {
    setConfigDraft(globalConfig);
  }, [globalConfig]);

  // Refresh relative timestamps every 15 seconds
  useEffect(() => {
    const id = setInterval(() => setClockTick((v) => v + 1), 15000);
    return () => clearInterval(id);
  }, []);

  useEffect(() => {
    if (!isVerifiedAdmin) return;
    setMonitorError(null);
    setAuditError(null);
    const unsubMonitor = subscribeToAdminMonitoring({
      onPresence: setPresenceList,
      onRooms: setRooms,
      onUsers: setUsers,
      onError: (msg) => setMonitorError(msg),
    });
    const unsubStaff = subscribeToStaffAccessList(
      (list) => setStaffEntries(list),
      (msg) => setStaffError(msg)
    );
    const unsubSubs = subscribeToAllSubscriptions(
      (items) => {
        const nextMap: Record<string, UserSubscription> = {};
        for (const item of items) {
          nextMap[item.uid] = item;
        }
        setSubscriptionsByUid(nextMap);
      },
      (msg) => setMonitorError(msg)
    );
    const unsubAudit = subscribeToAdminAuditLogs(
      (items) => setAuditLogs(items),
      (msg) => setAuditError(msg),
      60
    );
    return () => {
      unsubMonitor();
      unsubStaff();
      unsubSubs();
      unsubAudit();
    };
  }, [isVerifiedAdmin]);

  const metrics = useMemo(() => {
    const now = Date.now();
    const onlineUsers = presenceList.filter((p) => now - p.lastSeenMs <= 180_000);
    const travelingOnline = onlineUsers.filter((p) => p.isTraveling);
    const activeRooms = rooms.filter((r) => r.status === 'ACTIVE');
    const activeRoomMembers = activeRooms.reduce((acc, r) => acc + r.members.length, 0);
    const activeSosCount = activeRooms.filter((r) => r.sosActive).length;
    const webOnline = onlineUsers.filter((p) => p.platform === 'web').length;
    const androidOnline = onlineUsers.filter((p) => p.platform === 'android').length;

    return {
      onlineCount: onlineUsers.length,
      travelingCount: Math.max(travelingOnline.length, activeRoomMembers),
      activeRoomsCount: activeRooms.length,
      totalRegisteredUsers: users.length,
      activeSosCount,
      webOnline,
      androidOnline,
    };
  }, [presenceList, rooms, users]);

  const filteredUsers = useMemo(() => {
    const q = userSearch.trim().toLowerCase();
    if (!q) return users;
    return users.filter(
      (u) =>
        u.fullName.toLowerCase().includes(q) ||
        u.email.toLowerCase().includes(q) ||
        u.clubName.toLowerCase().includes(q) ||
        u.homeCity.toLowerCase().includes(q) ||
        u.licensePlate.toLowerCase().includes(q) ||
        (u.passportNumber || '').toLowerCase().includes(q)
    );
  }, [users, userSearch]);

  const handleSaveGlobalConfig = async (overrideDraft?: GlobalAppConfig) => {
    if (!authUser || !isVerifiedAdmin) return;
    const targetConfig = overrideDraft ?? configDraft;
    if (targetConfig.announcementActive && !targetConfig.announcementMessage.trim()) {
      setConfigFeedback(
        'Isi pesan broadcast global tidak boleh kosong saat Pengumuman Global diaktifkan.'
      );
      return;
    }
    setIsSavingConfig(true);
    setConfigFeedback(null);
    try {
      await saveGlobalAppConfig(authUser.uid, targetConfig);
      void recordAdminAuditLog({
        actorRole,
        action: 'GLOBAL_CONFIG_UPDATED',
        targetType: 'GLOBAL_CONFIG',
        targetId: 'global',
        summary: `Memperbarui pengaturan global (maintenance: ${targetConfig.maintenanceMode ? 'ON' : 'OFF'}, broadcast: ${targetConfig.announcementActive ? 'ON' : 'OFF'}).`,
      });
      setConfigFeedback(
        targetConfig.announcementActive
          ? 'Broadcast pengumuman global AKTIF & langsung disiarkan ke seluruh pengguna Safar Tracking.'
          : 'Pengaturan backend berhasil disimpan & diterapkan ke seluruh pengguna Safar Tracking.'
      );
    } catch (err) {
      setConfigFeedback(
        err instanceof Error
          ? `Gagal menyimpan pengaturan: ${err.message}`
          : 'Gagal menyimpan pengaturan global.'
      );
    } finally {
      setIsSavingConfig(false);
    }
  };

  const handleRoomStatusToggle = async (room: AdminRoomOverview) => {
    setActionBusyKey(`status-${room.roomId}`);
    const nextStatus = room.status === 'ACTIVE' ? 'FINISHED' : 'ACTIVE';
    try {
      await adminSetRoomStatus(room.roomId, nextStatus);
      void recordAdminAuditLog({
        actorRole,
        action: 'CONVOY_ROOM_STATUS_UPDATED',
        targetType: 'CONVOY_ROOM',
        targetId: room.roomId,
        summary: `Mengubah status room ${room.roomId} (${room.roomTitle}) menjadi ${nextStatus}.`,
      });
    } catch (err) {
      setMonitorError(
        err instanceof Error ? err.message : 'Gagal mengubah status grup rombongan.'
      );
    } finally {
      setActionBusyKey(null);
    }
  };

  const handleResolveSos = async (roomId: string) => {
    setActionBusyKey(`sos-${roomId}`);
    try {
      await adminResolveRoomSos(roomId);
      void recordAdminAuditLog({
        actorRole,
        action: 'CONVOY_ROOM_SOS_RESOLVED',
        targetType: 'CONVOY_ROOM',
        targetId: roomId,
        summary: `Mereset sinyal SOS darurat pada room ${roomId}.`,
      });
    } catch (err) {
      setMonitorError(
        err instanceof Error ? err.message : 'Gagal menyelesaikan SOS.'
      );
    } finally {
      setActionBusyKey(null);
    }
  };

  const handleRemoveMember = async (roomId: string, memberUid: string) => {
    setActionBusyKey(`kick-${roomId}-${memberUid}`);
    try {
      await removeSyncedMember(roomId, memberUid);
    } catch (err) {
      setMonitorError(
        err instanceof Error ? err.message : 'Gagal mengeluarkan jamaah.'
      );
    } finally {
      setActionBusyKey(null);
    }
  };

  const handleDeleteRoom = async (roomId: string) => {
    setActionBusyKey(`del-${roomId}`);
    try {
      await adminDeleteRoom(roomId);
      void recordAdminAuditLog({
        actorRole,
        action: 'CONVOY_ROOM_DELETED',
        targetType: 'CONVOY_ROOM',
        targetId: roomId,
        summary: `Menghapus room rombongan ${roomId}.`,
      });
    } catch (err) {
      setMonitorError(
        err instanceof Error ? err.message : 'Gagal menghapus grup rombongan.'
      );
    } finally {
      setActionBusyKey(null);
    }
  };

  const resetStaffForm = () => {
    setEditingStaffId(null);
    setStaffEmailInput('');
    setStaffLabelInput('');
    setStaffRoleInput('MUTAWWIF');
    setStaffPermsInput({ ...DEFAULT_ADMIN_TRAVEL_PERMISSIONS });
    setStaffActiveInput(true);
  };

  const handleStartEditStaff = (entry: StaffAccessEntry) => {
    if (entry.role === 'CO_SUPER_ADMIN' && !isPrimarySuperAdmin) {
      setStaffError('Hanya Super Admin Utama yang dapat mengubah akses Co Super Admin.');
      return;
    }
    setStaffFeedback(null);
    setStaffError(null);
    setEditingStaffId(entry.id);
    setStaffEmailInput(entry.email);
    setStaffLabelInput(entry.label);
    setStaffRoleInput(entry.role);
    setStaffPermsInput(
      entry.role === 'ADMIN_TRAVEL'
        ? { ...entry.permissions }
        : { ...DEFAULT_ADMIN_TRAVEL_PERMISSIONS }
    );
    setStaffActiveInput(entry.active);
  };

  const handleSaveStaffAccess = async () => {
    if (!authUser || !isVerifiedAdmin) return;
    const cleanEmail = staffEmailInput.trim().toLowerCase();
    setStaffFeedback(null);
    setStaffError(null);
    if (!isValidTourLeaderEmail(cleanEmail)) {
      setStaffError('Masukkan alamat email Google yang valid (contoh: staff@travel.com).');
      return;
    }
    if (cleanEmail === ADMIN_EMAIL) {
      setStaffError(`Email ${ADMIN_EMAIL} sudah menjadi Super Admin Utama secara otomatis.`);
      return;
    }
    if (staffRoleInput === 'CO_SUPER_ADMIN' && !isPrimarySuperAdmin) {
      setStaffError('Hanya Super Admin Utama yang dapat menunjuk Co Super Admin.');
      return;
    }
    setIsSavingStaff(true);
    const wasEditing = Boolean(editingStaffId);
    try {
      await saveStaffAccessEntry(authUser.uid, {
        email: cleanEmail,
        label: staffLabelInput,
        role: staffRoleInput,
        permissions: staffPermsInput,
        active: staffActiveInput,
      });
      const roleTitle = ROLE_META[staffRoleInput].label;
      void recordAdminAuditLog({
        actorRole,
        action: wasEditing ? 'STAFF_ACCESS_UPDATED' : 'STAFF_ACCESS_CREATED',
        targetType: 'STAFF_ACCESS',
        targetId: cleanEmail,
        summary: `${wasEditing ? 'Memperbarui' : 'Mendaftarkan'} akses ${cleanEmail} sebagai ${roleTitle} (${staffActiveInput ? 'Aktif' : 'Nonaktif'}).`,
      });
      setStaffFeedback(
        wasEditing
          ? `Akses ${cleanEmail} diperbarui sebagai ${roleTitle}${staffActiveInput ? '.' : ' (Nonaktif sementara).'}`
          : `Email ${cleanEmail} berhasil didaftarkan sebagai ${roleTitle}.`
      );
      resetStaffForm();
    } catch (err) {
      setStaffError(
        err instanceof Error
          ? `Gagal menyimpan akses staff: ${err.message}`
          : 'Gagal menyimpan akses staff.'
      );
    } finally {
      setIsSavingStaff(false);
    }
  };

  const handleRemoveStaffAccess = async (entry: StaffAccessEntry) => {
    if (!isVerifiedAdmin) return;
    if (entry.role === 'CO_SUPER_ADMIN' && !isPrimarySuperAdmin) {
      setStaffError('Hanya Super Admin Utama yang dapat mencabut akses Co Super Admin.');
      return;
    }
    setActionBusyKey(`tl-del-${entry.id}`);
    setStaffFeedback(null);
    setStaffError(null);
    try {
      await removeStaffAccessEntry(entry.id);
      void recordAdminAuditLog({
        actorRole,
        action: 'STAFF_ACCESS_REVOKED',
        targetType: 'STAFF_ACCESS',
        targetId: entry.email,
        summary: `Mencabut akses ${ROLE_META[entry.role].shortLabel} untuk ${entry.email}.`,
      });
      if (editingStaffId === entry.id) {
        resetStaffForm();
      }
      setStaffFeedback(`Akses ${ROLE_META[entry.role].shortLabel} untuk ${entry.email} telah dicabut.`);
    } catch (err) {
      setStaffError(
        err instanceof Error
          ? `Gagal menghapus akses staff: ${err.message}`
          : 'Gagal mencabut akses staff.'
      );
    } finally {
      setActionBusyKey(null);
    }
  };

  const handleSetUserPlanTier = async (
    targetUser: AdminUserSummary,
    planTier: PlanTier
  ) => {
    if (!authUser || !isVerifiedAdmin) return;
    setActionBusyKey(`sub-${targetUser.uid}-${planTier}`);
    setSubFeedback(null);
    setMonitorError(null);
    try {
      await adminSaveUserSubscription(authUser.uid, {
        uid: targetUser.uid,
        email: targetUser.email,
        planTier,
        status: 'ACTIVE',
      });
      void recordAdminAuditLog({
        actorRole,
        action: 'USER_SUBSCRIPTION_UPDATED',
        targetType: 'SUBSCRIPTION',
        targetId: targetUser.email || targetUser.uid,
        summary: `Mengubah paket langganan ${targetUser.fullName} (${targetUser.email || targetUser.uid}) menjadi ${PLAN_ENTITLEMENTS[planTier].name}.`,
      });
      setSubFeedback(
        `Paket ${targetUser.fullName} (${targetUser.email || targetUser.uid}) diubah ke ${PLAN_ENTITLEMENTS[planTier].name}.`
      );
    } catch (err) {
      setMonitorError(
        err instanceof Error ? err.message : 'Gagal mengubah paket langganan pengguna.'
      );
    } finally {
      setActionBusyKey(null);
    }
  };

  return (
    <div className="flex flex-col min-h-full bg-transparent text-[#0B1F16] dark:text-[#ECFDF5]">
      {/* Sticky Top App Bar */}
      <div className="sticky top-0 z-20 flex items-center justify-between gap-2 px-4 py-3 bg-white/90 dark:bg-[#0C1E17]/90 backdrop-blur-md border-b border-[#D8E6DD] dark:border-[#1B3B2E]">
        <div className="flex items-center gap-2 min-w-0">
          <button
            type="button"
            onClick={onBack}
            aria-label="Kembali"
            className="min-w-[40px] min-h-[40px] rounded-xl flex items-center justify-center text-[#047857] dark:text-[#34D399] hover:bg-[#ECFDF5] dark:hover:bg-[#064E3B]/40 cursor-pointer shrink-0"
          >
            <ArrowLeft className="w-5 h-5" />
          </button>
          <div className="min-w-0">
            <h1 className="text-sm font-bold truncate">Admin Safar Tracking</h1>
            <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] truncate">
              Pemantauan Jamaah &amp; Kontrol Konfigurasi Cloud
            </p>
          </div>
        </div>

        <span className="px-2.5 py-1 rounded-lg bg-[#ECFDF5] dark:bg-[#064E3B]/70 text-[#047857] dark:text-[#6EE7B7] text-[10px] font-bold shrink-0">
          {isPrimarySuperAdmin
            ? 'SUPER ADMIN'
            : isVerifiedAdmin
              ? 'CO SUPER ADMIN'
              : 'AUTH CHECK'}
        </span>
      </div>

      {/* Main Content */}
      <div className="flex-1 px-4 py-4 space-y-4">
        {!isVerifiedAdmin ? (
          <div className="rounded-[22px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-5 space-y-4 shadow-xs">
            <div className="flex items-start gap-3">
              <div className="w-11 h-11 rounded-[14px] bg-[#FFFBEB] dark:bg-[#451A03] flex items-center justify-center text-[#B45309] dark:text-[#FCD34D] shrink-0">
                <ShieldAlert className="w-5 h-5" />
              </div>
              <div className="space-y-1">
                <h2 className="text-sm font-bold">
                  Verifikasi Akun Admin Diperlukan
                </h2>
                <p className="text-xs text-[#2D4A3D] dark:text-[#D1FAE5] leading-relaxed">
                  Untuk menjaga keamanan database Firestore, akses Super Admin Console hanya dibuka untuk Super Admin terverifikasi ({ADMIN_EMAIL}) atau Co Super Admin terdaftar.
                </p>
              </div>
            </div>

            <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3 text-[11px] space-y-1 text-[#2D4A3D] dark:text-[#9CC2AE]">
              <p>
                Status saat ini:{' '}
                <span className="font-semibold text-[#0B1F16] dark:text-[#ECFDF5]">
                  {authUser?.email
                    ? `${authUser.email} (${authUser.emailVerified ? 'Terverifikasi' : 'Belum terverifikasi'})`
                    : 'Belum login Firebase (Mode Lokal/Tamu)'}
                </span>
              </p>
            </div>

            <button
              type="button"
              disabled={isSigningIn}
              onClick={onGoogleSignIn}
              className="w-full min-h-[48px] px-4 py-3 rounded-[14px] bg-[#047857] hover:bg-[#065F46] disabled:opacity-60 text-white text-sm font-semibold flex items-center justify-center gap-2 cursor-pointer transition-colors"
            >
              <ShieldCheck className="w-4 h-4 shrink-0" />
              <span>
                {isSigningIn
                  ? 'Menghubungkan Google...'
                  : `Masuk Admin dengan Google (${ADMIN_EMAIL})`}
              </span>
            </button>
          </div>
        ) : (
          <>
            {/* Admin Identity Strip */}
            <div className="rounded-[18px] bg-[#064E3B] text-white p-3.5 flex items-center justify-between gap-3">
              <div className="flex items-center gap-2.5 min-w-0">
                <div className="w-9 h-9 rounded-xl bg-[#047857] border border-[#34D399]/30 flex items-center justify-center shrink-0">
                  <Database className="w-4 h-4 text-[#FCD34D]" />
                </div>
                <div className="min-w-0">
                  <p className="text-xs font-bold truncate">
                    Firestore Live Backend
                  </p>
                  <p className="text-[11px] text-[#A7F3D0] truncate">
                    Operator: {authUser?.email}
                  </p>
                </div>
              </div>
              <div className="text-right shrink-0">
                <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-md bg-white/10 text-[#6EE7B7] text-[10px] font-bold">
                  SYNC REAL-TIME
                </span>
              </div>
            </div>

            {/* 4 Live KPI Cards */}
            <div className="grid grid-cols-2 gap-2.5">
              <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3.5 space-y-1">
                <div className="flex items-center justify-between text-[#047857] dark:text-[#34D399]">
                  <span className="text-[11px] font-semibold">Online Sekarang</span>
                  <Activity className="w-4 h-4" />
                </div>
                <p className="text-2xl font-extrabold tabular-nums">
                  {metrics.onlineCount}
                </p>
                <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE]">
                  Web: {metrics.webOnline} · Android: {metrics.androidOnline}
                </p>
              </div>

              <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3.5 space-y-1">
                <div className="flex items-center justify-between text-[#B45309] dark:text-[#FCD34D]">
                  <span className="text-[11px] font-semibold">Sedang Safar</span>
                  <Compass className="w-4 h-4" />
                </div>
                <p className="text-2xl font-extrabold tabular-nums">
                  {metrics.travelingCount}
                </p>
                <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE]">
                  Jamaah aktif dalam perjalanan
                </p>
              </div>

              <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3.5 space-y-1">
                <div className="flex items-center justify-between text-[#047857] dark:text-[#34D399]">
                  <span className="text-[11px] font-semibold">Grup Rombongan</span>
                  <Users className="w-4 h-4" />
                </div>
                <p className="text-2xl font-extrabold tabular-nums">
                  {metrics.activeRoomsCount}
                </p>
                <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE]">
                  {metrics.activeSosCount > 0
                    ? `${metrics.activeSosCount} Grup SOS Darurat!`
                    : `Total ${rooms.length} grup tercatat`}
                </p>
              </div>

              <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3.5 space-y-1">
                <div className="flex items-center justify-between text-[#2D4A3D] dark:text-[#D1FAE5]">
                  <span className="text-[11px] font-semibold">Akun Terdaftar</span>
                  <ShieldCheck className="w-4 h-4" />
                </div>
                <p className="text-2xl font-extrabold tabular-nums">
                  {metrics.totalRegisteredUsers}
                </p>
                <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE]">
                  Profil jamaah tersinkronisasi cloud
                </p>
              </div>
            </div>

            {monitorError && (
              <div className="rounded-xl bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-800 px-3 py-2.5 text-xs text-red-700 dark:text-red-300 flex items-start gap-2">
                <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5" />
                <span>{monitorError}</span>
              </div>
            )}

            {/* Sub-Navigation Tabs */}
            <div className="grid grid-cols-4 gap-1 p-1 rounded-2xl bg-[#E6EFE9] dark:bg-[#091812]">
              <button
                type="button"
                onClick={() => setActiveTab('monitoring')}
                className={`py-2.5 px-1.5 rounded-xl text-[11px] font-bold flex items-center justify-center gap-1 transition-all cursor-pointer ${
                  activeTab === 'monitoring'
                    ? 'bg-white dark:bg-[#0C1E17] text-[#047857] dark:text-[#6EE7B7] shadow-xs'
                    : 'text-[#4D6659] dark:text-[#9CC2AE]'
                }`}
              >
                <Activity className="w-3.5 h-3.5 shrink-0" />
                <span className="truncate">Pantau</span>
              </button>
              <button
                type="button"
                onClick={() => setActiveTab('umrah')}
                className={`py-2.5 px-1.5 rounded-xl text-[11px] font-bold flex items-center justify-center gap-1 transition-all cursor-pointer ${
                  activeTab === 'umrah'
                    ? 'bg-white dark:bg-[#0C1E17] text-[#047857] dark:text-[#6EE7B7] shadow-xs'
                    : 'text-[#4D6659] dark:text-[#9CC2AE]'
                }`}
              >
                <Plane className="w-3.5 h-3.5 shrink-0" />
                <span className="truncate">Umroh</span>
              </button>
              <button
                type="button"
                onClick={() => setActiveTab('store')}
                className={`py-2.5 px-1.5 rounded-xl text-[11px] font-bold flex items-center justify-center gap-1 transition-all cursor-pointer ${
                  activeTab === 'store'
                    ? 'bg-white dark:bg-[#0C1E17] text-[#047857] dark:text-[#6EE7B7] shadow-xs'
                    : 'text-[#4D6659] dark:text-[#9CC2AE]'
                }`}
              >
                <ShoppingBag className="w-3.5 h-3.5 shrink-0" />
                <span className="truncate">Toko</span>
              </button>
              <button
                type="button"
                onClick={() => setActiveTab('settings')}
                className={`py-2.5 px-1.5 rounded-xl text-[11px] font-bold flex items-center justify-center gap-1 transition-all cursor-pointer ${
                  activeTab === 'settings'
                    ? 'bg-white dark:bg-[#0C1E17] text-[#B45309] dark:text-[#FCD34D] shadow-xs'
                    : 'text-[#4D6659] dark:text-[#9CC2AE]'
                }`}
              >
                <Settings className="w-3.5 h-3.5 shrink-0" />
                <span className="truncate">Backend</span>
              </button>
            </div>

            {activeTab === 'umrah' ? (
              <div className="space-y-3">
                <div
                  className={`rounded-[18px] border p-3.5 flex items-center justify-between gap-3 ${
                    globalConfig.hideUmrahBooking
                      ? 'bg-[#FFFBEB] dark:bg-[#451A03]/55 border-[#F59E0B]'
                      : 'bg-[#ECFDF5] dark:bg-[#064E3B]/40 border-[#A7F3D0] dark:border-[#059669]'
                  }`}
                >
                  <div className="flex items-start gap-2.5 min-w-0">
                    {globalConfig.hideUmrahBooking ? (
                      <EyeOff className="w-4 h-4 text-[#B45309] dark:text-[#FCD34D] shrink-0 mt-0.5" />
                    ) : (
                      <Eye className="w-4 h-4 text-[#047857] dark:text-[#34D399] shrink-0 mt-0.5" />
                    )}
                    <div className="min-w-0">
                      <p className="text-xs font-bold">
                        {globalConfig.hideUmrahBooking
                          ? 'Menu Pemesanan & Kesiapan Umroh Disembunyikan (Hide)'
                          : 'Menu Pemesanan & Kesiapan Umroh Tampil di Dashboard'}
                      </p>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] leading-snug">
                        {globalConfig.hideUmrahBooking
                          ? 'Kartu Perjalanan Umroh Saya disembunyikan sementara dari dashboard jamaah.'
                          : 'Jamaah dapat memesan paket, melapor cicilan, melengkapi paspor/vaksin, dan cek tiket.'}
                      </p>
                    </div>
                  </div>
                  <button
                    type="button"
                    disabled={isSavingConfig}
                    onClick={() => {
                      const nextCfg: GlobalAppConfig = {
                        ...configDraft,
                        hideUmrahBooking: !globalConfig.hideUmrahBooking,
                      };
                      setConfigDraft(nextCfg);
                      void handleSaveGlobalConfig(nextCfg);
                    }}
                    className={`px-3 py-2 rounded-xl text-[11px] font-bold shrink-0 cursor-pointer transition-colors disabled:opacity-50 ${
                      globalConfig.hideUmrahBooking
                        ? 'bg-[#047857] hover:bg-[#065F46] text-white'
                        : 'bg-[#B45309] hover:bg-[#92400E] text-white'
                    }`}
                  >
                    {globalConfig.hideUmrahBooking ? 'Tampilkan (Unhide)' : 'Sembunyikan (Hide)'}
                  </button>
                </div>
                <UmrahAdminBackendPanel
                  adminUid={authUser?.uid || ''}
                  auditActorRole={actorRole}
                />
              </div>
            ) : activeTab === 'store' ? (
              <div className="space-y-3">
                <div
                  className={`rounded-[18px] border p-3.5 flex items-center justify-between gap-3 ${
                    globalConfig.hideStore
                      ? 'bg-[#FFFBEB] dark:bg-[#451A03]/55 border-[#F59E0B]'
                      : 'bg-[#ECFDF5] dark:bg-[#064E3B]/40 border-[#A7F3D0] dark:border-[#059669]'
                  }`}
                >
                  <div className="flex items-start gap-2.5 min-w-0">
                    {globalConfig.hideStore ? (
                      <EyeOff className="w-4 h-4 text-[#B45309] dark:text-[#FCD34D] shrink-0 mt-0.5" />
                    ) : (
                      <Eye className="w-4 h-4 text-[#047857] dark:text-[#34D399] shrink-0 mt-0.5" />
                    )}
                    <div className="min-w-0">
                      <p className="text-xs font-bold">
                        {globalConfig.hideStore
                          ? 'Etalase Toko Sedang Disembunyikan (Hide)'
                          : 'Etalase Toko Tampil untuk Jamaah'}
                      </p>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] leading-snug">
                        {globalConfig.hideStore
                          ? 'Menu Toko disembunyikan sementara di Dashboard & Navigasi. Admin tetap bisa menyiapkan produk di sini.'
                          : 'Klik tombol di kanan jika ingin menyembunyikan sementara fitur Toko hingga siap dibuka.'}
                      </p>
                    </div>
                  </div>
                  <button
                    type="button"
                    disabled={isSavingConfig}
                    onClick={() => {
                      const nextCfg: GlobalAppConfig = {
                        ...configDraft,
                        hideStore: !globalConfig.hideStore,
                      };
                      setConfigDraft(nextCfg);
                      void handleSaveGlobalConfig(nextCfg);
                    }}
                    className={`px-3 py-2 rounded-xl text-[11px] font-bold shrink-0 cursor-pointer transition-colors disabled:opacity-50 ${
                      globalConfig.hideStore
                        ? 'bg-[#047857] hover:bg-[#065F46] text-white'
                        : 'bg-[#B45309] hover:bg-[#92400E] text-white'
                    }`}
                  >
                    {globalConfig.hideStore ? 'Tampilkan (Unhide)' : 'Sembunyikan (Hide)'}
                  </button>
                </div>
                <StoreAdminBackendPanel
                  adminUid={authUser?.uid || ''}
                  auditActorRole={actorRole}
                />
              </div>
            ) : activeTab === 'monitoring' ? (
              <div className="space-y-4 pb-6">
                {/* Quick Shortcut to Tour Leader Email Allowlist */}
                <button
                  type="button"
                  onClick={() => setActiveTab('settings')}
                  className="w-full text-left rounded-[18px] bg-[#ECFDF5] dark:bg-[#064E3B]/45 border border-[#A7F3D0] dark:border-[#059669] px-3.5 py-3 flex items-center justify-between gap-3 hover:bg-[#D1FAE5] dark:hover:bg-[#065F46]/60 transition-colors cursor-pointer"
                >
                  <div className="flex items-center gap-2.5 min-w-0">
                    <div className="w-9 h-9 rounded-xl bg-[#047857] text-white flex items-center justify-center shrink-0">
                      <UserPlus className="w-4 h-4" />
                    </div>
                    <div className="min-w-0">
                      <p className="text-xs font-bold text-[#064E3B] dark:text-[#ECFDF5] truncate">
                        Akses Staff, Admin Travel &amp; Mutawwif ({staffEntries.length} terdaftar)
                      </p>
                      <p className="text-[11px] text-[#047857] dark:text-[#6EE7B7] truncate">
                        Atur peran Mutawwif, Admin Travel &amp; Co Super Admin
                      </p>
                    </div>
                  </div>
                  <span className="px-2.5 py-1 rounded-lg bg-white dark:bg-[#0C1E17] text-[#047857] dark:text-[#6EE7B7] text-[10px] font-bold shrink-0">
                    Kelola
                  </span>
                </button>

                {/* Section 1: Grup Rombongan Berjalan & Kontrol */}
                <div className="space-y-2.5">
                  <div className="flex items-center justify-between">
                    <h2 className="text-xs font-bold uppercase tracking-wider text-[#4D6659] dark:text-[#9CC2AE]">
                      Grup Rombongan &amp; Kontrol ({rooms.length})
                    </h2>
                  </div>

                  {rooms.length === 0 ? (
                    <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-5 text-center text-xs text-[#4D6659] dark:text-[#9CC2AE]">
                      Belum ada grup rombongan umroh tersinkronisasi di cloud.
                    </div>
                  ) : (
                    <div className="space-y-2.5">
                      {rooms.map((room) => {
                        const isExpanded = expandedRoomId === room.roomId;
                        const isActive = room.status === 'ACTIVE';
                        return (
                          <div
                            key={room.roomId}
                            className={`rounded-[18px] bg-white dark:bg-[#0C1E17] border p-3.5 space-y-3 ${
                              room.sosActive
                                ? 'border-red-400 dark:border-red-700'
                                : 'border-[#D8E6DD] dark:border-[#1B3B2E]'
                            }`}
                          >
                            <div className="flex items-start justify-between gap-2">
                              <div className="min-w-0 flex-1">
                                <div className="flex items-center gap-1.5 flex-wrap">
                                  <span className="px-2 py-0.5 rounded-md bg-[#ECFDF5] dark:bg-[#064E3B] text-[#047857] dark:text-[#6EE7B7] text-[10px] font-bold">
                                    {room.roomId}
                                  </span>
                                  <span
                                    className={`px-2 py-0.5 rounded-md text-[10px] font-bold ${
                                      isActive
                                        ? 'bg-emerald-50 dark:bg-emerald-950/60 text-emerald-700 dark:text-emerald-300'
                                        : 'bg-[#F4F8F5] dark:bg-[#091812] text-[#4D6659] dark:text-[#9CC2AE]'
                                    }`}
                                  >
                                    {isActive ? 'AKTIF' : 'SELESAI'}
                                  </span>
                                  {room.sosActive && (
                                    <span className="px-2 py-0.5 rounded-md bg-red-600 text-white text-[10px] font-bold">
                                      SOS: {room.sosSenderName || 'DARURAT'}
                                    </span>
                                  )}
                                </div>
                                <p className="text-sm font-bold mt-1 truncate">
                                  {room.roomTitle}
                                </p>
                                <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] truncate">
                                  Tujuan: {room.destinationName} · {room.members.length}{' '}
                                  jamaah
                                </p>
                              </div>

                              <button
                                type="button"
                                onClick={() =>
                                  setExpandedRoomId(isExpanded ? null : room.roomId)
                                }
                                className="p-2 rounded-xl hover:bg-[#F4F8F5] dark:hover:bg-[#132E24] text-[#4D6659] cursor-pointer shrink-0"
                                aria-label="Detail Grup"
                              >
                                {isExpanded ? (
                                  <ChevronUp className="w-4 h-4" />
                                ) : (
                                  <ChevronDown className="w-4 h-4" />
                                )}
                              </button>
                            </div>

                            {/* Action Buttons */}
                            <div className="flex flex-wrap items-center gap-2">
                              <button
                                type="button"
                                disabled={actionBusyKey === `status-${room.roomId}`}
                                onClick={() => handleRoomStatusToggle(room)}
                                className={`px-3 py-1.5 rounded-xl text-[11px] font-semibold flex items-center gap-1 cursor-pointer transition-colors ${
                                  isActive
                                    ? 'bg-[#FFFBEB] dark:bg-[#451A03]/60 text-[#B45309] dark:text-[#FCD34D] hover:bg-[#FEF3C7]'
                                    : 'bg-[#ECFDF5] dark:bg-[#064E3B]/60 text-[#047857] dark:text-[#6EE7B7]'
                                }`}
                              >
                                <Power className="w-3 h-3" />
                                <span>
                                  {isActive ? 'Akhiri Perjalanan' : 'Aktifkan Lagi'}
                                </span>
                              </button>

                              {room.sosActive && (
                                <button
                                  type="button"
                                  disabled={actionBusyKey === `sos-${room.roomId}`}
                                  onClick={() => handleResolveSos(room.roomId)}
                                  className="px-3 py-1.5 rounded-xl bg-red-600 hover:bg-red-700 text-white text-[11px] font-semibold flex items-center gap-1 cursor-pointer"
                                >
                                  <CheckCircle2 className="w-3 h-3" />
                                  <span>Reset SOS</span>
                                </button>
                              )}

                              {!isActive && (
                                <button
                                  type="button"
                                  disabled={actionBusyKey === `del-${room.roomId}`}
                                  onClick={() => handleDeleteRoom(room.roomId)}
                                  className="px-2.5 py-1.5 rounded-xl border border-red-200 dark:border-red-800 text-red-600 dark:text-red-400 text-[11px] font-semibold flex items-center gap-1 cursor-pointer hover:bg-red-50 dark:hover:bg-red-950/40"
                                >
                                  <Trash2 className="w-3 h-3" />
                                  <span>Hapus</span>
                                </button>
                              )}
                            </div>

                            {isExpanded && (
                              <div className="pt-2 border-t border-[#D8E6DD] dark:border-[#1B3B2E] space-y-2">
                                <p className="text-[11px] font-semibold text-[#4D6659] dark:text-[#9CC2AE]">
                                  Daftar Jamaah di Grup ({room.members.length})
                                </p>
                                {room.members.length === 0 ? (
                                  <p className="text-[11px] text-[#4D6659]">
                                    Tidak ada jamaah terhubung.
                                  </p>
                                ) : (
                                  room.members.map((m) => (
                                    <div
                                      key={m.id}
                                      className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] px-2.5 py-2 flex items-center justify-between gap-2"
                                    >
                                      <div className="min-w-0 flex-1">
                                        <p className="text-xs font-bold truncate">
                                          {m.fullName}{' '}
                                          <span className="font-normal text-[10px] text-[#4D6659]">
                                            ({m.role === 'TOUR_LEADER' ? 'Mutawwif' : m.isSweeper ? 'Pendamping' : 'Jamaah'})
                                          </span>
                                        </p>
                                        <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] truncate tabular-nums">
                                          {m.vehicleDetail || (m.vehicleType === 'MOBIL' ? 'Bus Rombongan' : 'Jalan Kaki')} · {m.licensePlate} ·{' '}
                                          <span className="font-semibold text-[#047857] dark:text-[#34D399]">
                                            {m.mapPosition.speedKmh} km/j
                                          </span>{' '}
                                          · {m.conditionStatus}
                                        </p>
                                      </div>

                                      <button
                                        type="button"
                                        disabled={
                                          actionBusyKey === `kick-${room.roomId}-${m.id}`
                                        }
                                        onClick={() =>
                                          handleRemoveMember(room.roomId, m.id)
                                        }
                                        className="px-2 py-1 rounded-lg text-[10px] font-semibold text-red-600 dark:text-red-400 hover:bg-red-50 dark:hover:bg-red-950/40 cursor-pointer shrink-0"
                                      >
                                        Keluarkan
                                      </button>
                                    </div>
                                  ))
                                )}
                              </div>
                            )}
                          </div>
                        );
                      })}
                    </div>
                  )}
                </div>

                {/* Section 2: Jamaah Online & Aktivitas Real-Time */}
                <div className="space-y-2.5">
                  <h2 className="text-xs font-bold uppercase tracking-wider text-[#4D6659] dark:text-[#9CC2AE]">
                    Pengguna Aktif &amp; Sedang Safar ({presenceList.length})
                  </h2>

                  {presenceList.length === 0 ? (
                    <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-5 text-center text-xs text-[#4D6659] dark:text-[#9CC2AE]">
                      Belum ada heartbeat pengguna aktif tercatat.
                    </div>
                  ) : (
                    <div className="space-y-2">
                      {presenceList.map((p) => {
                        const age = formatAgeLabel(p.lastSeenMs);
                        return (
                          <div
                            key={p.uid}
                            className="rounded-[16px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] px-3.5 py-2.5 flex items-center justify-between gap-2.5"
                          >
                            <div className="flex items-center gap-2.5 min-w-0">
                              <div
                                className={`w-8 h-8 rounded-xl flex items-center justify-center shrink-0 ${
                                  p.platform === 'android'
                                    ? 'bg-emerald-50 dark:bg-emerald-950/60 text-emerald-700 dark:text-emerald-300'
                                    : 'bg-[#ECFDF5] dark:bg-[#064E3B] text-[#047857] dark:text-[#6EE7B7]'
                                }`}
                              >
                                {p.platform === 'android' ? (
                                  <Smartphone className="w-4 h-4" />
                                ) : (
                                  <Globe className="w-4 h-4" />
                                )}
                              </div>
                              <div className="min-w-0">
                                <div className="flex items-center gap-1.5">
                                  <span
                                    className={`w-2 h-2 rounded-full shrink-0 ${
                                      age.isOnline ? 'bg-emerald-500' : 'bg-slate-400'
                                    }`}
                                  />
                                  <p className="text-xs font-bold truncate">
                                    {p.fullName}
                                  </p>
                                </div>
                                <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] truncate">
                                  {p.email || 'Tanpa email'} · {p.platform.toUpperCase()} ·{' '}
                                  {age.label}
                                </p>
                              </div>
                            </div>

                            <div className="text-right shrink-0">
                              {p.isTraveling ? (
                                <>
                                  <span className="inline-block px-2 py-0.5 rounded-md bg-[#FFFBEB] dark:bg-[#451A03]/60 text-[#B45309] dark:text-[#FCD34D] text-[10px] font-bold">
                                    Safar · {p.speedKmh} km/j
                                  </span>
                                  {p.activeRoomId && (
                                    <p className="text-[10px] text-[#4D6659] mt-0.5">
                                      Grup {p.activeRoomId}
                                    </p>
                                  )}
                                </>
                              ) : (
                                <span className="inline-block px-2 py-0.5 rounded-md bg-[#F4F8F5] dark:bg-[#091812] text-[#4D6659] dark:text-[#9CC2AE] text-[10px] font-semibold">
                                  Di Aplikasi
                                </span>
                              )}
                            </div>
                          </div>
                        );
                      })}
                    </div>
                  )}
                </div>

                {/* Section 3: Direktori Jamaah Terdaftar */}
                <div className="space-y-2.5">
                  <div className="flex items-center justify-between gap-2">
                    <h2 className="text-xs font-bold uppercase tracking-wider text-[#4D6659] dark:text-[#9CC2AE]">
                      Direktori Jamaah ({users.length})
                    </h2>
                  </div>

                  <div className="relative">
                    <Search className="w-4 h-4 text-[#4D6659] absolute left-3 top-1/2 -translate-y-1/2" />
                    <input
                      type="text"
                      value={userSearch}
                      onChange={(e) => setUserSearch(e.target.value)}
                      placeholder="Cari nama, email, travel, embarkasi, atau kloter..."
                      className="w-full pl-9 pr-3 py-2.5 rounded-xl bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                    />
                  </div>

                  {subFeedback && (
                    <div className="rounded-xl bg-emerald-50 dark:bg-emerald-950/50 border border-emerald-200 dark:border-emerald-800 px-3 py-2 text-xs text-emerald-700 dark:text-emerald-300 flex items-start gap-2">
                      <CheckCircle2 className="w-4 h-4 shrink-0 mt-0.5" />
                      <span>{subFeedback}</span>
                    </div>
                  )}

                  <div className="space-y-2">
                    {filteredUsers.slice(0, 30).map((u) => {
                      const userSub = subscriptionsByUid[u.uid] || null;
                      const effectiveTier = resolveEffectivePlanTier(
                        userSub,
                        u.email.toLowerCase() === ADMIN_EMAIL.toLowerCase()
                      );
                      const isUserAdmin =
                        u.email.toLowerCase() === ADMIN_EMAIL.toLowerCase();
                      const expiryLabel =
                        userSub && effectiveTier !== 'FREE' && userSub.expiresAtMs > 0
                          ? `s/d ${new Date(userSub.expiresAtMs).toLocaleDateString('id-ID', {
                              day: '2-digit',
                              month: 'short',
                              year: 'numeric',
                            })}`
                          : null;

                      return (
                        <div
                          key={u.uid}
                          className="rounded-[16px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] px-3.5 py-2.5 space-y-2"
                        >
                          <div className="flex items-center gap-3">
                            <ConvoyAvatar
                              preset={u.avatarPreset}
                              photoUrl={u.avatarPhotoUrl}
                              name={u.fullName}
                              sizeClass="w-9 h-9"
                            />
                            <div className="min-w-0 flex-1">
                              <div className="flex items-center gap-1.5 flex-wrap">
                                <p className="text-xs font-bold truncate">{u.fullName}</p>
                                <span className="px-1.5 py-0.5 rounded bg-[#ECFDF5] dark:bg-[#064E3B] text-[#047857] dark:text-[#6EE7B7] text-[9px] font-bold uppercase">
                                  {u.authProvider}
                                </span>
                                <span
                                  className={`px-1.5 py-0.5 rounded text-[9px] font-bold inline-flex items-center gap-0.5 ${
                                    effectiveTier === 'ANNUAL'
                                      ? 'bg-[#064E3B] text-[#FCD34D]'
                                      : effectiveTier === 'MONTHLY'
                                        ? 'bg-[#FFFBEB] dark:bg-[#451A03] text-[#B45309] dark:text-[#FCD34D]'
                                        : 'bg-[#F4F8F5] dark:bg-[#091812] text-[#4D6659] dark:text-[#9CC2AE]'
                                  }`}
                                >
                                  <Crown className="w-2.5 h-2.5" />
                                  {effectiveTier === 'ANNUAL'
                                    ? 'TAHUNAN'
                                    : effectiveTier === 'MONTHLY'
                                      ? 'BULANAN'
                                      : 'GRATIS'}
                                </span>
                              </div>
                              <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] truncate">
                                {u.email || 'Belum ada email'}
                                {u.clubName ? ` · ${u.clubName}` : ''}
                                {u.homeCity ? ` (${u.homeCity})` : ''}
                                {expiryLabel ? ` · ${expiryLabel}` : ''}
                              </p>
                              {(u.vehicleDetail || u.licensePlate || u.passportNumber) && (
                                <p className="text-[10px] text-[#2D4A3D] dark:text-[#D1FAE5] truncate">
                                  {u.vehicleDetail || u.vehicleType}
                                  {u.licensePlate ? ` · ${u.licensePlate}` : ''}
                                  {u.passportNumber ? ` · Paspor: ${u.passportNumber}` : ''}
                                </p>
                              )}
                            </div>
                          </div>

                          {!isUserAdmin && (
                            <div className="flex items-center gap-1.5 pt-1 border-t border-[#E6EFE9] dark:border-[#1B3B2E]">
                              {(
                                [
                                  { tier: 'FREE' as PlanTier, label: 'Gratis' },
                                  { tier: 'MONTHLY' as PlanTier, label: 'Bulanan (+30h)' },
                                  { tier: 'ANNUAL' as PlanTier, label: 'Tahunan (+365h)' },
                                ] as const
                              ).map((btn) => {
                                const isActivePlan = effectiveTier === btn.tier;
                                const busy =
                                  actionBusyKey === `sub-${u.uid}-${btn.tier}`;
                                return (
                                  <button
                                    key={btn.tier}
                                    type="button"
                                    disabled={busy}
                                    onClick={() => handleSetUserPlanTier(u, btn.tier)}
                                    className={`flex-1 py-1.5 px-2 rounded-lg text-[10px] font-bold transition-colors cursor-pointer ${
                                      isActivePlan
                                        ? 'bg-[#047857] text-white'
                                        : 'bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-[#2D4A3D] dark:text-[#D1FAE5] hover:border-[#047857]'
                                    }`}
                                  >
                                    {busy ? '...' : btn.label}
                                  </button>
                                );
                              })}
                            </div>
                          )}
                        </div>
                      );
                    })}
                  </div>
                </div>

                {/* Section 4: Log Audit Aktivitas Admin */}
                <div className="space-y-2.5">
                  <div className="flex items-center justify-between gap-2">
                    <h2 className="text-xs font-bold uppercase tracking-wider text-[#4D6659] dark:text-[#9CC2AE] flex items-center gap-1.5">
                      <History className="w-3.5 h-3.5 text-[#047857] dark:text-[#34D399]" />
                      <span>Log Audit Aktivitas Admin ({auditLogs.length})</span>
                    </h2>
                  </div>

                  {auditError && (
                    <div className="rounded-xl bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-800 px-3 py-2 text-xs text-red-700 dark:text-red-300">
                      {auditError}
                    </div>
                  )}

                  {auditLogs.length === 0 ? (
                    <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 text-center text-xs text-[#4D6659] dark:text-[#9CC2AE]">
                      Belum ada catatan aktivitas admin/staff di cloud.
                    </div>
                  ) : (
                    <div className="space-y-2 max-h-72 overflow-y-auto pr-0.5">
                      {auditLogs.map((log) => (
                        <div
                          key={log.id}
                          className="rounded-[14px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] px-3 py-2 space-y-1 text-xs"
                        >
                          <div className="flex items-center justify-between gap-2">
                            <div className="flex items-center gap-1.5 min-w-0">
                              <span
                                className={`px-1.5 py-0.5 rounded text-[9px] font-bold shrink-0 ${
                                  log.actorRole === 'SUPER_ADMIN'
                                    ? 'bg-[#064E3B] text-[#6EE7B7]'
                                    : log.actorRole === 'CO_SUPER_ADMIN'
                                      ? 'bg-[#FEF3C7] text-[#B45309] dark:bg-[#451A03] dark:text-[#FCD34D]'
                                      : 'bg-[#ECFDF5] text-[#047857] dark:bg-[#064E3B] dark:text-[#A7F3D0]'
                                }`}
                              >
                                {log.actorRole}
                              </span>
                              <span className="text-[10px] font-bold text-[#B45309] dark:text-[#FCD34D] truncate">
                                {log.action}
                              </span>
                            </div>
                            <span className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] shrink-0 tabular-nums">
                              {log.createdAtLabel}
                            </span>
                          </div>
                          <p className="text-[11px] leading-snug text-[#0B1F16] dark:text-[#ECFDF5]">
                            {log.summary}
                          </p>
                          <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] truncate">
                            Oleh: {log.actorEmail} · Target: {log.targetType} ({log.targetId})
                          </p>
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              </div>
            ) : (
              /* TAB 2: PENGATURAN BACKEND GLOBAL */
              <div className="space-y-4">
                {/* Kelola Email Akses Staff: Mutawwif, Admin Travel & Co Super Admin */}
                <div className="rounded-[20px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3.5">
                  <div className="flex items-start justify-between gap-2">
                    <div className="flex items-center gap-2">
                      <UserPlus className="w-4 h-4 text-[#047857] dark:text-[#34D399] shrink-0" />
                      <div>
                        <h2 className="text-sm font-bold">
                          Kelola Akses Staff, Admin Travel &amp; Mutawwif
                        </h2>
                        <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                          Daftarkan email sebagai Mutawwif, Admin Travel (atur izin modul backend khusus), atau Co Super Admin.
                        </p>
                      </div>
                    </div>
                    <span className="px-2 py-0.5 rounded-full bg-[#ECFDF5] dark:bg-[#064E3B] text-[#047857] dark:text-[#6EE7B7] text-[10px] font-bold shrink-0 tabular-nums">
                      {staffEntries.length}
                    </span>
                  </div>

                  <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] px-3 py-2 text-[11px] text-[#2D4A3D] dark:text-[#D1FAE5] flex items-center gap-2">
                    <ShieldCheck className="w-3.5 h-3.5 text-[#047857] dark:text-[#34D399] shrink-0" />
                    <span className="truncate">
                      Super Admin Utama: {ADMIN_EMAIL} (kontrol penuh seluruh sistem)
                    </span>
                  </div>

                  <div className="space-y-2.5">
                    {editingStaffId && (
                      <div className="rounded-xl bg-[#FFFBEB] dark:bg-[#451A03]/50 border border-[#F59E0B] px-3 py-2 flex items-center justify-between gap-2 text-[11px] text-[#92400E] dark:text-[#FCD34D]">
                        <span className="font-semibold truncate">
                          Mengedit akses: {staffEmailInput}
                        </span>
                        <button
                          type="button"
                          onClick={resetStaffForm}
                          className="inline-flex items-center gap-1 font-bold underline cursor-pointer shrink-0"
                        >
                          <X className="w-3 h-3" />
                          Batal
                        </button>
                      </div>
                    )}

                    <div className="relative">
                      <Mail className="w-4 h-4 text-[#4D6659] absolute left-3 top-1/2 -translate-y-1/2" />
                      <input
                        type="email"
                        disabled={Boolean(editingStaffId)}
                        value={staffEmailInput}
                        onChange={(e) => setStaffEmailInput(e.target.value)}
                        onKeyDown={(e) => {
                          if (e.key === 'Enter') {
                            e.preventDefault();
                            void handleSaveStaffAccess();
                          }
                        }}
                        placeholder="Email Google Staff / Admin Travel / Mutawwif"
                        className="w-full pl-9 pr-3 py-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857] disabled:opacity-65"
                      />
                    </div>

                    <input
                      type="text"
                      maxLength={80}
                      value={staffLabelInput}
                      onChange={(e) => setStaffLabelInput(e.target.value)}
                      placeholder="Nama / Jabatan / Travel (misal: Admin CS Umroh · Pt. Safar)"
                      className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                    />

                    {/* Role Selector */}
                    <div className="space-y-1.5">
                      <p className="text-[11px] font-bold text-[#2D4A3D] dark:text-[#D1FAE5]">
                        Pilih Peran Akses:
                      </p>
                      <div className="grid grid-cols-3 gap-1.5">
                        {(['MUTAWWIF', 'ADMIN_TRAVEL', 'CO_SUPER_ADMIN'] as StaffAccessRole[]).map(
                          (roleOpt) => {
                            const disabledOpt =
                              roleOpt === 'CO_SUPER_ADMIN' && !isPrimarySuperAdmin;
                            const active = staffRoleInput === roleOpt;
                            return (
                              <button
                                key={roleOpt}
                                type="button"
                                disabled={disabledOpt}
                                onClick={() => setStaffRoleInput(roleOpt)}
                                className={`py-2 px-2 rounded-xl text-[11px] font-bold border text-center cursor-pointer transition-colors disabled:opacity-40 disabled:cursor-not-allowed ${
                                  active
                                    ? 'bg-[#047857] text-white border-[#047857]'
                                    : 'bg-[#F4F8F5] dark:bg-[#091812] text-[#2D4A3D] dark:text-[#9CC2AE] border-[#D8E6DD] dark:border-[#1B3B2E]'
                                }`}
                              >
                                {ROLE_META[roleOpt].shortLabel}
                              </button>
                            );
                          }
                        )}
                      </div>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        {ROLE_META[staffRoleInput].desc}
                        {!isPrimarySuperAdmin &&
                          ' (Penunjukan Co Super Admin hanya oleh Super Admin Utama.)'}
                      </p>
                    </div>

                    {/* Granular Admin Travel Feature Permissions */}
                    {staffRoleInput === 'ADMIN_TRAVEL' && (
                      <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#047857]/30 p-3 space-y-2">
                        <div className="flex items-center justify-between gap-2">
                          <p className="text-[11px] font-bold text-[#047857] dark:text-[#6EE7B7]">
                            Fitur Backend Admin Travel yang Diizinkan:
                          </p>
                          <div className="flex items-center gap-2 text-[10px] font-bold">
                            <button
                              type="button"
                              onClick={() =>
                                setStaffPermsInput({
                                  umrahBookings: true,
                                  umrahPackages: true,
                                  storeOrders: true,
                                  storeCatalog: true,
                                  convoyMonitor: true,
                                  featureVisibility: true,
                                  canCreateRooms: true,
                                })
                              }
                              className="text-[#047857] dark:text-[#34D399] underline cursor-pointer"
                            >
                              Pilih Semua
                            </button>
                            <button
                              type="button"
                              onClick={() =>
                                setStaffPermsInput({
                                  umrahBookings: false,
                                  umrahPackages: false,
                                  storeOrders: false,
                                  storeCatalog: false,
                                  convoyMonitor: false,
                                  featureVisibility: false,
                                  canCreateRooms: false,
                                })
                              }
                              className="text-[#4D6659] dark:text-[#9CC2AE] underline cursor-pointer"
                            >
                              Kosongkan
                            </button>
                          </div>
                        </div>

                        <div className="space-y-1.5">
                          {TRAVEL_PERMISSION_ITEMS.map((perm) => (
                            <label
                              key={perm.key}
                              className="flex items-start justify-between gap-2.5 rounded-lg bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] px-2.5 py-2 cursor-pointer"
                            >
                              <div className="min-w-0">
                                <p className="text-[11px] font-bold leading-tight">
                                  {perm.label}
                                </p>
                                <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] mt-0.5 leading-snug">
                                  {perm.desc}
                                </p>
                              </div>
                              <input
                                type="checkbox"
                                checked={staffPermsInput[perm.key]}
                                onChange={(e) =>
                                  setStaffPermsInput((prev) => ({
                                    ...prev,
                                    [perm.key]: e.target.checked,
                                  }))
                                }
                                className="w-4 h-4 accent-[#047857] mt-0.5 shrink-0"
                              />
                            </label>
                          ))}
                        </div>
                      </div>
                    )}

                    {/* Active status toggle */}
                    <label className="flex items-center justify-between gap-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] px-3 py-2 cursor-pointer">
                      <span className="text-xs font-semibold">
                        Status Akses Aktif
                      </span>
                      <input
                        type="checkbox"
                        checked={staffActiveInput}
                        onChange={(e) => setStaffActiveInput(e.target.checked)}
                        className="w-4 h-4 accent-[#047857]"
                      />
                    </label>

                    <button
                      type="button"
                      disabled={isSavingStaff || !staffEmailInput.trim()}
                      onClick={() => void handleSaveStaffAccess()}
                      className="w-full min-h-[42px] px-3.5 py-2 rounded-xl bg-[#047857] hover:bg-[#065F46] disabled:opacity-50 text-white text-xs font-semibold flex items-center justify-center gap-2 transition-colors cursor-pointer"
                    >
                      {isSavingStaff ? (
                        <RefreshCw className="w-3.5 h-3.5 animate-spin" />
                      ) : (
                        <UserPlus className="w-3.5 h-3.5" />
                      )}
                      <span>
                        {isSavingStaff
                          ? 'Menyimpan...'
                          : editingStaffId
                            ? 'Simpan Perubahan Peran & Izin'
                            : 'Simpan & Aktifkan Akses Email'}
                      </span>
                    </button>
                  </div>

                  {staffError && (
                    <div className="rounded-xl bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-800 px-3 py-2 text-xs text-red-700 dark:text-red-300 flex items-start gap-2">
                      <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5" />
                      <span>{staffError}</span>
                    </div>
                  )}

                  {staffFeedback && (
                    <div className="rounded-xl bg-emerald-50 dark:bg-emerald-950/50 border border-emerald-200 dark:border-emerald-800 px-3 py-2 text-xs text-emerald-700 dark:text-emerald-300 flex items-start gap-2">
                      <CheckCircle2 className="w-4 h-4 shrink-0 mt-0.5" />
                      <span>{staffFeedback}</span>
                    </div>
                  )}

                  {staffEntries.length === 0 ? (
                    <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] text-center py-2">
                      Belum ada email Mutawwif, Admin Travel, atau Co Super Admin yang didaftarkan.
                    </p>
                  ) : (
                    <div className="space-y-2 max-h-72 overflow-y-auto pr-0.5">
                      {staffEntries.map((entry) => {
                        const meta = ROLE_META[entry.role];
                        const lockedForCoAdmin =
                          entry.role === 'CO_SUPER_ADMIN' && !isPrimarySuperAdmin;
                        const grantedPerms =
                          entry.role === 'ADMIN_TRAVEL'
                            ? TRAVEL_PERMISSION_ITEMS.filter(
                                (item) => entry.permissions[item.key]
                              )
                            : [];
                        return (
                          <div
                            key={entry.id}
                            className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] px-3 py-2.5 space-y-1.5"
                          >
                            <div className="flex items-start justify-between gap-2">
                              <div className="min-w-0 flex-1">
                                <div className="flex items-center gap-1.5 flex-wrap">
                                  <p className="text-xs font-semibold truncate">
                                    {entry.email}
                                  </p>
                                  <span
                                    className={`px-1.5 py-0.5 rounded text-[9px] font-bold ${meta.badgeClass}`}
                                  >
                                    {meta.shortLabel}
                                  </span>
                                  {!entry.active && (
                                    <span className="px-1.5 py-0.5 rounded bg-red-100 text-red-700 dark:bg-red-950/60 dark:text-red-300 text-[9px] font-bold">
                                      NONAKTIF
                                    </span>
                                  )}
                                </div>
                                <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] truncate mt-0.5">
                                  {entry.label ? `${entry.label} · ` : ''}
                                  Terdaftar {entry.createdAtLabel}
                                </p>
                              </div>
                              <div className="flex items-center gap-1 shrink-0">
                                <button
                                  type="button"
                                  disabled={lockedForCoAdmin}
                                  onClick={() => handleStartEditStaff(entry)}
                                  aria-label={`Ubah ${entry.email}`}
                                  className="p-1.5 rounded-lg text-[#047857] dark:text-[#34D399] hover:bg-[#ECFDF5] dark:hover:bg-[#064E3B]/50 disabled:opacity-35 cursor-pointer"
                                >
                                  <Pencil className="w-3.5 h-3.5" />
                                </button>
                                <button
                                  type="button"
                                  disabled={
                                    lockedForCoAdmin ||
                                    actionBusyKey === `tl-del-${entry.id}`
                                  }
                                  onClick={() => void handleRemoveStaffAccess(entry)}
                                  aria-label={`Hapus ${entry.email}`}
                                  className="p-1.5 rounded-lg text-red-600 hover:bg-red-50 dark:hover:bg-red-950/40 disabled:opacity-35 cursor-pointer"
                                >
                                  <Trash2 className="w-3.5 h-3.5" />
                                </button>
                              </div>
                            </div>

                            {entry.role === 'ADMIN_TRAVEL' && (
                              <div className="flex flex-wrap gap-1">
                                {grantedPerms.length === 0 ? (
                                  <span className="text-[10px] text-amber-700 dark:text-amber-300">
                                    Belum ada modul backend yang dicentang
                                  </span>
                                ) : (
                                  grantedPerms.map((p) => (
                                    <span
                                      key={p.key}
                                      className="px-1.5 py-0.5 rounded bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] text-[9px] font-semibold text-[#2D4A3D] dark:text-[#A7F3D0]"
                                    >
                                      {p.shortLabel}
                                    </span>
                                  ))
                                )}
                              </div>
                            )}
                          </div>
                        );
                      })}
                    </div>
                  )}
                </div>

                {/* Default Rombongan Tolerances */}
                <div className="rounded-[20px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3.5">
                  <div className="flex items-center gap-2">
                    <Wrench className="w-4 h-4 text-[#047857] dark:text-[#34D399]" />
                    <h2 className="text-sm font-bold">
                      Pengaturan Default Rombongan Global
                    </h2>
                  </div>

                  <div className="space-y-1.5">
                    <label className="block text-xs font-semibold">
                      Default Toleransi Keluar Jalur (meter)
                    </label>
                    <input
                      type="number"
                      min={10}
                      max={5000}
                      value={configDraft.defaultOffRouteToleranceMeters}
                      onChange={(e) =>
                        setConfigDraft((prev) => ({
                          ...prev,
                          defaultOffRouteToleranceMeters:
                            Number(e.target.value) || 75,
                        }))
                      }
                      className="w-full px-3 py-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-sm outline-none focus:border-[#047857]"
                    />
                  </div>

                  <div className="space-y-1.5">
                    <label className="block text-xs font-semibold">
                      Default Batas Jarak Jamaah Terpisah (meter)
                    </label>
                    <input
                      type="number"
                      min={100}
                      max={50000}
                      step={100}
                      value={configDraft.defaultMaxStragglerDistanceMeters}
                      onChange={(e) =>
                        setConfigDraft((prev) => ({
                          ...prev,
                          defaultMaxStragglerDistanceMeters:
                            Number(e.target.value) || 1000,
                        }))
                      }
                      className="w-full px-3 py-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-sm outline-none focus:border-[#047857]"
                    />
                  </div>

                  <label className="flex items-center justify-between gap-3 pt-1 cursor-pointer">
                    <div>
                      <p className="text-xs font-semibold">
                        Alarm Suara Peringatan Default
                      </p>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        Aktifkan peringatan audio saat jamaah keluar jalur/terpisah
                      </p>
                    </div>
                    <input
                      type="checkbox"
                      checked={configDraft.defaultSoundAlertEnabled}
                      onChange={(e) =>
                        setConfigDraft((prev) => ({
                          ...prev,
                          defaultSoundAlertEnabled: e.target.checked,
                        }))
                      }
                      className="w-5 h-5 accent-[#047857]"
                    />
                  </label>
                </div>

                {/* Broadcast Pengumuman */}
                <div className="rounded-[20px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3">
                  <div className="flex items-center justify-between gap-2">
                    <div className="flex items-center gap-2 min-w-0">
                      <Megaphone className="w-4 h-4 text-[#B45309] dark:text-[#FCD34D] shrink-0" />
                      <h2 className="text-sm font-bold truncate">
                        Banner Pengumuman Global
                      </h2>
                      <span
                        className={`px-2 py-0.5 rounded-md text-[10px] font-bold shrink-0 ${
                          globalConfig.announcementActive && globalConfig.announcementMessage.trim()
                            ? 'bg-emerald-100 text-emerald-800 dark:bg-emerald-950/60 dark:text-emerald-300'
                            : 'bg-neutral-100 text-neutral-600 dark:bg-[#133025] dark:text-[#9CC2AE]'
                        }`}
                      >
                        {globalConfig.announcementActive && globalConfig.announcementMessage.trim()
                          ? 'Aktif Live'
                          : 'Nonaktif'}
                      </span>
                    </div>
                    <input
                      type="checkbox"
                      checked={configDraft.announcementActive}
                      onChange={(e) =>
                        setConfigDraft((prev) => ({
                          ...prev,
                          announcementActive: e.target.checked,
                        }))
                      }
                      className="w-5 h-5 accent-[#B45309]"
                    />
                  </div>

                  <div className="space-y-1.5">
                    <label className="block text-xs font-semibold">
                      Judul Pengumuman
                    </label>
                    <input
                      type="text"
                      maxLength={80}
                      value={configDraft.announcementTitle}
                      onChange={(e) =>
                        setConfigDraft((prev) => ({
                          ...prev,
                          announcementTitle: e.target.value,
                        }))
                      }
                      placeholder="Contoh: Info Waktu Berkumpul Pelataran Masjidil Haram"
                      className="w-full px-3 py-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                    />
                  </div>

                  <div className="space-y-1.5">
                    <label className="block text-xs font-semibold">
                      Isi Pesan Broadcast ke Semua Jamaah
                    </label>
                    <textarea
                      rows={2}
                      maxLength={240}
                      value={configDraft.announcementMessage}
                      onChange={(e) =>
                        setConfigDraft((prev) => ({
                          ...prev,
                          announcementMessage: e.target.value,
                        }))
                      }
                      placeholder="Tulis pengumuman perjalanan umroh untuk seluruh jamaah & mutawwif..."
                      className="w-full px-3 py-2.5 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857] resize-none"
                    />
                  </div>

                  <div className="flex items-center gap-2 pt-0.5">
                    <button
                      type="button"
                      disabled={isSavingConfig || !configDraft.announcementMessage.trim()}
                      onClick={() => {
                        const nextCfg: GlobalAppConfig = {
                          ...configDraft,
                          announcementActive: true,
                          announcementTitle:
                            configDraft.announcementTitle.trim() || 'Info Safar Tracking',
                        };
                        setConfigDraft(nextCfg);
                        void handleSaveGlobalConfig(nextCfg);
                      }}
                      className="flex-1 min-h-[38px] px-3 rounded-xl bg-[#B45309] hover:bg-[#92400E] disabled:opacity-45 text-white text-xs font-bold flex items-center justify-center gap-1.5 cursor-pointer"
                    >
                      <Megaphone className="w-3.5 h-3.5 shrink-0" />
                      <span>Siarkan Broadcast Global</span>
                    </button>
                    {globalConfig.announcementActive && (
                      <button
                        type="button"
                        disabled={isSavingConfig}
                        onClick={() => {
                          const nextCfg: GlobalAppConfig = {
                            ...configDraft,
                            announcementActive: false,
                          };
                          setConfigDraft(nextCfg);
                          void handleSaveGlobalConfig(nextCfg);
                        }}
                        className="min-h-[38px] px-3 rounded-xl border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs font-semibold text-[#4D6659] dark:text-[#9CC2AE] hover:bg-[#F4F8F5] dark:hover:bg-[#133025] cursor-pointer"
                      >
                        Nonaktifkan
                      </button>
                    )}
                  </div>
                </div>

                {/* Visibilitas Fitur Aplikasi (Hide / Unhide Sementara) */}
                <div className="rounded-[20px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3">
                  <div className="flex items-center justify-between gap-2">
                    <div className="flex items-center gap-2 min-w-0">
                      <EyeOff className="w-4 h-4 text-[#B45309] dark:text-[#FCD34D] shrink-0" />
                      <div className="min-w-0">
                        <h2 className="text-sm font-bold truncate">
                          Sembunyikan Fitur Sementara (Hide / Unhide)
                        </h2>
                        <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                          Fitur yang dicentang Hide akan tersembunyi di Web &amp; Android sampai Anda Unhide kembali.
                        </p>
                      </div>
                    </div>
                    {(() => {
                      const hiddenCount = [
                        configDraft.hideUmrahBooking,
                        configDraft.hideStore,
                        configDraft.hideManasikGuide,
                        configDraft.hidePrayerGuide,
                        configDraft.hideManasikAssistant,
                        configDraft.hideTripHistory,
                      ].filter(Boolean).length;
                      return (
                        <span
                          className={`px-2 py-0.5 rounded-md text-[10px] font-bold shrink-0 ${
                            hiddenCount > 0
                              ? 'bg-[#FFFBEB] text-[#B45309] dark:bg-[#451A03] dark:text-[#FCD34D]'
                              : 'bg-[#ECFDF5] text-[#047857] dark:bg-[#064E3B] dark:text-[#6EE7B7]'
                          }`}
                        >
                          {hiddenCount > 0 ? `${hiddenCount} Disembunyikan` : 'Semua Tampil'}
                        </span>
                      );
                    })()}
                  </div>

                  {(
                    [
                      {
                        key: 'hideUmrahBooking' as const,
                        label: 'Pemesanan Paket & Kesiapan Umroh',
                        desc: 'Sembunyikan kartu Perjalanan Umroh Saya, cicilan, dokumen & tiket',
                      },
                      {
                        key: 'hideStore' as const,
                        label: 'Toko Safar & Kuota Roaming',
                        desc: 'Sembunyikan tombol, kartu etalase & menu bawah Toko',
                      },
                      {
                        key: 'hideManasikGuide' as const,
                        label: 'Panduan Manasik Umroh & Haji',
                        desc: 'Sembunyikan menu & kartu checklist manasik sementara',
                      },
                      {
                        key: 'hidePrayerGuide' as const,
                        label: 'Kumpulan Doa Travel & Harian',
                        desc: 'Sembunyikan kartu kumpulan doa dari dashboard',
                      },
                      {
                        key: 'hideManasikAssistant' as const,
                        label: 'Tanya Mutawwif AI (Gemini)',
                        desc: 'Sembunyikan fitur asisten AI di dashboard & navigasi',
                      },
                      {
                        key: 'hideTripHistory' as const,
                        label: 'Riwayat Safar & Ekspor Log',
                        desc: 'Sembunyikan menu & kartu riwayat perjalanan',
                      },
                    ] as const
                  ).map((item) => {
                    const isHidden = Boolean(configDraft[item.key]);
                    return (
                      <label
                        key={item.key}
                        className="flex items-center justify-between gap-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] px-3 py-2.5 cursor-pointer"
                      >
                        <div className="min-w-0 flex-1">
                          <div className="flex items-center gap-1.5 flex-wrap">
                            <p className="text-xs font-semibold">{item.label}</p>
                            <span
                              className={`px-1.5 py-0.5 rounded text-[9px] font-bold ${
                                isHidden
                                  ? 'bg-[#FEF3C7] text-[#B45309] dark:bg-[#451A03] dark:text-[#FCD34D]'
                                  : 'bg-[#DCFCE7] text-[#15803D] dark:bg-[#064E3B] dark:text-[#6EE7B7]'
                              }`}
                            >
                              {isHidden ? 'HIDDEN' : 'TAMPIL'}
                            </span>
                          </div>
                          <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] mt-0.5">
                            {item.desc}
                          </p>
                        </div>
                        <input
                          type="checkbox"
                          checked={isHidden}
                          onChange={(e) =>
                            setConfigDraft((prev) => ({
                              ...prev,
                              [item.key]: e.target.checked,
                            }))
                          }
                          className="w-5 h-5 accent-[#B45309] shrink-0"
                        />
                      </label>
                    );
                  })}

                  <button
                    type="button"
                    disabled={isSavingConfig}
                    onClick={() => void handleSaveGlobalConfig()}
                    className="w-full min-h-[38px] px-3 rounded-xl bg-[#B45309] hover:bg-[#92400E] disabled:opacity-50 text-white text-xs font-bold flex items-center justify-center gap-1.5 cursor-pointer"
                  >
                    <Save className="w-3.5 h-3.5" />
                    <span>Terapkan Status Hide / Unhide Sekarang</span>
                  </button>
                </div>

                {/* Kontrol Akses & Maintenance */}
                <div className="rounded-[20px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3">
                  <div className="flex items-center gap-2">
                    <ShieldCheck className="w-4 h-4 text-[#047857] dark:text-[#34D399]" />
                    <h2 className="text-sm font-bold">Kontrol Akses &amp; Sistem</h2>
                  </div>

                  <label className="flex items-center justify-between gap-3 cursor-pointer">
                    <div>
                      <p className="text-xs font-semibold">
                        Izinkan Pembuatan Grup Baru
                      </p>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        Nonaktifkan sementara jika ingin menutup grup baru
                      </p>
                    </div>
                    <input
                      type="checkbox"
                      checked={configDraft.allowNewRooms}
                      onChange={(e) =>
                        setConfigDraft((prev) => ({
                          ...prev,
                          allowNewRooms: e.target.checked,
                        }))
                      }
                      className="w-5 h-5 accent-[#047857]"
                    />
                  </label>

                  <label className="flex items-center justify-between gap-3 cursor-pointer">
                    <div>
                      <p className="text-xs font-semibold">
                        Izinkan Mode Tamu (Tanpa Akun)
                      </p>
                      <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                        Matikan untuk mewajibkan login Google/Email/Sosmed
                      </p>
                    </div>
                    <input
                      type="checkbox"
                      checked={configDraft.allowGuestMode}
                      onChange={(e) =>
                        setConfigDraft((prev) => ({
                          ...prev,
                          allowGuestMode: e.target.checked,
                        }))
                      }
                      className="w-5 h-5 accent-[#047857]"
                    />
                  </label>

                  <div className="pt-2 border-t border-[#D8E6DD] dark:border-[#1B3B2E] space-y-1.5">
                    <label className="block text-xs font-semibold">
                      URL Server Web Publik (Cloud Run / Android AI)
                    </label>
                    <input
                      type="url"
                      maxLength={200}
                      value={configDraft.publicWebBaseUrl || ''}
                      onChange={(e) =>
                        setConfigDraft((prev) => ({
                          ...prev,
                          publicWebBaseUrl: e.target.value,
                        }))
                      }
                      placeholder="https://safar-tracking-...run.app"
                      className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs font-mono outline-none focus:border-[#047857]"
                    />
                    <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] leading-relaxed">
                      Otomatis terisi saat Admin membuka versi Cloud Run publik (non-ais-pre/ais-dev). Digunakan APK Android untuk Radio Live (/ws/radio), Tanya Mutawwif AI (/api/gemini/chat) &amp; link undangan tanpa terkena proxy login AI Studio.
                    </p>
                  </div>

                  <div className="pt-1 border-t border-[#D8E6DD] dark:border-[#1B3B2E] space-y-2.5">
                    <label className="flex items-center justify-between gap-3 cursor-pointer">
                      <div>
                        <p className="text-xs font-semibold text-red-600 dark:text-red-400">
                          Mode Pemeliharaan (Maintenance)
                        </p>
                        <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                          Tampilkan peringatan pemeliharaan ke seluruh pengguna
                        </p>
                      </div>
                      <input
                        type="checkbox"
                        checked={configDraft.maintenanceMode}
                        onChange={(e) =>
                          setConfigDraft((prev) => ({
                            ...prev,
                            maintenanceMode: e.target.checked,
                          }))
                        }
                        className="w-5 h-5 accent-red-600"
                      />
                    </label>

                    <textarea
                      rows={2}
                      maxLength={240}
                      value={configDraft.maintenanceMessage}
                      onChange={(e) =>
                        setConfigDraft((prev) => ({
                          ...prev,
                          maintenanceMessage: e.target.value,
                        }))
                      }
                      placeholder="Pesan saat mode maintenance aktif..."
                      className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-red-500 resize-none"
                    />
                  </div>
                </div>

                {configFeedback && (
                  <div className="rounded-xl bg-emerald-50 dark:bg-emerald-950/50 border border-emerald-200 dark:border-emerald-800 px-3 py-2.5 text-xs text-emerald-700 dark:text-emerald-300 flex items-start gap-2">
                    <CheckCircle2 className="w-4 h-4 shrink-0 mt-0.5" />
                    <span>{configFeedback}</span>
                  </div>
                )}

                {/* Sticky Bottom Save CTA */}
                <div className="sticky bottom-0 z-10 -mx-4 px-4 pt-3 pb-[calc(2rem+env(safe-area-inset-bottom))] bg-gradient-to-t from-[#F4F8F5] via-[#F4F8F5]/95 to-transparent dark:from-[#06130E] dark:via-[#06130E]/95">
                  <button
                    type="button"
                    disabled={isSavingConfig}
                    onClick={() => void handleSaveGlobalConfig()}
                    className="w-full min-h-[50px] px-4 py-3 rounded-[14px] bg-[#047857] hover:bg-[#065F46] active:scale-[0.98] disabled:opacity-60 text-white text-sm font-semibold flex items-center justify-center gap-2 shadow-sm cursor-pointer transition-all"
                  >
                    {isSavingConfig ? (
                      <RefreshCw className="w-4 h-4 animate-spin" />
                    ) : (
                      <Save className="w-4 h-4" />
                    )}
                    <span>
                      {isSavingConfig
                        ? 'Menyimpan ke Cloud...'
                        : 'Simpan & Terapkan ke Backend'}
                    </span>
                  </button>
                </div>
              </div>
            )}
          </>
        )}
      </div>
    </div>
  );
}
