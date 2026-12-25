/** Aspetto scelto su questo dispositivo: tema, nero OLED, importi nascosti. */
export type ThemeMode = 'dark' | 'light' | 'system'
export type Look = { mode: ThemeMode; oled: boolean }

const KEY = 'finanze-personali-look'

export function readLook(): Look {
  try {
    const saved = JSON.parse(localStorage.getItem(KEY) ?? '{}') as Partial<Look>
    return { mode: saved.mode === 'light' || saved.mode === 'system' ? saved.mode : 'dark', oled: saved.oled === true }
  } catch {
    return { mode: 'dark', oled: false }
  }
}
export const saveLook = (look: Look) => localStorage.setItem(KEY, JSON.stringify(look))

const channels = (hex: string) => [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255)
const luminance = (hex: string) =>
  channels(hex)
    .map(c => (c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4))
    .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i], 0)
export const contrast = (a: string, b: string) => {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x)
  return (hi + 0.05) / (lo + 0.05)
}
/** Il colore scelto, scurito o schiarito quanto basta per leggerlo sullo sfondo (come su Android). */
export function readableAccent(hex: string, background: string, dark: boolean): string {
  let out = hex
  for (let i = 0; i < 20 && contrast(out, background) < 4.5; i++)
    out = '#' + channels(out).map(c => Math.round((c + ((dark ? 1 : 0) - c) * 0.1) * 255).toString(16).padStart(2, '0')).join('')
  return out
}
