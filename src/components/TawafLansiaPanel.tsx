import { useEffect, useState } from 'react';
import {
  Check,
  CheckCircle2,
  RotateCcw,
  RotateCw,
  Square,
  Undo2,
  Volume2,
} from 'lucide-react';
import {
  advanceElderlyTawafRound,
  buildElderlyTawafSpeechText,
  ELDERLY_TAWAF_CLOSING_STEPS,
  ELDERLY_TAWAF_ROUNDS,
  ElderlyTawafState,
  ElderlyTawafTextSize,
  loadElderlyTawafState,
  resetElderlyTawafState,
  rewindElderlyTawafRound,
  saveElderlyTawafState,
  toggleElderlyTawafClosingStep,
} from '../data/elderlyTawafData';
import { currentClock } from '../utils/convoyHelpers';

interface TawafLansiaPanelProps {
  onOpenAssistant?: (initialPrompt?: string) => void;
  compact?: boolean;
}

export function TawafLansiaPanel({
  onOpenAssistant,
  compact = false,
}: TawafLansiaPanelProps) {
  const [state, setState] = useState<ElderlyTawafState>(() => loadElderlyTawafState());
  const [confirmReset, setConfirmReset] = useState(false);
  const [isSpeaking, setIsSpeaking] = useState(false);

  const isXLarge = state.textSize === 'xlarge';
  const isAllDone = state.completedRounds >= 7;
  const activeRoundIndex = Math.min(6, Math.max(0, state.completedRounds));
  const activeRound = ELDERLY_TAWAF_ROUNDS[activeRoundIndex];

  const stopSpeech = () => {
    if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
      try {
        window.speechSynthesis.cancel();
      } catch {
        // Ignore speech cancel failure
      }
    }
    setIsSpeaking(false);
  };

  useEffect(() => {
    saveElderlyTawafState(state);
  }, [state]);

  useEffect(() => {
    return () => {
      if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
        try {
          window.speechSynthesis.cancel();
        } catch {
          // Ignore cleanup failure
        }
      }
    };
  }, []);

  const triggerHaptic = () => {
    if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
      try {
        navigator.vibrate(45);
      } catch {
        // Ignore vibration unsupported
      }
    }
  };

  const handleAdvance = () => {
    stopSpeech();
    setConfirmReset(false);
    triggerHaptic();
    setState((prev) => advanceElderlyTawafRound(prev, currentClock()));
  };

  const handleRewind = () => {
    stopSpeech();
    setConfirmReset(false);
    setState((prev) => rewindElderlyTawafRound(prev, currentClock()));
  };

  const handleReset = () => {
    stopSpeech();
    setConfirmReset(false);
    setState((prev) => resetElderlyTawafState(prev.textSize));
  };

  const handleSetTextSize = (size: ElderlyTawafTextSize) => {
    setState((prev) => ({ ...prev, textSize: size }));
  };

  const handleToggleClosingStep = (stepId: string) => {
    setState((prev) => toggleElderlyTawafClosingStep(prev, stepId));
  };

  const handleJumpRound = (targetCompletedRounds: number) => {
    stopSpeech();
    setConfirmReset(false);
    setState((prev) => ({
      ...prev,
      completedRounds: Math.max(0, Math.min(7, targetCompletedRounds)),
      updatedAtLabel: currentClock(),
    }));
  };

  const handleToggleSpeech = () => {
    if (isSpeaking) {
      stopSpeech();
      return;
    }
    if (typeof window === 'undefined' || !('speechSynthesis' in window)) {
      return;
    }
    try {
      window.speechSynthesis.cancel();
      const text = buildElderlyTawafSpeechText(state.completedRounds, activeRound);
      const utterance = new SpeechSynthesisUtterance(text);
      utterance.lang = 'id-ID';
      utterance.rate = 0.88;
      utterance.onend = () => setIsSpeaking(false);
      utterance.onerror = () => setIsSpeaking(false);
      setIsSpeaking(true);
      window.speechSynthesis.speak(utterance);
    } catch {
      setIsSpeaking(false);
    }
  };

  const canUseSpeech =
    typeof window !== 'undefined' && 'speechSynthesis' in window;

  const titleClass = isXLarge
    ? 'text-2xl sm:text-[26px] font-extrabold leading-tight'
    : 'text-xl sm:text-2xl font-extrabold leading-tight';
  const bodyClass = isXLarge
    ? 'text-lg sm:text-[19px] leading-relaxed'
    : 'text-base sm:text-[17px] leading-relaxed';
  const subLabelClass = isXLarge
    ? 'text-sm sm:text-base font-bold'
    : 'text-xs sm:text-sm font-bold';
  const arabicClass = isXLarge
    ? 'text-[28px] sm:text-[32px] leading-[1.9] font-semibold'
    : 'text-[24px] sm:text-[26px] leading-[1.8] font-semibold';

  return (
    <div className={compact ? 'space-y-4' : 'space-y-5'}>
      {/* Toolbar Pengaturan Bacaan Lansia */}
      <div className="rounded-2xl bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-3.5 flex flex-wrap items-center justify-between gap-3">
        <div className="space-y-1">
          <p className="text-sm font-bold text-[#0B1F16] dark:text-[#ECFDF5]">
            Ukuran Huruf Layar
          </p>
          <div className="inline-flex items-center gap-1 p-1 rounded-xl bg-[#F4F8F5] dark:bg-[#07140F] border border-[#D8E6DD] dark:border-[#1B3B2E]">
            <button
              type="button"
              onClick={() => handleSetTextSize('large')}
              className={`min-h-[44px] px-4 rounded-lg text-sm font-bold whitespace-nowrap transition-colors cursor-pointer ${
                !isXLarge
                  ? 'bg-[#047857] text-white'
                  : 'text-[#355346] dark:text-[#B7DFCB] hover:bg-white/70 dark:hover:bg-[#132E24]'
              }`}
            >
              Besar
            </button>
            <button
              type="button"
              onClick={() => handleSetTextSize('xlarge')}
              className={`min-h-[44px] px-4 rounded-lg text-sm font-bold whitespace-nowrap transition-colors cursor-pointer ${
                isXLarge
                  ? 'bg-[#047857] text-white'
                  : 'text-[#355346] dark:text-[#B7DFCB] hover:bg-white/70 dark:hover:bg-[#132E24]'
              }`}
            >
              Sangat Besar
            </button>
          </div>
        </div>

        {canUseSpeech && (
          <button
            type="button"
            onClick={handleToggleSpeech}
            className={`min-h-[48px] px-4 py-2.5 rounded-xl text-sm font-bold flex items-center gap-2 border transition-colors cursor-pointer whitespace-nowrap ${
              isSpeaking
                ? 'bg-[#B45309] text-white border-[#B45309]'
                : 'bg-[#ECFDF5] dark:bg-[#064E3B]/70 text-[#065F46] dark:text-[#A7F3D0] border-[#A7F3D0] dark:border-[#059669]'
            }`}
          >
            {isSpeaking ? (
              <>
                <Square className="w-4 h-4 fill-current shrink-0" />
                <span>Hentikan Suara</span>
              </>
            ) : (
              <>
                <Volume2 className="w-5 h-5 shrink-0" />
                <span>Bacakan Panduan</span>
              </>
            )}
          </button>
        )}
      </div>

      {/* Penghitung 7 Putaran Tawaf (Focal Anchor) */}
      <section className="rounded-2xl bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 sm:p-5 space-y-4">
        <div className="flex items-start justify-between gap-3">
          <div className="space-y-1">
            <p className="text-sm font-semibold text-[#355346] dark:text-[#A7F3D0]">
              Penghitung Putaran Tawaf
            </p>
            <h2 className={`${titleClass} text-[#0B1F16] dark:text-[#ECFDF5] tabular-nums`}>
              {isAllDone
                ? '7 dari 7 Putaran Selesai'
                : `Putaran ke-${activeRound.roundNumber} dari 7`}
            </h2>
          </div>

          <div className="text-right shrink-0 tabular-nums">
            <p className="text-3xl sm:text-4xl font-extrabold text-[#047857] dark:text-[#34D399]">
              {state.completedRounds}/7
            </p>
            <p className="text-xs text-[#4D6659] dark:text-[#9CC2AE]">
              {state.updatedAtLabel}
            </p>
          </div>
        </div>

        {/* 7-Step Visual Progress Grid */}
        <div
          className="grid grid-cols-7 gap-1.5"
          role="group"
          aria-label="Pilih atau lihat status 7 putaran Tawaf"
        >
          {ELDERLY_TAWAF_ROUNDS.map((round) => {
            const isDone = round.roundNumber <= state.completedRounds;
            const isCurrent = !isAllDone && round.roundNumber === activeRound.roundNumber;
            return (
              <button
                key={round.roundNumber}
                type="button"
                onClick={() => handleJumpRound(round.roundNumber - 1)}
                aria-label={`Putaran ${round.roundNumber}${
                  isDone ? ', sudah selesai' : isCurrent ? ', sedang berjalan' : ''
                }`}
                className={`min-h-[52px] rounded-xl font-extrabold text-lg tabular-nums flex flex-col items-center justify-center border transition-colors cursor-pointer ${
                  isDone
                    ? 'bg-[#047857] text-white border-[#047857]'
                    : isCurrent
                      ? 'bg-[#ECFDF5] dark:bg-[#064E3B] text-[#065F46] dark:text-[#ECFDF5] border-2 border-[#047857] dark:border-[#34D399]'
                      : 'bg-[#F4F8F5] dark:bg-[#07140F] text-[#4D6659] dark:text-[#9CC2AE] border-[#D8E6DD] dark:border-[#1B3B2E]'
                }`}
              >
                {isDone ? <Check className="w-5 h-5" /> : <span>{round.roundNumber}</span>}
              </button>
            );
          })}
        </div>

        {/* Giant Primary Action CTA */}
        {!isAllDone ? (
          <button
            type="button"
            onClick={handleAdvance}
            className="w-full min-h-[64px] px-5 py-3.5 rounded-2xl bg-[#047857] hover:bg-[#065F46] active:scale-[0.99] text-white text-lg sm:text-xl font-extrabold flex items-center justify-center gap-2.5 shadow-sm transition-all cursor-pointer"
          >
            <CheckCircle2 className="w-6 h-6 shrink-0" />
            <span>
              {activeRound.roundNumber < 7
                ? `Selesai Putaran ${activeRound.roundNumber} · Lanjut ke-${activeRound.roundNumber + 1}`
                : 'Selesai Putaran ke-7 (Tawaf Selesai)'}
            </span>
          </button>
        ) : (
          <div className="rounded-2xl bg-[#ECFDF5] dark:bg-[#064E3B]/60 border border-[#A7F3D0] dark:border-[#059669] p-4 space-y-1.5">
            <div className="flex items-center gap-2 text-[#065F46] dark:text-[#A7F3D0]">
              <CheckCircle2 className="w-6 h-6 shrink-0" />
              <p className="text-lg sm:text-xl font-extrabold">
                Alhamdulillah, 7 Putaran Tawaf Selesai
              </p>
            </div>
            <p className={`${bodyClass} text-[#0B1F16] dark:text-[#ECFDF5]`}>
              Silakan menepi ke area yang tenang, lalu lanjutkan langkah penutup di bawah ini.
            </p>
          </div>
        )}

        {/* Secondary Safe Undo & Reset Row */}
        {!confirmReset ? (
          <div className="grid grid-cols-2 gap-2.5">
            <button
              type="button"
              onClick={handleRewind}
              disabled={state.completedRounds === 0}
              className="min-h-[52px] px-4 py-2.5 rounded-xl border border-[#C6DACD] dark:border-[#1E3F31] bg-[#F4F8F5] dark:bg-[#07140F] text-[#0B1F16] dark:text-[#ECFDF5] disabled:opacity-45 text-sm sm:text-base font-bold flex items-center justify-center gap-2 cursor-pointer disabled:cursor-not-allowed"
            >
              <Undo2 className="w-5 h-5 shrink-0" />
              <span>Mundur 1</span>
            </button>
            <button
              type="button"
              onClick={() => setConfirmReset(true)}
              disabled={state.completedRounds === 0 && state.closingDoneIds.length === 0}
              className="min-h-[52px] px-4 py-2.5 rounded-xl border border-[#C6DACD] dark:border-[#1E3F31] bg-[#F4F8F5] dark:bg-[#07140F] text-[#0B1F16] dark:text-[#ECFDF5] disabled:opacity-45 text-sm sm:text-base font-bold flex items-center justify-center gap-2 cursor-pointer disabled:cursor-not-allowed"
            >
              <RotateCcw className="w-5 h-5 shrink-0" />
              <span>Mulai Ulang</span>
            </button>
          </div>
        ) : (
          <div className="rounded-xl bg-[#FFFBEB] dark:bg-[#422006]/70 border border-[#FCD34D] dark:border-[#92400E] p-3.5 space-y-2.5">
            <p className="text-sm sm:text-base font-bold text-[#92400E] dark:text-[#FDE68A]">
              Ulangi hitungan Tawaf kembali ke putaran 1?
            </p>
            <div className="grid grid-cols-2 gap-2.5">
              <button
                type="button"
                onClick={handleReset}
                className="min-h-[48px] px-4 py-2 rounded-xl bg-[#B45309] text-white text-sm sm:text-base font-bold cursor-pointer"
              >
                Ya, Ulangi
              </button>
              <button
                type="button"
                onClick={() => setConfirmReset(false)}
                className="min-h-[48px] px-4 py-2 rounded-xl border border-[#D8E6DD] dark:border-[#1B3B2E] bg-white dark:bg-[#0C1E17] text-[#0B1F16] dark:text-[#ECFDF5] text-sm sm:text-base font-bold cursor-pointer"
              >
                Batal
              </button>
            </div>
          </div>
        )}
      </section>

      {/* Active Round Guide OR Completion Checklist */}
      {isAllDone ? (
        <section className="rounded-2xl bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 sm:p-5 space-y-4">
          <div className="space-y-1">
            <h3 className={`${titleClass} text-[#0B1F16] dark:text-[#ECFDF5]`}>
              Langkah Setelah Selesai Tawaf
            </h3>
            <p className={`${bodyClass} text-[#355346] dark:text-[#B7DFCB]`}>
              Centang setiap langkah di bawah agar tidak ada yang terlewat.
            </p>
          </div>

          <div className="divide-y divide-[#E6EFE9] dark:divide-[#1B3B2E]">
            {ELDERLY_TAWAF_CLOSING_STEPS.map((step, index) => {
              const checked = state.closingDoneIds.includes(step.id);
              return (
                <button
                  key={step.id}
                  type="button"
                  onClick={() => handleToggleClosingStep(step.id)}
                  className="w-full py-3.5 first:pt-1 last:pb-1 text-left flex items-start gap-3.5 cursor-pointer"
                >
                  <span
                    className={`mt-1 w-7 h-7 rounded-lg border-2 flex items-center justify-center shrink-0 transition-colors ${
                      checked
                        ? 'bg-[#047857] border-[#047857] text-white'
                        : 'border-[#047857] dark:border-[#34D399] bg-transparent'
                    }`}
                  >
                    {checked && <Check className="w-4 h-4 stroke-[3]" />}
                  </span>
                  <div className="min-w-0 flex-1 space-y-1">
                    <p
                      className={`${
                        isXLarge ? 'text-lg sm:text-xl' : 'text-base sm:text-lg'
                      } font-bold leading-snug ${
                        checked
                          ? 'line-through text-[#4D6659] dark:text-[#9CC2AE]'
                          : 'text-[#0B1F16] dark:text-[#ECFDF5]'
                      }`}
                    >
                      {index + 1}. {step.title}
                    </p>
                    <p className={`${bodyClass} text-[#355346] dark:text-[#B7DFCB]`}>
                      {step.detail}
                    </p>
                  </div>
                </button>
              );
            })}
          </div>
        </section>
      ) : (
        <section className="rounded-2xl bg-white dark:bg-[#0C1E17] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 sm:p-5 space-y-4">
          <div className="space-y-1">
            <h3 className={`${titleClass} text-[#0B1F16] dark:text-[#ECFDF5]`}>
              {activeRound.title}
            </h3>
            <p className={`${bodyClass} text-[#047857] dark:text-[#6EE7B7] font-semibold`}>
              {activeRound.focusTheme}
            </p>
          </div>

          <div className="pt-3.5 border-t border-[#E6EFE9] dark:border-[#1B3B2E] space-y-1.5">
            <p className={`${subLabelClass} text-[#047857] dark:text-[#6EE7B7]`}>
              1. Tanda Awal Putaran (Lampu Hijau / Hajar Aswad)
            </p>
            <p className={`${bodyClass} text-[#0B1F16] dark:text-[#ECFDF5]`}>
              {activeRound.startCue}
            </p>
          </div>

          <div className="pt-3.5 border-t border-[#E6EFE9] dark:border-[#1B3B2E] space-y-2.5">
            <p className={`${subLabelClass} text-[#047857] dark:text-[#6EE7B7]`}>
              2. Bacaan Dzikir Selama Berjalan
            </p>
            <p className={`${bodyClass} text-[#355346] dark:text-[#B7DFCB]`}>
              {activeRound.duringWalkGuide}
            </p>
            <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#07140F] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-2.5">
              <p
                dir="rtl"
                lang="ar"
                className={`${arabicClass} text-right text-[#0B1F16] dark:text-[#ECFDF5]`}
              >
                {activeRound.recommendedZikirArabic}
              </p>
              <p className={`${bodyClass} font-bold text-[#065F46] dark:text-[#A7F3D0]`}>
                {activeRound.recommendedZikirLatin}
              </p>
              <p className={`${bodyClass} text-[#2D4A3D] dark:text-[#D1FAE5]`}>
                Artinya: &ldquo;{activeRound.recommendedZikirMeaning}&rdquo;
              </p>
            </div>
          </div>

          <div className="pt-3.5 border-t border-[#E6EFE9] dark:border-[#1B3B2E] space-y-2.5">
            <p className={`${subLabelClass} text-[#047857] dark:text-[#6EE7B7]`}>
              3. Doa Menjelang Selesai Putaran (Rukun Yamani ke Hajar Aswad)
            </p>
            <div className="rounded-xl bg-[#F4F8F5] dark:bg-[#07140F] border border-[#D8E6DD] dark:border-[#1B3B2E] p-4 space-y-2.5">
              <p
                dir="rtl"
                lang="ar"
                className={`${arabicClass} text-right text-[#0B1F16] dark:text-[#ECFDF5]`}
              >
                {activeRound.yamaniArabic}
              </p>
              <p className={`${bodyClass} font-bold text-[#065F46] dark:text-[#A7F3D0]`}>
                {activeRound.yamaniLatin}
              </p>
              <p className={`${bodyClass} text-[#2D4A3D] dark:text-[#D1FAE5]`}>
                Artinya: &ldquo;{activeRound.yamaniMeaning}&rdquo;
              </p>
            </div>
          </div>

          <div className="pt-3.5 border-t border-[#E6EFE9] dark:border-[#1B3B2E] space-y-1.5">
            <p className={`${subLabelClass} text-[#B45309] dark:text-[#FCD34D]`}>
              Keringanan &amp; Kenyamanan Lansia
            </p>
            <p className={`${bodyClass} text-[#0B1F16] dark:text-[#ECFDF5]`}>
              {activeRound.elderlyTip}
            </p>
          </div>
        </section>
      )}

      {/* Simple Orientation Reminder + Optional Mutawwif AI Help */}
      <div className="rounded-2xl bg-[#ECFDF5] dark:bg-[#064E3B]/45 border border-[#A7F3D0] dark:border-[#059669] p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div className="space-y-1">
          <div className="flex items-center gap-2 text-[#065F46] dark:text-[#A7F3D0]">
            <RotateCw className="w-4 h-4 shrink-0" />
            <p className="text-sm font-bold">
              Arah Tawaf: Berlawanan Arah Jarum Jam
            </p>
          </div>
          <p className="text-sm text-[#2D4A3D] dark:text-[#D1FAE5] leading-relaxed">
            Pastikan posisi Ka&apos;bah selalu di sebelah bahu kiri Anda dari putaran ke-1 sampai ke-7.
          </p>
        </div>

        {onOpenAssistant && (
          <button
            type="button"
            onClick={() =>
              onOpenAssistant(
                'Saya sedang mendampingi jamaah lansia saat Tawaf. Jelaskan dengan bahasa sederhana keringanan Tawaf dengan kursi roda, cara bila lupa hitungan putaran, atau bila batal wudhu.'
              )
            }
            className="min-h-[48px] px-4 py-2.5 rounded-xl bg-[#047857] hover:bg-[#065F46] text-white text-sm font-bold shrink-0 cursor-pointer whitespace-nowrap"
          >
            Tanya Mutawwif AI
          </button>
        )}
      </div>
    </div>
  );
}
