/** Conti sulle date "AAAA-MM-GG", senza fusi orari. */
const utc = (s: string) => { const [y, m, d] = s.split('-').map(Number); return Date.UTC(y, m - 1, d) }
export const addDays = (date: string, days: number) => new Date(utc(date) + days * 86_400_000).toISOString().slice(0, 10)
/** Giorni da `from` a `to` (negativo se `to` è prima). */
export const daysBetween = (from: string, to: string) => Math.round((utc(to) - utc(from)) / 86_400_000)
