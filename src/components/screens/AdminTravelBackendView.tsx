import { useEffect, useMemo, useState } from 'react';
import {
  Activity,
  AlertTriangle,
  ArrowLeft,
  Briefcase,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Compass,
  Crown,
  Eye,
  EyeOff,
  Globe,
  Megaphone,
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
  Users,
  Wrench,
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
  UserPresenceRecord,
  UserSubscription,
} from '../../types/convoy';
import {
  AdminAuditRoleLabel,
  recordAdminAuditLog,
} from '../../services/auditLogService';
import {
  ADMIN_EMAIL,
  adminResolveRoomSos,
  adminSaveUserSubscription,
  adminSetRoomStatus,
  DEFAULT_GLOBAL_APP_CONFIG,
  isVerifiedAdminSession,
  isVerifiedTravelAdmin,
  removeSyncedMember,
  saveGlobalAppConfig,
  subscribeToAdminMonitoring,
  subscribeToAllSubscriptions,
} from '../../services/convoySyncService';
import { ConvoyAvatar } from '../ConvoyAvatar';
import { StoreAdminBackendPanel } from '../StoreAdminBackendPanel';
import { UmrahAdminBackendPanel } from '../UmrahAdminBackendPanel';

interface AdminTravelBackendViewProps {
  authUser: User | null;
  staffAccess: MyStaffAccessState;
  globalConfig: GlobalAppConfig;
  isSigningIn: boolean;
  onGoogleSignIn: () => void;
  onBack: () => void;
}

type TravelTabId = 'monitoring' | 'umrah' | 'store' | 'settings';

const PERM_LABELS: Array<{ key: keyof AdminTravelPermissions; label: string }> = [
  { key: 'umrahBookings', label: 'Booking Umroh' },
  { key: 'umrahPackages', label: 'Paket Umroh' },
  { key: 'storeOrders', label: 'Order Toko' },
  { key: 'storeCatalog', label: 'Katalog Toko' },
  { key: 'convoyMonitor', label: 'Pantau Room' },
  { key: 'featureVisibility', label: 'Hide Fitur & Info' },
  { key: 'canCreateRooms', label: 'Buat Room' },
];

function formatAgeLabel(lastSeenMs: number): { label: string; isOnline: boolean } {
  const diffSec = Math.max(0, Math.floor((Date.now() - lastSeenMs) / 1000));
  if (diffSec <= 90) return { label: 'Online sekarang', isOnline: true };
  if (diffSec <= 180) return { label: `${Math.floor(diffSec / 60)} mnt lalu`, isOnline: true };
  if (diffSec < 3600) return { label: `${Math.floor(diffSec / 60)} mnt lalu`, isOnline: false };
  return { label: `${Math.floor(diffSec / 3600)} jam lalu`, isOnline: false };
}

