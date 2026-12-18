export type ElderlyTawafTextSize = 'large' | 'xlarge';

export interface ElderlyTawafRoundGuide {
  roundNumber: number;
  title: string;
  focusTheme: string;
  startCue: string;
  duringWalkGuide: string;
  recommendedZikirArabic: string;
  recommendedZikirLatin: string;
  recommendedZikirMeaning: string;
  yamaniArabic: string;
  yamaniLatin: string;
  yamaniMeaning: string;
  elderlyTip: string;
}

export interface ElderlyTawafClosingStep {
  id: string;
  title: string;
  detail: string;
}

export interface ElderlyTawafState {
  completedRounds: number;
  textSize: ElderlyTawafTextSize;
  closingDoneIds: string[];
  updatedAtLabel: string;
}

export const ELDERLY_TAWAF_STORAGE_KEY = 'safar_tawaf_lansia_v1';

const YAMANI_ARABIC =
  'رَبَّنَا آتِنَا فِي الدُّنْيَا حَسَنَةً وَفِي الْآخِرَةِ حَسَنَةً وَقِنَا عَذَابَ النَّارِ';
const YAMANI_LATIN =
  "Rabbanā ātinā fid-dunyā ḥasanatan wa fil-ākhirati ḥasanatan wa qinā 'adzāban-nār.";
const YAMANI_MEANING =
  'Ya Tuhan kami, berilah kami kebaikan di dunia dan kebaikan di akhirat, serta lindungilah kami dari siksa api neraka.';

