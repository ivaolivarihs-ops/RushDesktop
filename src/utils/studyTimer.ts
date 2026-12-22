import type { AndroidAppSettingEntry, AppSettings } from '../types/rush';
import { DEFAULT_SCHEDULING_SETTINGS, type SchedulingSettings } from './fsrsScheduler';

/**
 * Port of Android `StudyTimerConfig.kt`:
 * Independent timers for Flashcards (15s default) and Multiple Choice (40s default)
 * using identical `app_settings` keys so Android & Windows sync cleanly.
 */
export const TIMER_KEYS = {
  flashcardEnabled: 'timer_flashcard_enabled',
  flashcardSeconds: 'timer_flashcard_seconds',
  mcqEnabled: 'timer_mcq_enabled',
  mcqSeconds: 'timer_mcq_seconds',
} as const;

export const TIMER_BOUNDS = {
  minSec: 1,
  maxSec: 600,
  flashcardDefaultEnabled: true,
  flashcardDefaultSec: 15,
  flashcardPresets: [5, 10, 15, 20, 30, 45, 60, 90, 120] as const,
  mcqDefaultEnabled: true,
  mcqDefaultSec: 40,
  mcqPresets: [10, 15, 20, 30, 40, 60, 90, 120, 180] as const,
} as const;

export const BUBBLE_POP_SOUND_URL = './assets/aistudio/BUBBLE_POP_SOUND_EFFECT_-_FREE_d548d5dc.mp3';

export interface StudyTimerPreferences {
  flashcard: { enabled: boolean; durationSec: number };
  multipleChoice: { enabled: boolean; durationSec: number };
  soundEnabled: boolean;
}

export function clampTimerSeconds(seconds: number, fallback: number): number {
  if (!Number.isFinite(seconds)) return fallback;
  return Math.min(TIMER_BOUNDS.maxSec, Math.max(TIMER_BOUNDS.minSec, Math.round(seconds)));
}

export function formatTimerLabel(seconds: number): string {
  const safe = Math.max(0, Math.round(seconds));
  if (safe < 60) return `${safe}s`;
  const m = Math.floor(safe / 60);
  const rem = safe % 60;
  return rem === 0 ? `${m}m` : `${m}m ${rem}s`;
}

export function formatClockMMSS(seconds: number): string {
  const safe = Math.max(0, Math.floor(seconds));
  const m = Math.floor(safe / 60);
  const s = safe % 60;
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
}

export function resolveStudyTimerPreferences(
  settings: AppSettings,
  androidSettings?: readonly AndroidAppSettingEntry[],
): StudyTimerPreferences {
  const map = new Map<string, string>();
  for (const entry of androidSettings ?? []) {
    if (entry?.key) map.set(entry.key, String(entry.value ?? ''));
  }

  const parseBool = (raw: string | undefined, fallback: boolean) => {
    const t = raw?.trim().toLowerCase();
    if (t === 'true') return true;
    if (t === 'false') return false;
    return fallback;
  };
  const parseSec = (raw: string | undefined, fallback: number) => {
    const n = Number(raw?.trim());
    return Number.isFinite(n) && n >= TIMER_BOUNDS.minSec && n <= TIMER_BOUNDS.maxSec
      ? Math.round(n)
      : fallback;
  };

  return {
    flashcard: {
      enabled:
        settings.timerFlashcardEnabled ??
        parseBool(map.get(TIMER_KEYS.flashcardEnabled), TIMER_BOUNDS.flashcardDefaultEnabled),
      durationSec:
        settings.timerFlashcardSeconds != null
          ? clampTimerSeconds(settings.timerFlashcardSeconds, TIMER_BOUNDS.flashcardDefaultSec)
          : parseSec(map.get(TIMER_KEYS.flashcardSeconds), TIMER_BOUNDS.flashcardDefaultSec),
    },
    multipleChoice: {
      enabled:
        settings.timerMcqEnabled ??
        parseBool(map.get(TIMER_KEYS.mcqEnabled), TIMER_BOUNDS.mcqDefaultEnabled),
      durationSec:
        settings.timerMcqSeconds != null
          ? clampTimerSeconds(settings.timerMcqSeconds, TIMER_BOUNDS.mcqDefaultSec)
          : parseSec(map.get(TIMER_KEYS.mcqSeconds), TIMER_BOUNDS.mcqDefaultSec),
    },
    soundEnabled: settings.timerSoundEnabled ?? true,
  };
}

