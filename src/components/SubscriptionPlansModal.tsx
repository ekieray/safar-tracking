import { useState } from 'react';
import {
  Check,
  CheckCircle2,
  Clock,
  Copy,
  Crown,
  Lock,
  ShieldAlert,
  Sparkles,
  Users,
  X,
} from 'lucide-react';
import {
  getPlanEntitlements,
  PLAN_ENTITLEMENTS,
} from '../data/subscriptionPlans';
import { PlanTier, UserSubscription } from '../types/convoy';
import { ADMIN_EMAIL } from '../services/convoySyncService';

interface SubscriptionPlansModalProps {
  isOpen: boolean;
  effectivePlanTier: PlanTier;
  subscription: UserSubscription | null;
  monthlyRoomsUsed: number;
  aiUsedToday: number;
  userEmail?: string | null;
  userUid?: string | null;
  triggerReason?: string | null;
  isAdminUser?: boolean;
  onClose: () => void;
}

const PLAN_ORDER: PlanTier[] = ['FREE', 'MONTHLY', 'ANNUAL'];

function formatExpiryDateLabel(expiresAtMs: number): string {
  if (!expiresAtMs || expiresAtMs <= 0) return 'Aktif Selamanya';
  return new Date(expiresAtMs).toLocaleDateString('id-ID', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
  });
}