export const ELDERLY_TAWAF_ROUNDS: ElderlyTawafRoundGuide[] = [
  {
    roundNumber: 1,
    title: 'Putaran 1 · Niat & Awal Langkah',
    focusTheme: 'Memulai dengan tenang, Ka’bah berada di sebelah kiri bahu',
    startCue:
      'Berdiri sejajar Lampu Hijau (garis Hajar Aswad). Angkat tangan kanan ke arah Ka’bah lalu ucapkan: Bismillāhi wallāhu akbar.',
    duringWalkGuide:
      'Berjalanlah perlahan mengikuti arus jamaah. Tidak perlu memaksakan diri mendekat ke Ka’bah dan tidak ada doa wajib yang harus dihafal.',
    recommendedZikirArabic: 'بِسْمِ اللَّهِ وَاللَّهُ أَكْبَرُ · سُبْحَانَ اللَّهِ وَالْحَمْدُ لِلَّهِ',
    recommendedZikirLatin: 'Bismillāhi wallāhu akbar · Subḥānallāhi wal-ḥamdulillāh.',
    recommendedZikirMeaning:
      'Dengan menyebut nama Allah, Allah Maha Besar. Mahasuci Allah dan segala puji bagi Allah.',
    yamaniArabic: YAMANI_ARABIC,
    yamaniLatin: YAMANI_LATIN,
    yamaniMeaning: YAMANI_MEANING,
    elderlyTip:
      'Perhatikan Lampu Hijau di dinding Masjidil Haram sebagai tanda garis awal dan akhir setiap putaran agar tidak bingung.',
  },
  {
    roundNumber: 2,
    title: 'Putaran 2 · Syukur & Kesehatan',
    focusTheme: 'Memohon kekuatan fisik, kesehatan, dan kelancaran ibadah',
    startCue:
      'Saat melewati kembali garis Lampu Hijau (Hajar Aswad), lambaikan tangan kanan dan ucapkan: Bismillāhi wallāhu akbar.',
    duringWalkGuide:
      'Jika napas mulai terasa berat, pelankan langkah atau menepi sejenak untuk minum dan duduk. Tawaf tetap sah dan dapat langsung dilanjutkan.',
    recommendedZikirArabic:
      'لَا إِلَهَ إِلَّا اللَّهُ وَحْدَهُ لَا شَرِيكَ لَهُ، لَهُ الْمُلْكُ وَلَهُ الْحَمْدُ وَهُوَ عَلَى كُلِّ شَيْءٍ قَدِيرٌ',
    recommendedZikirLatin:
      "Lā ilāha illallāhu waḥdahu lā syarīka lah, lahul-mulku wa lahul-ḥamdu wa huwa 'alā kulli syai'in qadīr.",
    recommendedZikirMeaning:
      'Tiada Tuhan selain Allah Yang Maha Esa, milik-Nya segala kerajaan dan pujian, dan Dia Mahakuasa atas segala sesuatu.',
    yamaniArabic: YAMANI_ARABIC,
    yamaniLatin: YAMANI_LATIN,
    yamaniMeaning: YAMANI_MEANING,
    elderlyTip:
      'Boleh melaksanakan Tawaf menggunakan kursi roda atau skuter listrik di lantai atas agar lebih aman dari kepadatan.',
  },
  {
    roundNumber: 3,
    title: 'Putaran 3 · Doa untuk Keluarga',
    focusTheme: 'Mendoakan pasangan, anak, cucu, dan keluarga di tanah air',
    startCue:
      'Sejajar Lampu Hijau (Hajar Aswad): menghadap sebentar dengan isyarat tangan kanan lalu ucapkan: Bismillāhi wallāhu akbar.',
    duringWalkGuide:
      'Anda bebas berdoa dalam bahasa Indonesia dengan suara lirih, mendoakan keluarga agar diberi kesehatan, ketenangan, dan keberkahan.',
    recommendedZikirArabic: 'رَبِّ اغْفِرْ لِي وَلِوَالِدَيَّ وَارْحَمْهُمَا كَمَا رَبَّيَانِي صَغِيرًا',
    recommendedZikirLatin:
      'Rabbighfir lī wa liwālidayya warḥamhumā kamā rabbayānī ṣaghīrā.',
    recommendedZikirMeaning:
      'Ya Tuhanku, ampunilah aku dan kedua orang tuaku, serta sayangilah mereka sebagaimana mereka menyayangiku di waktu kecil.',
    yamaniArabic: YAMANI_ARABIC,
    yamaniLatin: YAMANI_LATIN,
    yamaniMeaning: YAMANI_MEANING,
    elderlyTip:
      'Jika ragu atau lupa apakah sudah putaran ke-3 atau ke-4, ambil hitungan yang paling sedikit (ke-3) lalu lanjutkan dengan tenang.',
  },
  {
    roundNumber: 4,
    title: 'Putaran 4 · Ketenangan Hati',
    focusTheme: 'Sudah melewati setengah perjalanan Tawaf — tetap jaga ritme',
    startCue:
      'Di garis Lampu Hijau (Hajar Aswad): isyaratkan tangan kanan dan ucapkan: Bismillāhi wallāhu akbar.',
    duringWalkGuide:
      'Perbanyak istighfar ringan sepanjang berjalan. Apabila memakai pendamping atau kursi roda, tetap pastikan Ka’bah di sisi kiri.',
    recommendedZikirArabic: 'أَسْتَغْفِرُ اللَّهَ الْعَظِيمَ وَأَتُوبُ إِلَيْهِ',
    recommendedZikirLatin: "Astaghfirullāhal-'aẓīma wa atūbu ilaih.",
    recommendedZikirMeaning: 'Aku memohon ampun kepada Allah Yang Maha Agung dan bertaubat kepada-Nya.',
    yamaniArabic: YAMANI_ARABIC,
    yamaniLatin: YAMANI_LATIN,
    yamaniMeaning: YAMANI_MEANING,
    elderlyTip:
      'Setengah putaran telah selesai. Jika batal wudhu, segera berwudhu kembali (atau bersuci) dan lanjutkan dari putaran yang tertinggal.',
  },
  {
    roundNumber: 5,
    title: 'Putaran 5 · Memohon Keberkahan Usia',
    focusTheme: 'Memohon umur yang berkah, husnul khatimah, dan kemudahan urusan',
    startCue:
      'Sejajar Lampu Hijau: lambaikan tangan kanan tanpa mendorong jamaah lain, ucapkan: Bismillāhi wallāhu akbar.',
    duringWalkGuide:
      'Bacalah shalawat dan doa sederhana memohon ketenangan batin serta keselamatan dunia dan akhirat.',
    recommendedZikirArabic: 'اللَّهُمَّ صَلِّ عَلَى سَيِّدِنَا مُحَمَّدٍ وَعَلَى آلِ سَيِّدِنَا مُحَمَّدٍ',
    recommendedZikirLatin: "Allāhumma ṣalli 'alā sayyidinā Muḥammadin wa 'alā āli sayyidinā Muḥammad.",
    recommendedZikirMeaning:
      'Ya Allah, limpahkanlah rahmat kepada Nabi Muhammad beserta keluarga beliau.',
    yamaniArabic: YAMANI_ARABIC,
    yamaniLatin: YAMANI_LATIN,
    yamaniMeaning: YAMANI_MEANING,
    elderlyTip:
      'Minum seteguk air apabila tenggorokan kering dan selalu jaga kontak pandang dengan pendamping atau ketua rombongan.',
  },
  {
    roundNumber: 6,
    title: 'Putaran 6 · Satu Langkah Menuju Selesai',
    focusTheme: 'Menjaga kekhusyukan menjelang putaran terakhir',
    startCue:
      'Garis Lampu Hijau (Hajar Aswad): isyarat tangan kanan ke Ka’bah dan ucapkan: Bismillāhi wallāhu akbar.',
    duringWalkGuide:
      'Tinggal satu putaran lagi setelah ini. Ucapkan tasbih dan syukur karena Allah memudahkan langkah Anda hingga putaran ke-6.',
    recommendedZikirArabic: 'سُبْحَانَ اللَّهِ وَبِحَمْدِهِ، سُبْحَانَ اللَّهِ الْعَظِيمِ',
    recommendedZikirLatin: "Subḥānallāhi wa biḥamdih, subḥānallāhil-'aẓīm.",
    recommendedZikirMeaning:
      'Mahasuci Allah dengan segala puji bagi-Nya, Mahasuci Allah Yang Maha Agung.',
    yamaniArabic: YAMANI_ARABIC,
    yamaniLatin: YAMANI_LATIN,
    yamaniMeaning: YAMANI_MEANING,
    elderlyTip:
      'Jangan tergesa-gesa di akhir putaran. Pilih jalur luar yang lebih lengang bila area dekat Ka’bah terasa padat.',
  },
  {
    roundNumber: 7,
    title: 'Putaran 7 · Putaran Penutup',
    focusTheme: 'Menyempurnakan 7 putaran penuh hingga sejajar Lampu Hijau / Hajar Aswad',
    startCue:
      'Lambaikan tangan kanan di awal putaran ke-7: Bismillāhi wallāhu akbar, lalu berjalan hingga kembali lagi ke garis Lampu Hijau.',
    duringWalkGuide:
      'Sampaikan doa terbaik Anda untuk keselamatan, diterimanya ibadah umroh/haji, dan kemabruran hingga kembali tiba di Lampu Hijau.',
    recommendedZikirArabic:
      'اللَّهُمَّ إِنِّي أَسْأَلُكَ الْعَفْوَ وَالْعَافِيَةَ فِي الدُّنْيَا وَالْآخِرَةِ',
    recommendedZikirLatin:
      "Allāhumma innī as'alukal-'afwa wal-'āfiyata fid-dunyā wal-ākhirah.",
    recommendedZikirMeaning:
      'Ya Allah, sesungguhnya aku memohon kepada-Mu ampunan dan keselamatan (kesehatan lahir batin) di dunia dan akhirat.',
    yamaniArabic: YAMANI_ARABIC,
    yamaniLatin: YAMANI_LATIN,
    yamaniMeaning: YAMANI_MEANING,
    elderlyTip:
      'Begitu tiba di garis Lampu Hijau pada akhir putaran ke-7, ketuk tombol Selesai Putaran ke-7 lalu menepi ke tempat yang nyaman.',
  },
];