export function AdminTravelBackendView({
  authUser,
  staffAccess,
  globalConfig,
  isSigningIn,
  onGoogleSignIn,
  onBack,
}: AdminTravelBackendViewProps) {
  const isVerifiedTravel = isVerifiedTravelAdmin(authUser, staffAccess);
  const perms = staffAccess.permissions;
  const actorRole: AdminAuditRoleLabel = isVerifiedAdminSession(authUser)
    ? 'SUPER_ADMIN'
    : staffAccess.role === 'CO_SUPER_ADMIN'
      ? 'CO_SUPER_ADMIN'
      : 'ADMIN_TRAVEL';

  const availableTabs = useMemo(() => {
    const tabs: Array<{ id: TravelTabId; label: string }> = [];
    if (perms.convoyMonitor) tabs.push({ id: 'monitoring', label: 'Pantau' });
    if (perms.umrahBookings || perms.umrahPackages) {
      tabs.push({ id: 'umrah', label: 'Umroh' });
    }
    if (perms.storeOrders || perms.storeCatalog) {
      tabs.push({ id: 'store', label: 'Toko' });
    }
    if (perms.featureVisibility) tabs.push({ id: 'settings', label: 'Fitur & Info' });
    return tabs;
  }, [perms]);

  const [activeTab, setActiveTab] = useState<TravelTabId>(
    availableTabs[0]?.id || 'umrah'
  );

  useEffect(() => {
    if (availableTabs.length > 0 && !availableTabs.some((t) => t.id === activeTab)) {
      setActiveTab(availableTabs[0].id);
    }
  }, [availableTabs, activeTab]);

  const [presenceList, setPresenceList] = useState<UserPresenceRecord[]>([]);
  const [rooms, setRooms] = useState<AdminRoomOverview[]>([]);
  const [users, setUsers] = useState<AdminUserSummary[]>([]);
  const [monitorError, setMonitorError] = useState<string | null>(null);
  const [expandedRoomId, setExpandedRoomId] = useState<string | null>(null);
  const [userSearch, setUserSearch] = useState('');
  const [actionBusyKey, setActionBusyKey] = useState<string | null>(null);

  const [configDraft, setConfigDraft] = useState<GlobalAppConfig>(
    globalConfig || DEFAULT_GLOBAL_APP_CONFIG
  );
  const [isSavingConfig, setIsSavingConfig] = useState(false);
  const [configFeedback, setConfigFeedback] = useState<string | null>(null);

  const [subscriptionsByUid, setSubscriptionsByUid] = useState<
    Record<string, UserSubscription>
  >({});
  const [subFeedback, setSubFeedback] = useState<string | null>(null);
  const [, setClockTick] = useState(0);

  useEffect(() => {
    setConfigDraft(globalConfig);
  }, [globalConfig]);

  useEffect(() => {
    const id = setInterval(() => setClockTick((v) => v + 1), 15000);
    return () => clearInterval(id);
  }, []);

  // Only attach monitoring & subscription listeners if Super Admin granted convoyMonitor
  useEffect(() => {
    if (!isVerifiedTravel || !perms.convoyMonitor) {
      setPresenceList([]);
      setRooms([]);
      setUsers([]);
      setSubscriptionsByUid({});
      return;
    }
    setMonitorError(null);
    const unsubMonitor = subscribeToAdminMonitoring({
      onPresence: setPresenceList,
      onRooms: setRooms,
      onUsers: setUsers,
      onError: (msg) => setMonitorError(msg),
    });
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
    return () => {
      unsubMonitor();
      unsubSubs();
    };
  }, [isVerifiedTravel, perms.convoyMonitor]);

  const metrics = useMemo(() => {
    const now = Date.now();
    const onlineUsers = presenceList.filter((p) => now - p.lastSeenMs <= 180_000);
    const travelingOnline = onlineUsers.filter((p) => p.isTraveling);
    const activeRooms = rooms.filter((r) => r.status === 'ACTIVE');
    const activeRoomMembers = activeRooms.reduce((acc, r) => acc + r.members.length, 0);
    const activeSosCount = activeRooms.filter((r) => r.sosActive).length;
    return {
      onlineCount: onlineUsers.length,
      travelingCount: Math.max(travelingOnline.length, activeRoomMembers),
      activeRoomsCount: activeRooms.length,
      totalRegisteredUsers: users.length,
      activeSosCount,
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
        (u.passportNumber || '').toLowerCase().includes(q)
    );
  }, [users, userSearch]);

  const handleSaveGlobalConfig = async (overrideDraft?: GlobalAppConfig) => {
    if (!authUser || !isVerifiedTravel || !perms.featureVisibility) return;
    const targetConfig = overrideDraft ?? configDraft;
    if (targetConfig.announcementActive && !targetConfig.announcementMessage.trim()) {
      setConfigFeedback(
        'Isi pesan pengumuman global tidak boleh kosong saat diaktifkan.'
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
        summary: `Memperbarui pengaturan fitur/parameter travel (broadcast: ${targetConfig.announcementActive ? 'ON' : 'OFF'}).`,
      });
      setConfigFeedback(
        'Pengaturan visibilitas fitur & parameter global berhasil disimpan.'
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
    if (!perms.convoyMonitor) return;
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
        err instanceof Error ? err.message : 'Gagal mengubah status rombongan.'
      );
    } finally {
      setActionBusyKey(null);
    }
  };

  const handleResolveSos = async (roomId: string) => {
    if (!perms.convoyMonitor) return;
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
        err instanceof Error ? err.message : 'Gagal mereset SOS.'
      );
    } finally {
      setActionBusyKey(null);
    }
  };

  const handleRemoveMember = async (roomId: string, memberUid: string) => {
    if (!perms.convoyMonitor) return;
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

  const handleSetUserPlanTier = async (
    targetUser: AdminUserSummary,
    planTier: PlanTier
  ) => {
    if (!authUser || !isVerifiedTravel || !perms.convoyMonitor) return;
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
        summary: `Mengubah paket langganan ${targetUser.fullName} menjadi ${PLAN_ENTITLEMENTS[planTier].name}.`,
      });
      setSubFeedback(
        `Paket ${targetUser.fullName} diubah ke ${PLAN_ENTITLEMENTS[planTier].name}.`
      );
    } catch (err) {
      setMonitorError(
        err instanceof Error ? err.message : 'Gagal mengubah paket langganan.'
      );
    } finally {
      setActionBusyKey(null);
    }
  };

  const grantedPermBadges = PERM_LABELS.filter((item) => perms[item.key]);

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
            <h1 className="text-sm font-bold truncate">Backend Admin Travel</h1>
            <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] truncate">
              Operasional Travel Terkelola · Izin oleh Super Admin
            </p>
          </div>
        </div>

        <span className="px-2.5 py-1 rounded-lg bg-[#ECFDF5] dark:bg-[#064E3B]/70 text-[#047857] dark:text-[#6EE7B7] text-[10px] font-bold shrink-0">
          ADMIN TRAVEL
        </span>
      </div>

      {/* Main Content */}
      <div className="flex-1 px-4 py-4 space-y-4">
        {!isVerifiedTravel ? (
          <div className="rounded-[22px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-5 space-y-4 shadow-xs">
            <div className="flex items-start gap-3">
              <div className="w-11 h-11 rounded-[14px] bg-[#FFFBEB] dark:bg-[#451A03] flex items-center justify-center text-[#B45309] dark:text-[#FCD34D] shrink-0">
                <ShieldAlert className="w-5 h-5" />
              </div>
              <div className="space-y-1">
                <h2 className="text-sm font-bold">
                  Akses Admin Travel Belum Aktif / Terverifikasi
                </h2>
                <p className="text-xs text-[#2D4A3D] dark:text-[#D1FAE5] leading-relaxed">
                  Pastikan akun Google Anda telah didaftarkan sebagai <strong>Admin Travel</strong> oleh Super Admin ({ADMIN_EMAIL}) dan email telah terverifikasi.
                </p>
              </div>
            </div>

            <button
              type="button"
              disabled={isSigningIn}
              onClick={onGoogleSignIn}
              className="w-full min-h-[46px] px-4 py-3 rounded-[14px] bg-[#047857] hover:bg-[#065F46] disabled:opacity-60 text-white text-sm font-semibold flex items-center justify-center gap-2 cursor-pointer"
            >
              <ShieldCheck className="w-4 h-4 shrink-0" />
              <span>
                {isSigningIn ? 'Menghubungkan Google...' : 'Verifikasi / Masuk dengan Google'}
              </span>
            </button>
          </div>
        ) : (
          <>
            {/* Operator Identity & Active Permission Strip */}
            <div className="rounded-[18px] bg-[#064E3B] text-white p-3.5 space-y-2.5">
              <div className="flex items-center justify-between gap-3">
                <div className="flex items-center gap-2.5 min-w-0">
                  <div className="w-9 h-9 rounded-xl bg-[#047857] border border-[#34D399]/30 flex items-center justify-center shrink-0">
                    <Briefcase className="w-4 h-4 text-[#FCD34D]" />
                  </div>
                  <div className="min-w-0">
                    <p className="text-xs font-bold truncate">
                      {staffAccess.label || 'Operator Admin Travel'}
                    </p>
                    <p className="text-[11px] text-[#A7F3D0] truncate">
                      {authUser?.email}
                    </p>
                  </div>
                </div>
                <span className="px-2 py-0.5 rounded-md bg-white/10 text-[#6EE7B7] text-[10px] font-bold shrink-0">
                  {grantedPermBadges.length} IZIN AKTIF
                </span>
              </div>

              {grantedPermBadges.length > 0 && (
                <div className="flex flex-wrap gap-1 pt-0.5">
                  {grantedPermBadges.map((item) => (
                    <span
                      key={item.key}
                      className="px-2 py-0.5 rounded-md bg-white/15 text-[#ECFDF5] text-[10px] font-semibold"
                    >
                      {item.label}
                    </span>
                  ))}
                </div>
              )}
            </div>

            {availableTabs.length === 0 ? (
              <div className="rounded-[20px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-5 text-center space-y-2">
                <ShieldAlert className="w-7 h-7 text-[#B45309] dark:text-[#FCD34D] mx-auto" />
                <p className="text-sm font-bold">
                  Belum Ada Modul Backend yang Diaktifkan
                </p>
                <p className="text-xs text-[#4D6659] dark:text-[#9CC2AE] leading-relaxed">
                  Super Admin belum mencentang hak akses modul backend untuk akun Admin Travel ini. Hubungi Super Admin untuk membuka modul Umroh, Toko, atau Pantau Rombongan.
                </p>
              </div>
            ) : (
              <>
                {/* Dynamic Navigation Tabs based strictly on Super Admin permissions */}
                <div
                  className={`grid gap-1 p-1 rounded-2xl bg-[#E6EFE9] dark:bg-[#091812] ${
                    availableTabs.length === 4
                      ? 'grid-cols-4'
                      : availableTabs.length === 3
                        ? 'grid-cols-3'
                        : availableTabs.length === 2
                          ? 'grid-cols-2'
                          : 'grid-cols-1'
                  }`}
                >
                  {availableTabs.map((tab) => {
                    const isSelected = activeTab === tab.id;
                    return (
                      <button
                        key={tab.id}
                        type="button"
                        onClick={() => setActiveTab(tab.id)}
                        className={`py-2.5 px-2 rounded-xl text-[11px] font-bold flex items-center justify-center gap-1 transition-all cursor-pointer ${
                          isSelected
                            ? tab.id === 'settings'
                              ? 'bg-white dark:bg-[#0C1E17] text-[#B45309] dark:text-[#FCD34D] shadow-xs'
                              : 'bg-white dark:bg-[#0C1E17] text-[#047857] dark:text-[#6EE7B7] shadow-xs'
                            : 'text-[#4D6659] dark:text-[#9CC2AE]'
                        }`}
                      >
                        {tab.id === 'monitoring' && <Activity className="w-3.5 h-3.5 shrink-0" />}
                        {tab.id === 'umrah' && <Plane className="w-3.5 h-3.5 shrink-0" />}
                        {tab.id === 'store' && <ShoppingBag className="w-3.5 h-3.5 shrink-0" />}
                        {tab.id === 'settings' && <Settings className="w-3.5 h-3.5 shrink-0" />}
                        <span className="truncate">{tab.label}</span>
                      </button>
                    );
                  })}
                </div>

                {/* TAB: UMROH */}
                {activeTab === 'umrah' && (perms.umrahBookings || perms.umrahPackages) && (
                  <div className="space-y-3">
                    {perms.featureVisibility && (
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
                                ? 'Menu Pemesanan Umroh Disembunyikan (Hide)'
                                : 'Menu Pemesanan Umroh Tampil di Dashboard'}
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
                          className={`px-3 py-2 rounded-xl text-[11px] font-bold shrink-0 cursor-pointer ${
                            globalConfig.hideUmrahBooking
                              ? 'bg-[#047857] text-white'
                              : 'bg-[#B45309] text-white'
                          }`}
                        >
                          {globalConfig.hideUmrahBooking ? 'Unhide' : 'Hide'}
                        </button>
                      </div>
                    )}
                    <UmrahAdminBackendPanel
                      adminUid={authUser?.uid || ''}
                      auditActorRole={actorRole}
                      canManageBookings={perms.umrahBookings}
                      canManagePackages={perms.umrahPackages}
                    />
                  </div>
                )}

                {/* TAB: TOKO SAFAR */}
                {activeTab === 'store' && (perms.storeOrders || perms.storeCatalog) && (
                  <div className="space-y-3">
                    {perms.featureVisibility && (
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
                                ? 'Etalase Toko Disembunyikan (Hide)'
                                : 'Etalase Toko Tampil untuk Jamaah'}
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
                          className={`px-3 py-2 rounded-xl text-[11px] font-bold shrink-0 cursor-pointer ${
                            globalConfig.hideStore
                              ? 'bg-[#047857] text-white'
                              : 'bg-[#B45309] text-white'
                          }`}
                        >
                          {globalConfig.hideStore ? 'Unhide' : 'Hide'}
                        </button>
                      </div>
                    )}
                    <StoreAdminBackendPanel
                      adminUid={authUser?.uid || ''}
                      auditActorRole={actorRole}
                      canManageOrders={perms.storeOrders}
                      canManageCatalog={perms.storeCatalog}
                    />
                  </div>
                )}

                {/* TAB: PANTAU ROMBONGAN */}
                {activeTab === 'monitoring' && perms.convoyMonitor && (
                  <div className="space-y-4 pb-6">
                    <div className="grid grid-cols-2 gap-2.5">
                      <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3.5 space-y-1">
                        <div className="flex items-center justify-between text-[#047857] dark:text-[#34D399]">
                          <span className="text-[11px] font-semibold">Online Sekarang</span>
                          <Activity className="w-4 h-4" />
                        </div>
                        <p className="text-2xl font-extrabold tabular-nums">
                          {metrics.onlineCount}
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
                      </div>

                      <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3.5 space-y-1">
                        <div className="flex items-center justify-between text-[#047857] dark:text-[#34D399]">
                          <span className="text-[11px] font-semibold">Grup Aktif</span>
                          <Users className="w-4 h-4" />
                        </div>
                        <p className="text-2xl font-extrabold tabular-nums">
                          {metrics.activeRoomsCount}
                        </p>
                      </div>

                      <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3.5 space-y-1">
                        <div className="flex items-center justify-between text-[#2D4A3D] dark:text-[#D1FAE5]">
                          <span className="text-[11px] font-semibold">Akun Jamaah</span>
                          <ShieldCheck className="w-4 h-4" />
                        </div>
                        <p className="text-2xl font-extrabold tabular-nums">
                          {metrics.totalRegisteredUsers}
                        </p>
                      </div>
                    </div>

                    {monitorError && (
                      <div className="rounded-xl bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-800 px-3 py-2 text-xs text-red-700 dark:text-red-300 flex items-start gap-2">
                        <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5" />
                        <span>{monitorError}</span>
                      </div>
                    )}

                    {/* Rooms List */}
                    <div className="space-y-2.5">
                      <h2 className="text-xs font-bold uppercase tracking-wider text-[#4D6659] dark:text-[#9CC2AE]">
                        Grup Rombongan ({rooms.length})
                      </h2>
                      {rooms.length === 0 ? (
                        <div className="rounded-[18px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-5 text-center text-xs text-[#4D6659] dark:text-[#9CC2AE]">
                          Belum ada grup rombongan aktif.
                        </div>
                      ) : (
                        rooms.map((room) => {
                          const isExpanded = expandedRoomId === room.roomId;
                          const isActive = room.status === 'ACTIVE';
                          return (
                            <div
                              key={room.roomId}
                              className={`rounded-[18px] bg-white dark:bg-[#0C1E17] border p-3.5 space-y-2.5 ${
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
                                    <span className="px-2 py-0.5 rounded-md bg-[#F4F8F5] dark:bg-[#091812] text-[10px] font-bold">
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
                                    {room.destinationName} · {room.members.length} jamaah
                                  </p>
                                </div>
                                <button
                                  type="button"
                                  onClick={() =>
                                    setExpandedRoomId(isExpanded ? null : room.roomId)
                                  }
                                  className="p-2 rounded-xl hover:bg-[#F4F8F5] dark:hover:bg-[#132E24] cursor-pointer"
                                >
                                  {isExpanded ? (
                                    <ChevronUp className="w-4 h-4" />
                                  ) : (
                                    <ChevronDown className="w-4 h-4" />
                                  )}
                                </button>
                              </div>

                              <div className="flex flex-wrap gap-2">
                                <button
                                  type="button"
                                  disabled={actionBusyKey === `status-${room.roomId}`}
                                  onClick={() => void handleRoomStatusToggle(room)}
                                  className={`px-3 py-1.5 rounded-xl text-[11px] font-semibold flex items-center gap-1 cursor-pointer ${
                                    isActive
                                      ? 'bg-[#FFFBEB] dark:bg-[#451A03]/60 text-[#B45309] dark:text-[#FCD34D]'
                                      : 'bg-[#ECFDF5] dark:bg-[#064E3B]/60 text-[#047857] dark:text-[#6EE7B7]'
                                  }`}
                                >
                                  <Power className="w-3 h-3" />
                                  <span>{isActive ? 'Akhiri' : 'Aktifkan'}</span>
                                </button>
                                {room.sosActive && (
                                  <button
                                    type="button"
                                    disabled={actionBusyKey === `sos-${room.roomId}`}
                                    onClick={() => void handleResolveSos(room.roomId)}
                                    className="px-3 py-1.5 rounded-xl bg-red-600 text-white text-[11px] font-semibold flex items-center gap-1 cursor-pointer"
                                  >
                                    <CheckCircle2 className="w-3 h-3" />
                                    <span>Reset SOS</span>
                                  </button>
                                )}
                              </div>

                              {isExpanded && (
                                <div className="pt-2 border-t border-[#D8E6DD] dark:border-[#1B3B2E] space-y-1.5">
                                  {room.members.map((m) => (
                                    <div
                                      key={m.id}
                                      className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] px-2.5 py-2 flex items-center justify-between gap-2"
                                    >
                                      <div className="min-w-0 flex-1">
                                        <p className="text-xs font-bold truncate">
                                          {m.fullName}
                                        </p>
                                        <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] truncate">
                                          {m.conditionStatus} · {m.mapPosition.speedKmh} km/j
                                        </p>
                                      </div>
                                      <button
                                        type="button"
                                        disabled={actionBusyKey === `kick-${room.roomId}-${m.id}`}
                                        onClick={() => void handleRemoveMember(room.roomId, m.id)}
                                        className="px-2 py-1 rounded-lg text-[10px] font-semibold text-red-600 hover:bg-red-50 dark:hover:bg-red-950/40 cursor-pointer"
                                      >
                                        Keluarkan
                                      </button>
                                    </div>
                                  ))}
                                </div>
                              )}
                            </div>
                          );
                        })
                      )}
                    </div>

                    {/* Presence */}
                    {presenceList.length > 0 && (
                      <div className="space-y-2">
                        <h2 className="text-xs font-bold uppercase tracking-wider text-[#4D6659] dark:text-[#9CC2AE]">
                          Jamaah Aktif ({presenceList.length})
                        </h2>
                        {presenceList.slice(0, 20).map((p) => {
                          const age = formatAgeLabel(p.lastSeenMs);
                          return (
                            <div
                              key={p.uid}
                              className="rounded-[16px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] px-3.5 py-2.5 flex items-center justify-between gap-2"
                            >
                              <div className="flex items-center gap-2 min-w-0">
                                {p.platform === 'android' ? (
                                  <Smartphone className="w-4 h-4 text-[#047857] shrink-0" />
                                ) : (
                                  <Globe className="w-4 h-4 text-[#047857] shrink-0" />
                                )}
                                <div className="min-w-0">
                                  <p className="text-xs font-bold truncate">{p.fullName}</p>
                                  <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] truncate">
                                    {p.email || '-'} · {age.label}
                                  </p>
                                </div>
                              </div>
                            </div>
                          );
                        })}
                      </div>
                    )}

                    {/* Users & Subscription */}
                    <div className="space-y-2.5">
                      <h2 className="text-xs font-bold uppercase tracking-wider text-[#4D6659] dark:text-[#9CC2AE]">
                        Direktori Jamaah ({users.length})
                      </h2>
                      <div className="relative">
                        <Search className="w-4 h-4 text-[#4D6659] absolute left-3 top-1/2 -translate-y-1/2" />
                        <input
                          type="text"
                          value={userSearch}
                          onChange={(e) => setUserSearch(e.target.value)}
                          placeholder="Cari nama, email, travel, atau kota..."
                          className="w-full pl-9 pr-3 py-2.5 rounded-xl bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none focus:border-[#047857]"
                        />
                      </div>

                      {subFeedback && (
                        <div className="rounded-xl bg-emerald-50 dark:bg-emerald-950/50 border border-emerald-200 dark:border-emerald-800 px-3 py-2 text-xs text-emerald-700 dark:text-emerald-300">
                          {subFeedback}
                        </div>
                      )}

                      {filteredUsers.slice(0, 25).map((u) => {
                        const userSub = subscriptionsByUid[u.uid] || null;
                        const effectiveTier = resolveEffectivePlanTier(
                          userSub,
                          u.email.toLowerCase() === ADMIN_EMAIL.toLowerCase()
                        );
                        const isPrimary =
                          u.email.toLowerCase() === ADMIN_EMAIL.toLowerCase();
                        return (
                          <div
                            key={u.uid}
                            className="rounded-[16px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] px-3.5 py-2.5 space-y-2"
                          >
                            <div className="flex items-center gap-2.5">
                              <ConvoyAvatar
                                preset={u.avatarPreset}
                                photoUrl={u.avatarPhotoUrl}
                                name={u.fullName}
                                sizeClass="w-8 h-8"
                              />
                              <div className="min-w-0 flex-1">
                                <div className="flex items-center gap-1.5 flex-wrap">
                                  <p className="text-xs font-bold truncate">{u.fullName}</p>
                                  <span className="px-1.5 py-0.5 rounded bg-[#ECFDF5] dark:bg-[#064E3B] text-[#047857] dark:text-[#6EE7B7] text-[9px] font-bold inline-flex items-center gap-0.5">
                                    <Crown className="w-2.5 h-2.5" />
                                    {effectiveTier}
                                  </span>
                                </div>
                                <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE] truncate">
                                  {u.email || '-'}
                                  {u.clubName ? ` · ${u.clubName}` : ''}
                                </p>
                              </div>
                            </div>
                            {!isPrimary && (
                              <div className="flex items-center gap-1.5 pt-1 border-t border-[#E6EFE9] dark:border-[#1B3B2E]">
                                {(
                                  [
                                    { tier: 'FREE' as PlanTier, label: 'Gratis' },
                                    { tier: 'MONTHLY' as PlanTier, label: 'Bulanan' },
                                    { tier: 'ANNUAL' as PlanTier, label: 'Tahunan' },
                                  ] as const
                                ).map((btn) => (
                                  <button
                                    key={btn.tier}
                                    type="button"
                                    disabled={actionBusyKey === `sub-${u.uid}-${btn.tier}`}
                                    onClick={() => void handleSetUserPlanTier(u, btn.tier)}
                                    className={`flex-1 py-1.5 px-2 rounded-lg text-[10px] font-bold cursor-pointer ${
                                      effectiveTier === btn.tier
                                        ? 'bg-[#047857] text-white'
                                        : 'bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E]'
                                    }`}
                                  >
                                    {btn.label}
                                  </button>
                                ))}
                              </div>
                            )}
                          </div>
                        );
                      })}
                    </div>
                  </div>
                )}

                {/* TAB: FITUR & INFO (Requires featureVisibility) */}
                {activeTab === 'settings' && perms.featureVisibility && (
                  <div className="space-y-4 pb-6">
                    {/* Hide / Unhide Features */}
                    <div className="rounded-[20px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3">
                      <div className="flex items-center gap-2">
                        <EyeOff className="w-4 h-4 text-[#B45309] dark:text-[#FCD34D]" />
                        <div>
                          <h2 className="text-sm font-bold">
                            Hide / Unhide Fitur Sementara
                          </h2>
                          <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE]">
                            Sembunyikan menu yang belum siap dari Web &amp; Android.
                          </p>
                        </div>
                      </div>

                      {(
                        [
                          { key: 'hideUmrahBooking' as const, label: 'Pemesanan Paket & Kesiapan Umroh' },
                          { key: 'hideStore' as const, label: 'Toko Safar & Kuota Roaming' },
                          { key: 'hideManasikGuide' as const, label: 'Panduan Manasik Umroh & Haji' },
                          { key: 'hidePrayerGuide' as const, label: 'Kumpulan Doa Travel & Harian' },
                          { key: 'hideManasikAssistant' as const, label: 'Tanya Mutawwif AI' },
                          { key: 'hideTripHistory' as const, label: 'Riwayat Safar & Ekspor Log' },
                        ] as const
                      ).map((item) => {
                        const isHidden = Boolean(configDraft[item.key]);
                        return (
                          <label
                            key={item.key}
                            className="flex items-center justify-between gap-3 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] px-3 py-2.5 cursor-pointer"
                          >
                            <span className="text-xs font-semibold">{item.label}</span>
                            <input
                              type="checkbox"
                              checked={isHidden}
                              onChange={(e) =>
                                setConfigDraft((prev) => ({
                                  ...prev,
                                  [item.key]: e.target.checked,
                                }))
                              }
                              className="w-5 h-5 accent-[#B45309]"
                            />
                          </label>
                        );
                      })}
                    </div>

                    {/* Broadcast Pengumuman */}
                    <div className="rounded-[20px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3">
                      <div className="flex items-center justify-between gap-2">
                        <div className="flex items-center gap-2">
                          <Megaphone className="w-4 h-4 text-[#B45309] dark:text-[#FCD34D]" />
                          <h2 className="text-sm font-bold">Pengumuman Global Travel</h2>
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
                        placeholder="Judul pengumuman"
                        className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none"
                      />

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
                        placeholder="Isi pesan broadcast untuk seluruh jamaah..."
                        className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs outline-none resize-none"
                      />
                    </div>

                    {/* Toleransi Default Room */}
                    <div className="rounded-[20px] bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-3">
                      <div className="flex items-center gap-2">
                        <Wrench className="w-4 h-4 text-[#047857] dark:text-[#34D399]" />
                        <h2 className="text-sm font-bold">Parameter Default Room</h2>
                      </div>
                      <div className="grid grid-cols-2 gap-2.5">
                        <div>
                          <label className="block text-[11px] font-semibold mb-1">
                            Toleransi Jalur (m)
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
                            className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs"
                          />
                        </div>
                        <div>
                          <label className="block text-[11px] font-semibold mb-1">
                            Batas Terpisah (m)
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
                            className="w-full px-3 py-2 rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] text-xs"
                          />
                        </div>
                      </div>
                    </div>

                    {configFeedback && (
                      <div className="rounded-xl bg-emerald-50 dark:bg-emerald-950/50 border border-emerald-200 dark:border-emerald-800 px-3 py-2 text-xs text-emerald-700 dark:text-emerald-300">
                        {configFeedback}
                      </div>
                    )}

                    <button
                      type="button"
                      disabled={isSavingConfig}
                      onClick={() => void handleSaveGlobalConfig()}
                      className="w-full min-h-[48px] px-4 py-3 rounded-[14px] bg-[#047857] hover:bg-[#065F46] disabled:opacity-60 text-white text-sm font-semibold flex items-center justify-center gap-2 cursor-pointer"
                    >
                      {isSavingConfig ? (
                        <RefreshCw className="w-4 h-4 animate-spin" />
                      ) : (
                        <Save className="w-4 h-4" />
                      )}
                      <span>Simpan Pengaturan Travel</span>
                    </button>
                  </div>
                )}
              </>
            )}
          </>
        )}
      </div>
    </div>
  );
}
