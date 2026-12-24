/**
 * Lettura dell'estratto conto CSV di Revolut (export "Excel", intestazioni in inglese):
 * Type,Product,Started Date,Completed Date,Description,Amount,Fee,Currency,State,Balance
 */
export type StatementCurrency = 'EUR' | 'USD'
export type SkipReason = 'internal' | 'pending' | 'failed' | 'currency' | 'exchange' | 'zero'
export type ImportCandidate = {
  externalId: string
  line: number
  date: string
  description: string
  /** Importo positivo; il segno è nel tipo. */
  amount: number
  type: 'income' | 'expense'
  currency: string
  /** Prodotto Revolut: Current, Savings… */
  product: string
  isFee: boolean
}
export type ParsedStatement = {
  candidates: ImportCandidate[]
  skipped: Record<SkipReason, number>
  products: string[]
  period: { from: string; to: string } | null
  rows: number
}

export const SKIP_LABELS: Record<SkipReason, string> = {
  internal: 'spostamenti tra conto e pocket (si annullano)',
  pending: 'in attesa di contabilizzazione',
  failed: 'annullati o rifiutati',
  currency: 'in un’altra valuta rispetto al conto scelto',
  exchange: 'cambi di valuta tra conti Revolut',
  zero: 'con importo zero',
}

/** CSV con virgolette, virgole e a capo dentro i campi, BOM e righe CRLF. */
export function parseCsv(text: string): string[][] {
  const rows: string[][] = []
  let row: string[] = [], field = '', quoted = false
  const src = text.replace(/^﻿/, '')
  for (let i = 0; i < src.length; i++) {
    const ch = src[i]
    if (quoted) {
      if (ch === '"' && src[i + 1] === '"') { field += '"'; i++ }
      else if (ch === '"') quoted = false
      else field += ch
    } else if (ch === '"') quoted = true
    else if (ch === ',') { row.push(field); field = '' }
    else if (ch === '\n' || ch === '\r') {
      if (ch === '\r' && src[i + 1] === '\n') i++
      row.push(field); field = ''
      if (row.some(c => c.trim() !== '')) rows.push(row)
      row = []
    } else field += ch
  }
  row.push(field)
  if (row.some(c => c.trim() !== '')) rows.push(row)
  return rows
}

const COLUMNS = ['Type', 'Product', 'Started Date', 'Completed Date', 'Description', 'Amount', 'Fee', 'Currency', 'State', 'Balance'] as const

function toNumber(value: string): number | null {
  const v = value.trim()
  if (!v) return null
  const n = Number(v)
  return Number.isFinite(n) ? n : null
}

async function sha256(text: string): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text))
  return [...new Uint8Array(digest)].map(b => b.toString(16).padStart(2, '0')).join('')
}

/** Movimenti tra il conto e i pocket/salvadanai: compaiono in coppia e si annullano. */
export function isInternalMove(type: string, description: string): boolean {
  if (type.trim().toLowerCase() !== 'transfer') return false
  const d = description.trim().toLowerCase()
  return d === 'pocket withdrawal' || d.startsWith('to pocket ') || d.startsWith('from pocket ') || d.startsWith('to savings') || d.startsWith('from savings')
}