export const ELDERLY_TAWAF_CLOSING_STEPS: ElderlyTawafClosingStep[] = [
  {
    id: 'close-shoulder',
    title: 'Tutup Kembali Bahu Kanan (Bagi Pria Berihram)',
    detail: 'Setelah 7 putaran selesai, rapikan kembali kain ihram menutup kedua bahu sebelum shalat sunnah.',
  },
  {
    id: 'sunnah-pray',
    title: 'Shalat Sunnah Tawaf 2 Rakaat',
    detail: 'Dikerjakan di tempat yang tenang dan aman (boleh agak jauh di belakang Maqam Ibrahim agar tidak berdesakan).',
  },
  {
    id: 'drink-zamzam',
    title: 'Minum Air Zamzam & Berdoa',
    detail: 'Cari dispenser Air Zamzam terdekat, duduk sejenak, dan baca: Allāhumma innī as’aluka ‘ilman nāfi’an wa rizqan wāsi’an wa syifā’an min kulli dā’. ',
  },
  {
    id: 'prepare-sai',
    title: 'Istirahat Sebelum Menuju Bukit Safa (Sa’i)',
    detail: 'Pastikan kondisi kaki dan napas sudah nyaman sebelum melanjutkan ibadah Sa’i (boleh menggunakan kursi roda).',
  },
];

