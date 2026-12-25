export type Currency = 'EUR' | 'USD'

export type CurrencyRate = {
  date: string
  eurToUsd: number
}

const rateStorageKey = 'finanze-personali-fx-eur-usd-v1'
const maxRateAgeMs = 24 * 60 * 60 * 1000

export function readCachedRate(): CurrencyRate | null {
  try {
    const raw = localStorage.getItem(rateStorageKey)
    if (!raw) return null
    const cached = JSON.parse(raw) as { savedAt: number; rate: CurrencyRate }
    if (!cached.rate || !Number.isFinite(cached.rate.eurToUsd) || cached.rate.eurToUsd <= 0) return null
    if (Date.now() - cached.savedAt > maxRateAgeMs) return null
    return cached.rate
  } catch {
    return null
  }
}

export async function fetchLatestRate(): Promise<CurrencyRate> {
  const response = await fetch('https://api.frankfurter.dev/v2/rates?base=EUR&quotes=USD', {
    headers: { Accept: 'application/json' },
    cache: 'no-store'
  })
  if (!response.ok) throw new Error('Il cambio non è disponibile al momento.')
  const rows = await response.json() as Array<{ date?: string; base?: string; quote?: string; rate?: number }>
  const row = rows.find(item => item.base === 'EUR' && item.quote === 'USD')
  if (!row || !row.date || !Number.isFinite(row.rate) || Number(row.rate) <= 0) {
    throw new Error('La risposta del servizio cambi non è valida.')
  }
  const rate = { date: row.date, eurToUsd: Number(row.rate) }
  try { localStorage.setItem(rateStorageKey, JSON.stringify({ savedAt: Date.now(), rate })) } catch { /* cache is optional */ }
  return rate
}

export function convertCurrency(amount: number, from: Currency, to: Currency, eurToUsd: number | null): number | null {
  if (from === to) return amount
  if (!eurToUsd || !Number.isFinite(eurToUsd) || eurToUsd <= 0) return null
  return from === 'EUR' ? amount * eurToUsd : amount / eurToUsd
}

/** Importi coperti da puntini (Impostazioni → Aspetto, o l'occhio in alto). */
let hidden = false
export const hideAmounts = (value: boolean) => {
  hidden = value
}
/** Come formatCurrency, ma coperto se l'utente ha scelto di nascondere le cifre: da usare sullo schermo. */
export const displayCurrency = (amount: number, currency: Currency) =>
  hidden ? `•••• ${currency === 'USD' ? 'USD' : '€'}` : formatCurrency(amount, currency)

export function formatCurrency(amount: number, currency: Currency): string {
  // 'always': in italiano Intl separa le migliaia solo da 10.000 in su ("6382,00 €"); così diventa "6.382,00 €".
  return new Intl.NumberFormat('it-IT', { style: 'currency', currency, useGrouping: 'always' }).format(amount)
}