export function upsertTimerAndroidSettings(
  existing: readonly AndroidAppSettingEntry[] | undefined,
  prefs: StudyTimerPreferences,
): AndroidAppSettingEntry[] {
  const map = new Map<string, string>();
  for (const entry of existing ?? []) {
    if (entry?.key) map.set(entry.key, entry.value);
  }
  map.set(TIMER_KEYS.flashcardEnabled, String(prefs.flashcard.enabled));
  map.set(TIMER_KEYS.flashcardSeconds, String(clampTimerSeconds(prefs.flashcard.durationSec, TIMER_BOUNDS.flashcardDefaultSec)));
  map.set(TIMER_KEYS.mcqEnabled, String(prefs.multipleChoice.enabled));
  map.set(TIMER_KEYS.mcqSeconds, String(clampTimerSeconds(prefs.multipleChoice.durationSec, TIMER_BOUNDS.mcqDefaultSec)));
  return [...map.entries()].map(([key, value]) => ({ key, value }));
}

export function resolveSchedulingSettings(settings: AppSettings): SchedulingSettings {
  return {
    ...DEFAULT_SCHEDULING_SETTINGS,
    desiredRetention:
      typeof settings.desiredRetention === 'number'
        ? Math.min(0.95, Math.max(0.75, settings.desiredRetention))
        : DEFAULT_SCHEDULING_SETTINGS.desiredRetention,
    learningStepsMinutes:
      Array.isArray(settings.learningStepsMinutes) && settings.learningStepsMinutes.length > 0
        ? settings.learningStepsMinutes
        : DEFAULT_SCHEDULING_SETTINGS.learningStepsMinutes,
    relearningStepsMinutes:
      Array.isArray(settings.relearningStepsMinutes) && settings.relearningStepsMinutes.length > 0
        ? settings.relearningStepsMinutes
        : DEFAULT_SCHEDULING_SETTINGS.relearningStepsMinutes,
    maxIntervalDays:
      typeof settings.maxIntervalDays === 'number' && settings.maxIntervalDays >= 1
        ? Math.round(settings.maxIntervalDays)
        : DEFAULT_SCHEDULING_SETTINGS.maxIntervalDays,
    reviewOrder: settings.reviewOrder ?? DEFAULT_SCHEDULING_SETTINGS.reviewOrder,
  };
}

let cachedPopAudio: HTMLAudioElement | null = null;

/**
 * Plays the bundled RUSH Android bubble-pop sound effect when a study or diagnostic
 * timer expires, falling back to a quiet Web Audio tone if media playback is blocked.
 */
export function playTimerPopSound(enabled = true): void {
  if (!enabled || typeof window === 'undefined') return;
  try {
    if (!cachedPopAudio) {
      cachedPopAudio = new Audio(BUBBLE_POP_SOUND_URL);
      cachedPopAudio.volume = 0.7;
    }
    cachedPopAudio.currentTime = 0;
    const playPromise = cachedPopAudio.play();
    if (playPromise && typeof playPromise.catch === 'function') {
      playPromise.catch(() => {
        playFallbackTone();
      });
    }
  } catch {
    playFallbackTone();
  }
}

function playFallbackTone(): void {
  try {
    const AudioCtx = window.AudioContext || (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
    if (!AudioCtx) return;
    const ctx = new AudioCtx();
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = 'sine';
    osc.frequency.setValueAtTime(520, ctx.currentTime);
    osc.frequency.exponentialRampToValueAtTime(220, ctx.currentTime + 0.14);
    gain.gain.setValueAtTime(0.18, ctx.currentTime);
    gain.gain.exponentialRampToValueAtTime(0.001, ctx.currentTime + 0.16);
    osc.connect(gain);
    gain.connect(ctx.destination);
    osc.start();
    osc.stop(ctx.currentTime + 0.17);
  } catch {
    // Silent fallback when audio hardware is unavailable
  }
}