export async function parseRevolutStatement(text: string, accountCurrency: StatementCurrency): Promise<ParsedStatement> {
  const table = parseCsv(text)
  if (table.length === 0) throw new Error('Il file è vuoto.')
  const header = table[0].map(h => h.trim())
  const index = Object.fromEntries(COLUMNS.map(c => [c, header.findIndex(h => h.toLowerCase() === c.toLowerCase())])) as Record<typeof COLUMNS[number], number>
  const missing = COLUMNS.filter(c => index[c] < 0)
  if (missing.length) {
    throw new Error(`Non sembra un estratto conto Revolut in inglese: mancano le colonne ${missing.join(', ')}. In Revolut scegli Estratto conto → formato Excel e lingua inglese.`)
  }
  const skipped: Record<SkipReason, number> = { internal: 0, pending: 0, failed: 0, currency: 0, exchange: 0, zero: 0 }
  const candidates: ImportCandidate[] = []
  const products = new Set<string>()
  const seen = new Map<string, number>()
  for (let r = 1; r < table.length; r++) {
    const cells = table[r]
    const get = (c: typeof COLUMNS[number]) => (cells[index[c]] ?? '').trim()
    const line = r + 1
    const type = get('Type'), product = get('Product') || 'Revolut', description = get('Description') || get('Type')
    const state = get('State').toUpperCase(), currency = get('Currency').toUpperCase()
    const started = get('Started Date'), completed = get('Completed Date')
    const amount = toNumber(get('Amount')), fee = toNumber(get('Fee')) ?? 0
    if (amount === null) throw new Error(`Riga ${line}: importo non valido ("${get('Amount')}").`)
    const date = (/^\d{4}-\d{2}-\d{2}/.test(started) ? started : completed).slice(0, 10)
    if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) throw new Error(`Riga ${line}: data non valida ("${started}").`)

    if (state === 'PENDING') { skipped.pending++; continue }
    if (state !== 'COMPLETED') { skipped.failed++; continue }
    if (type.toLowerCase() === 'exchange') { skipped.exchange++; continue }
    if (isInternalMove(type, description)) { skipped.internal++; continue }
    if (currency !== accountCurrency) { skipped.currency++; continue }
    if (amount === 0 && fee === 0) { skipped.zero++; continue }

    products.add(product)
    // Due righe identiche (stessi dati e stesso saldo) restano distinte grazie al contatore.
    const fingerprint = [product, started, completed, description, amount, fee, currency, get('Balance')].join('|')
    const occurrence = (seen.get(fingerprint) ?? 0) + 1
    seen.set(fingerprint, occurrence)
    const hash = (await sha256(`${fingerprint}|${occurrence}`)).slice(0, 32)
    if (amount !== 0) {
      candidates.push({ externalId: `revolut:${hash}`, line, date, description, amount: Math.abs(amount), type: amount > 0 ? 'income' : 'expense', currency, product, isFee: false })
    }
    if (fee > 0) {
      candidates.push({ externalId: `revolut:${hash}:fee`, line, date, description: `Commissione Revolut · ${description}`, amount: fee, type: 'expense', currency, product, isFee: true })
    }
  }
  const dates = candidates.map(c => c.date).sort()
  return { candidates, skipped, products: [...products].sort(), period: dates.length ? { from: dates[0], to: dates[dates.length - 1] } : null, rows: table.length - 1 }
}

/** Nome predefinito della provenienza di un prodotto Revolut. */
export function defaultSourceLabel(product: string): string {
  const p = product.trim().toLowerCase()
  if (p === 'current') return 'Revolut · Conto corrente'
  if (p === 'savings') return 'Revolut · Risparmi'
  return `Revolut · ${product.trim()}`
}

export type CategoryHistory = { description: string; category_id: string | null; category: string | null; occurred_on: string }

function normalizeMerchant(value: string): string {
  return value.toLocaleLowerCase('it').replace(/\s+/g, ' ').trim()
}

/** Categoria usata più di recente per lo stesso esercente (descrizione uguale, maiuscole ignorate). */
export function suggestCategory(description: string, history: CategoryHistory[]): { category_id: string | null; category: string | null } | null {
  const key = normalizeMerchant(description)
  let best: CategoryHistory | null = null
  for (const h of history) {
    if (!h.category_id && !h.category) continue
    if (normalizeMerchant(h.description) !== key) continue
    if (!best || h.occurred_on > best.occurred_on) best = h
  }
  return best ? { category_id: best.category_id, category: best.category } : null
}

export type RecordedTx = { type: string; amount: number; occurred_on: string; account_id: string | null; external_id?: string | null; is_adjustment?: boolean }

/**
 * Righe dell'estratto conto che sembrano già registrate in altro modo (a mano, da una ricorrenza o dalle notifiche):
 * stesso conto, tipo e importo, al massimo 3 giorni di distanza. Ogni movimento vale per una sola riga.
 */
export function findRecorded(candidates: ImportCandidate[], transactions: RecordedTx[], accountId: string): Set<string> {
  const day = (s: string) => Date.parse(`${s}T12:00:00Z`) / 86_400_000
  const free = transactions.filter(t => t.account_id === accountId && !t.is_adjustment && !t.external_id?.startsWith('revolut:'))
  const found = new Set<string>()
  for (const c of candidates) {
    const distance = (t: RecordedTx) => Math.abs(day(t.occurred_on) - day(c.date))
    const match = free
      .filter(t => t.type === c.type && Math.round(Number(t.amount) * 100) === Math.round(c.amount * 100) && distance(t) <= 3)
      .sort((a, b) => distance(a) - distance(b))[0]
    if (!match) continue
    free.splice(free.indexOf(match), 1)
    found.add(c.externalId)
  }
  return found
}
