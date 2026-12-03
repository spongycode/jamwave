import { signal } from '@preact/signals';

export type ThemeMode = 'light' | 'dark';

const STORAGE_KEY = 'jamwave_theme';

function detectInitialTheme(): ThemeMode {
  if (typeof window === 'undefined') return 'dark';
  try {
    const saved = localStorage.getItem(STORAGE_KEY);
    if (saved === 'light' || saved === 'dark') return saved;
  } catch { /* ignore storage errors */ }
  return window.matchMedia?.('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
}

export const theme = signal<ThemeMode>(detectInitialTheme());

export function applyTheme(next: ThemeMode): void {
  theme.value = next;
  if (typeof document === 'undefined') return;
  document.documentElement.dataset.theme = next;
  const meta = document.querySelector('meta[name="theme-color"]');
  if (meta) meta.setAttribute('content', next === 'dark' ? '#111113' : '#FAF8F5');
  try { localStorage.setItem(STORAGE_KEY, next); } catch { /* ignore */ }
}

export function toggleTheme(): void {
  applyTheme(theme.value === 'dark' ? 'light' : 'dark');
}
