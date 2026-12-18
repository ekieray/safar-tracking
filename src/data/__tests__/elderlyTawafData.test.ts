import { describe, expect, it } from 'vitest';
import {
  advanceElderlyTawafRound,
  buildElderlyTawafSpeechText,
  createInitialElderlyTawafState,
  ELDERLY_TAWAF_CLOSING_STEPS,
  ELDERLY_TAWAF_ROUNDS,
  resetElderlyTawafState,
  rewindElderlyTawafRound,
  toggleElderlyTawafClosingStep,
  type ElderlyTawafState,
} from '../elderlyTawafData';

describe('elderlyTawafData', () => {
  it('defines all 7 Tawaf rounds and closing steps', () => {
    expect(ELDERLY_TAWAF_ROUNDS).toHaveLength(7);
    expect(ELDERLY_TAWAF_ROUNDS.map((r) => r.roundNumber)).toEqual([1, 2, 3, 4, 5, 6, 7]);
    expect(ELDERLY_TAWAF_CLOSING_STEPS.length).toBeGreaterThanOrEqual(3);
  });

  it('advances rounds cleanly up to 7 and does not overflow past 7', () => {
    let state = createInitialElderlyTawafState();
    expect(state.completedRounds).toBe(0);

    for (let i = 1; i <= 9; i++) {
      state = advanceElderlyTawafRound(state, `08:0${i}`);
    }
    expect(state.completedRounds).toBe(7);
    expect(state.updatedAtLabel).toBe('08:09');
  });

  it('rewinds rounds safely down to 0 without going negative', () => {
    let state = createInitialElderlyTawafState();
    state = advanceElderlyTawafRound(state, '08:10');
    state = advanceElderlyTawafRound(state, '08:15');
    expect(state.completedRounds).toBe(2);

    state = rewindElderlyTawafRound(state, '08:16');
    expect(state.completedRounds).toBe(1);

    state = rewindElderlyTawafRound(state, '08:17');
    state = rewindElderlyTawafRound(state, '08:18');
    expect(state.completedRounds).toBe(0);
  });

  it('toggles closing checklist items and preserves textSize on reset', () => {
    let state: ElderlyTawafState = {
      ...createInitialElderlyTawafState(),
      completedRounds: 7,
      textSize: 'xlarge',
    };
    state = toggleElderlyTawafClosingStep(state, 'sunnah-pray');
    expect(state.closingDoneIds).toEqual(['sunnah-pray']);

    state = toggleElderlyTawafClosingStep(state, 'sunnah-pray');
    expect(state.closingDoneIds).toEqual([]);

    const reset = resetElderlyTawafState(state.textSize);
    expect(reset.completedRounds).toBe(0);
    expect(reset.closingDoneIds).toEqual([]);
    expect(reset.textSize).toBe('xlarge');
  });

  it('builds readable Indonesian speech guidance for active and completed rounds', () => {
    const activeText = buildElderlyTawafSpeechText(2, ELDERLY_TAWAF_ROUNDS[2]);
    expect(activeText).toContain('Putaran ke-3 dari 7');
    expect(activeText).toContain('Lampu Hijau');

    const doneText = buildElderlyTawafSpeechText(7, ELDERLY_TAWAF_ROUNDS[6]);
    expect(doneText).toContain('tujuh putaran Tawaf telah selesai');
  });
});