export function SubscriptionPlansModal({
  isOpen,
  effectivePlanTier,
  subscription,
  monthlyRoomsUsed,
  aiUsedToday,
  userEmail,
  userUid,
  triggerReason,
  isAdminUser = false,
  onClose,
}: SubscriptionPlansModalProps) {
  const [copiedActivate, setCopiedActivate] = useState(false);

  if (!isOpen) return null;

  const activeEntitlements = getPlanEntitlements(effectivePlanTier);

  const handleCopyActivationRequest = async (targetTier: PlanTier) => {
    const planName = PLAN_ENTITLEMENTS[targetTier].name;
    const message = [
      `Halo Admin Safar Tracking (${ADMIN_EMAIL}),`,
      `Saya ingin mengaktifkan paket ${planName} (${PLAN_ENTITLEMENTS[targetTier].priceLabel} ${PLAN_ENTITLEMENTS[targetTier].billingCycleLabel}).`,
      `Email Akun: ${userEmail || '(Belum login email)'}`,
      `UID Akun: ${userUid || '(Belum tersedia)'}`,
    ].join('\n');

    try {
      await navigator.clipboard.writeText(message);
      setCopiedActivate(true);
      window.setTimeout(() => setCopiedActivate(false), 3000);
    } catch {
      // ignore clipboard restriction
    }
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="subscription-plans-modal-title"
      className="fixed inset-0 z-50 bg-black/60 backdrop-blur-[2px] flex items-end sm:items-center justify-center p-0 sm:p-4"
      onClick={onClose}
    >
      <div
        className="w-full max-w-[440px] max-h-[90vh] flex flex-col rounded-t-[26px] sm:rounded-[24px] bg-[#F4F8F5] dark:bg-[#06130E] border border-[#D8E6DD] dark:border-[#1B3B2E] shadow-2xl overflow-hidden text-[#0B1F16] dark:text-[#ECFDF5]"
        onClick={(e) => e.stopPropagation()}
      >
        {/* Header */}
        <div className="shrink-0 px-4 py-3.5 bg-white dark:bg-[#0C1E17] border-b border-[#D8E6DD] dark:border-[#1B3B2E] flex items-start justify-between gap-2">
          <div className="flex items-center gap-2.5 min-w-0">
            <div className="w-10 h-10 rounded-xl bg-[#FFFBEB] dark:bg-[#451A03] text-[#B45309] dark:text-[#FCD34D] flex items-center justify-center shrink-0">
              <Crown className="w-5 h-5" />
            </div>
            <div className="min-w-0">
              <h2
                id="subscription-plans-modal-title"
                className="text-sm font-bold truncate"
              >
                3 Paket Layanan Safar Tracking
              </h2>
              <p className="text-[11px] text-[#4D6659] dark:text-[#9CC2AE] truncate">
                Paket aktif Anda:{' '}
                <span className="font-bold text-[#047857] dark:text-[#6EE7B7]">
                  {activeEntitlements.name}
                  {isAdminUser ? ' (Super Admin)' : ''}
                </span>
              </p>
            </div>
          </div>

          <button
            type="button"
            onClick={onClose}
            aria-label="Tutup Daftar Paket"
            className="w-9 h-9 rounded-full flex items-center justify-center text-[#4D6659] hover:bg-[#ECFDF5] dark:hover:bg-[#133025] cursor-pointer shrink-0"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Scrollable Content */}
        <div className="flex-1 overflow-y-auto p-4 space-y-3.5">
          {triggerReason && (
            <div className="rounded-2xl bg-[#FFFBEB] dark:bg-[#451A03]/70 border border-[#F59E0B] px-3.5 py-2.5 flex items-start gap-2 text-xs text-[#92400E] dark:text-[#FCD34D]">
              <Lock className="w-4 h-4 shrink-0 mt-0.5 text-[#D97706]" />
              <p className="leading-relaxed font-medium">{triggerReason}</p>
            </div>
          )}

          {/* Active Quota Summary */}
          <div className="rounded-2xl bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3.5 space-y-2">
            <div className="flex items-center justify-between gap-2 text-xs">
              <span className="font-semibold text-[#4D6659] dark:text-[#9CC2AE]">
                Pemakaian Akun Saat Ini
              </span>
              {subscription && effectivePlanTier !== 'FREE' && subscription.expiresAtMs > 0 && (
                <span className="px-2 py-0.5 rounded-md bg-[#ECFDF5] dark:bg-[#064E3B] text-[#047857] dark:text-[#6EE7B7] text-[10px] font-bold">
                  Berlaku s/d {formatExpiryDateLabel(subscription.expiresAtMs)}
                </span>
              )}
            </div>
            <div className="grid grid-cols-2 gap-2">
              <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-2.5">
                <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE]">
                  Buat Room Bulan Ini
                </p>
                <p className="text-sm font-extrabold tabular-nums mt-0.5">
                  {activeEntitlements.maxRoomsPerMonth === null
                    ? `${monthlyRoomsUsed} / Unlimited`
                    : `${monthlyRoomsUsed} / ${activeEntitlements.maxRoomsPerMonth} room`}
                </p>
              </div>
              <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#091812] border border-[#D8E6DD] dark:border-[#1B3B2E] p-2.5">
                <p className="text-[10px] text-[#4D6659] dark:text-[#9CC2AE]">
                  Tanya Mutawwif AI Hari Ini
                </p>
                <p className="text-sm font-extrabold tabular-nums mt-0.5">
                  {aiUsedToday} / {activeEntitlements.aiDailyQuota}
                </p>
              </div>
            </div>
          </div>

          {/* 3 Segment Cards */}
          {PLAN_ORDER.map((tier) => {
            const plan = PLAN_ENTITLEMENTS[tier];
            const isCurrent = effectivePlanTier === tier;
            const isPopular = tier === 'MONTHLY';
            const isAnnual = tier === 'ANNUAL';

            return (
              <div
                key={tier}
                className={`rounded-[20px] p-4 border transition-all space-y-3 ${
                  isCurrent
                    ? 'bg-white dark:bg-[#0C1E17] border-2 border-[#047857] dark:border-[#34D399] shadow-sm'
                    : isAnnual
                      ? 'bg-gradient-to-br from-[#064E3B] to-[#041D14] text-white border-[#10B981]/50'
                      : 'bg-white dark:bg-[#0C1E17] border-[#D8E6DD] dark:border-[#1B3B2E]'
                }`}
              >
                <div className="flex items-start justify-between gap-2">
                  <div>
                    <div className="flex items-center gap-1.5 flex-wrap">
                      <h3 className="text-sm font-bold">{plan.name}</h3>
                      {isCurrent && (
                        <span className="px-2 py-0.5 rounded-full bg-[#ECFDF5] dark:bg-[#064E3B] text-[#047857] dark:text-[#6EE7B7] text-[10px] font-bold">
                          Paket Aktif
                        </span>
                      )}
                      {isPopular && !isCurrent && (
                        <span className="px-2 py-0.5 rounded-full bg-[#FFFBEB] dark:bg-[#451A03] text-[#B45309] dark:text-[#FCD34D] text-[10px] font-bold">
                          Terpopuler
                        </span>
                      )}
                      {isAnnual && !isCurrent && (
                        <span className="px-2 py-0.5 rounded-full bg-white/15 text-[#FCD34D] text-[10px] font-bold">
                          Hemat Travel
                        </span>
                      )}
                    </div>
                    <p
                      className={`text-[11px] mt-0.5 ${
                        isAnnual && !isCurrent
                          ? 'text-[#A7F3D0]'
                          : 'text-[#4D6659] dark:text-[#9CC2AE]'
                      }`}
                    >
                      {plan.tagline}
                    </p>
                  </div>
                  <div className="text-right shrink-0">
                    <p className="text-base font-extrabold tabular-nums">
                      {plan.priceLabel}
                    </p>
                    <p
                      className={`text-[10px] ${
                        isAnnual && !isCurrent
                          ? 'text-[#A7F3D0]'
                          : 'text-[#4D6659] dark:text-[#9CC2AE]'
                      }`}
                    >
                      {plan.billingCycleLabel}
                    </p>
                  </div>
                </div>

                <ul className="space-y-1.5 text-[11px]">
                  <li className="flex items-start gap-2">
                    <Users className="w-3.5 h-3.5 shrink-0 mt-0.5 text-[#10B981]" />
                    <span>
                      {tier === 'FREE'
                        ? 'Maks. 5 peserta / room (1 Ketua + 4 Anggota) · Ketua tetap wajib terdaftar Admin'
                        : `Maks. ${plan.maxMembersPerRoom} peserta / room · Ketua terdaftar Admin`}
                    </span>
                  </li>
                  <li className="flex items-start gap-2">
                    <Clock className="w-3.5 h-3.5 shrink-0 mt-0.5 text-[#10B981]" />
                    <span>
                      {plan.roomDurationLimitHours
                        ? `Aktif maks. ${plan.roomDurationLimitHours} jam/room (pengingat upgrade tiap 15 mnt mulai jam ke-11)`
                        : 'Durasi aktif room tanpa batas waktu'}
                    </span>
                  </li>
                  <li className="flex items-start gap-2">
                    <CheckCircle2 className="w-3.5 h-3.5 shrink-0 mt-0.5 text-[#10B981]" />
                    <span>
                      {plan.maxRoomsPerMonth === null
                        ? 'Buat room tanpa batas per bulan & aktif bersamaan unlimited'
                        : `Kuota buat ${plan.maxRoomsPerMonth} room / bulan (${plan.maxConcurrentActiveRooms} room aktif bersamaan)`}
                    </span>
                  </li>
                  <li className="flex items-start gap-2">
                    <Sparkles className="w-3.5 h-3.5 shrink-0 mt-0.5 text-[#F59E0B]" />
                    <span>
                      {tier === 'FREE'
                        ? `1 titik tujuan · Radio Penerima saja · Chat teks & Broadcast Mutawwif · AI ${plan.aiDailyQuota}/hari · 3 riwayat lokal`
                        : `Multi-stop ${plan.maxDestinationStops} titik · Radio Pemancar + Penerima · Voice Note · Broadcast · Keluarga · Failover · AI ${plan.aiDailyQuota}/hari · Ekspor GPX/JSON/PNG`}
                    </span>
                  </li>
                  <li className="flex items-start gap-2">
                    <ShieldAlert className="w-3.5 h-3.5 shrink-0 mt-0.5 text-[#EF4444]" />
                    <span className="font-semibold">
                      Tombol Darurat SOS 100% Gratis &amp; selalu aktif
                    </span>
                  </li>
                </ul>

                {tier !== 'FREE' && !isCurrent && (
                  <button
                    type="button"
                    onClick={() => void handleCopyActivationRequest(tier)}
                    className={`w-full min-h-[42px] px-3.5 rounded-xl text-xs font-bold flex items-center justify-center gap-1.5 transition-colors cursor-pointer ${
                      isAnnual
                        ? 'bg-[#F59E0B] hover:bg-[#D97706] text-[#06130E]'
                        : 'bg-[#047857] hover:bg-[#065F46] text-white'
                    }`}
                  >
                    {copiedActivate ? (
                      <>
                        <Check className="w-3.5 h-3.5" />
                        <span>Format Aktivasi Disalin! Kirim ke Admin</span>
                      </>
                    ) : (
                      <>
                        <Copy className="w-3.5 h-3.5" />
                        <span>Aktifkan {plan.name} via Admin</span>
                      </>
                    )}
                  </button>
                )}
              </div>
            );
          })}

          <div className="rounded-xl bg-[#ECFDF5] dark:bg-[#064E3B]/40 border border-[#A7F3D0] dark:border-[#059669] px-3 py-2.5 text-[11px] text-[#065F46] dark:text-[#A7F3D0] leading-relaxed">
            Aktivasi Member Bulanan &amp; Tahunan diproses langsung oleh Super Admin ({ADMIN_EMAIL}) secara real-time di tab Admin Backend. Ketuk tombol aktifkan di atas untuk menyalin ID akun Anda.
          </div>
        </div>

        {/* Footer */}
        <div className="shrink-0 p-3 bg-white dark:bg-[#0C1E17] border-t border-[#D8E6DD] dark:border-[#1B3B2E]">
          <button
            type="button"
            onClick={onClose}
            className="w-full min-h-[44px] rounded-xl border border-[#C6DACD] dark:border-[#1E3F31] text-xs font-semibold hover:bg-[#F4F8F5] dark:hover:bg-[#132E24] cursor-pointer"
          >
            Tutup
          </button>
        </div>
      </div>
    </div>
  );
}
