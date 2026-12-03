import { signal } from '@preact/signals';

export type ThemeMode = 'system' | 'light' | 'dark';
export type ThemeName = 'rose' | 'violet' | 'blue' | 'green' | 'amber' | 'mono';

export interface ThemeOption {
  id: ThemeName;
  label: string;
  lightSwatch: string;
  darkSwatch: string;
}

export const THEMES: ThemeOption[] = [
  { id: 'rose', label: 'Rose', lightSwatch: '#E11D48', darkSwatch: '#F43F5E' },
  { id: 'violet', label: 'Violet', lightSwatch: '#6D28D9', darkSwatch: '#7C5CFF' },
  { id: 'blue', label: 'Blue', lightSwatch: '#2563EB', darkSwatch: '#3B82F6' },
  { id: 'green', label: 'Green', lightSwatch: '#059669', darkSwatch: '#10B981' },
  { id: 'amber', label: 'Amber', lightSwatch: '#D97706', darkSwatch: '#F59E0B' },
  { id: 'mono', label: 'Mono', lightSwatch: '#18181B', darkSwatch: '#E4E4E7' },
];

const MODE_KEY = 'jamwave_theme';
const NAME_KEY = 'jamwave_theme_name';

function loadMode(): ThemeMode {
  if (typeof window === 'undefined') return 'system';
  try {
    const raw = localStorage.getItem(MODE_KEY);
    if (raw === 'system' || raw === 'light' || raw === 'dark') return raw;
  } catch { /* ignore */ }
  return 'system';
}

function loadName(): ThemeName {
  if (typeof window === 'undefined') return 'rose';
  try {
    const raw = localStorage.getItem(NAME_KEY);
    if (THEMES.some((t) => t.id === raw)) return raw as ThemeName;
  } catch { /* ignore */ }
  return 'rose';
}

export function resolveDark(mode: ThemeMode): boolean {
  if (mode === 'dark') return true;
  if (mode === 'light') return false;
  return typeof window !== 'undefined' && !!window.matchMedia?.('(prefers-color-scheme: dark)').matches;
}

export const themeMode = signal<ThemeMode>(loadMode());
export const themeName = signal<ThemeName>(loadName());

function syncDom(): void {
  if (typeof document === 'undefined') return;
  const dark = resolveDark(themeMode.value);
  document.documentElement.dataset.theme = dark ? 'dark' : 'light';
  document.documentElement.dataset.palette = themeName.value;
  const meta = document.querySelector('meta[name="theme-color"]');
  if (meta) meta.setAttribute('content', dark ? '#111113' : '#FAF8F5');
}

export function setThemeMode(mode: ThemeMode): void {
  themeMode.value = mode;
  try { localStorage.setItem(MODE_KEY, mode); } catch { /* ignore */ }
  syncDom();
}

export function setThemeName(name: ThemeName): void {
  themeName.value = name;
  try { localStorage.setItem(NAME_KEY, name); } catch { /* ignore */ }
  syncDom();
}

if (typeof window !== 'undefined') {
  syncDom();
  window.matchMedia?.('(prefers-color-scheme: dark)')?.addEventListener?.('change', () => {
    if (themeMode.value === 'system') syncDom();
  });
}