export function createInitialElderlyTawafState(): ElderlyTawafState {
  return {
    completedRounds: 0,
    textSize: 'large',
    closingDoneIds: [],
    updatedAtLabel: 'Belum dimulai',
  };
}

export function loadElderlyTawafState(): ElderlyTawafState {
  if (typeof window === 'undefined') return createInitialElderlyTawafState();
  try {
    const raw = window.localStorage.getItem(ELDERLY_TAWAF_STORAGE_KEY);
    if (!raw) return createInitialElderlyTawafState();
    const parsed = JSON.parse(raw) as Partial<ElderlyTawafState>;
    const completedRounds =
      typeof parsed.completedRounds === 'number' && Number.isFinite(parsed.completedRounds)
        ? Math.max(0, Math.min(7, Math.round(parsed.completedRounds)))
        : 0;
    const textSize: ElderlyTawafTextSize =
      parsed.textSize === 'xlarge' ? 'xlarge' : 'large';
    const closingDoneIds = Array.isArray(parsed.closingDoneIds)
      ? parsed.closingDoneIds.filter((id): id is string => typeof id === 'string')
      : [];
    const updatedAtLabel =
      typeof parsed.updatedAtLabel === 'string' && parsed.updatedAtLabel.trim()
        ? parsed.updatedAtLabel.trim()
        : 'Tersimpan';
    return {
      completedRounds,
      textSize,
      closingDoneIds,
      updatedAtLabel,
    };
  } catch {
    return createInitialElderlyTawafState();
  }
}

export function saveElderlyTawafState(state: ElderlyTawafState): void {
  if (typeof window === 'undefined') return;
  try {
    window.localStorage.setItem(ELDERLY_TAWAF_STORAGE_KEY, JSON.stringify(state));
  } catch {
    // Ignore storage quota / privacy restrictions
  }
}

export function advanceElderlyTawafRound(
  state: ElderlyTawafState,
  updatedAtLabel: string
): ElderlyTawafState {
  const nextCompleted = Math.min(7, Math.max(0, state.completedRounds) + 1);
  return {
    ...state,
    completedRounds: nextCompleted,
    updatedAtLabel,
  };
}

export function rewindElderlyTawafRound(
  state: ElderlyTawafState,
  updatedAtLabel: string
): ElderlyTawafState {
  const nextCompleted = Math.max(0, Math.min(7, state.completedRounds) - 1);
  return {
    ...state,
    completedRounds: nextCompleted,
    updatedAtLabel,
  };
}

export function toggleElderlyTawafClosingStep(
  state: ElderlyTawafState,
  stepId: string
): ElderlyTawafState {
  const exists = state.closingDoneIds.includes(stepId);
  return {
    ...state,
    closingDoneIds: exists
      ? state.closingDoneIds.filter((id) => id !== stepId)
      : [...state.closingDoneIds, stepId],
  };
}

export function resetElderlyTawafState(
  prevTextSize: ElderlyTawafTextSize = 'large'
): ElderlyTawafState {
  return {
    completedRounds: 0,
    textSize: prevTextSize,
    closingDoneIds: [],
    updatedAtLabel: 'Diulang dari awal',
  };
}

export function buildElderlyTawafSpeechText(
  completedRounds: number,
  activeGuide: ElderlyTawafRoundGuide
): string {
  if (completedRounds >= 7) {
    return 'Alhamdulillah, tujuh putaran Tawaf telah selesai. Silakan rapikan ihram, kerjakan shalat sunnah Tawaf dua rakaat di tempat yang aman, lalu minum air Zamzam sambil berdoa.';
  }
  return `Putaran ke-${activeGuide.roundNumber} dari 7. ${activeGuide.focusTheme}. ${activeGuide.startCue}. ${activeGuide.duringWalkGuide}`;
}
