/**
 * Strumenti della 3.0: trova la differenza, quanto al giorno, "me lo posso permettere?", rate con una fine,
 * spese annuali a fette, soldi con le persone, controllo dei contanti.
 * Stesse regole in Android (MoneyTools.kt), verificate da shared-tests/version-3.json.
 */
import { addInterval } from './recurringDates.ts'
import { addDays, daysBetween } from './dates.ts'
import type { RecurringFrequency } from './recurringDates.ts'

const cents = (n: number) => Math.round(Number(n) * 100)
const norm = (s: string) => s.toLocaleLowerCase('it').replace(/\s+/g, ' ').trim()

// Trova la differenza ---------------------------------------------------------------------------------

export type DifferenceTx = {
  id: string
  description: string
  amount: number
  type: string
  occurred_on: string
  created_at?: string | null
  account_id: string | null
  to_account_id: string | null
  is_adjustment?: boolean | null
}
/** other_account: è sull'altro conto, forse va qui. wrong_account: è qui, forse va altrove. duplicate: sembra scritto due volte. */
export type SuspectReason = 'other_account' | 'wrong_account' | 'duplicate'
export type Suspect<T> = { tx: T; reason: SuspectReason; /** Quanto resterebbe da spiegare. */ left: number }
export type DifferenceReport<T> = { difference: number; since: string; suspects: Suspect<T>[]; rows: T[] }

/**
 * Perché il saldo dell'app è diverso da quello reale. `difference` > 0: hai più soldi di quanto dice l'app.
 * Guarda i movimenti dall'ultimo allineamento (o gli ultimi 30 giorni): quelli prima sono già compensati.
 * Un movimento è sospetto se sistemandolo la differenza sparisce o quasi (resta al massimo 5, e meno della metà).
 */
export function findDifference<T extends DifferenceTx>(accountId: string, current: number, actual: number, transactions: T[], today: string): DifferenceReport<T> {
  const diff = cents(actual) - cents(current)
  const touches = (t: T) => t.account_id === accountId || t.to_account_id === accountId
  const aligned = transactions
    .filter(t => t.is_adjustment && t.account_id === accountId)
    .sort((a, b) => b.occurred_on.localeCompare(a.occurred_on) || (b.created_at ?? '').localeCompare(a.created_at ?? ''))[0]
  const since = aligned?.occurred_on ?? addDays(today, -30)
  const recent = transactions
    .filter(t => !t.is_adjustment && t.occurred_on <= today)
    .filter(t => (aligned ? (t.created_at && aligned.created_at ? t.created_at > aligned.created_at : t.occurred_on >= since) : t.occurred_on >= since))
    .sort((a, b) => b.occurred_on.localeCompare(a.occurred_on) || (b.created_at ?? '').localeCompare(a.created_at ?? ''))

  const suspects: Suspect<T>[] = []
  const add = (tx: T, reason: SuspectReason, change: number) => {
    const left = diff - change
    if (Math.abs(left) <= 500 && Math.abs(left) * 2 < Math.abs(diff)) suspects.push({ tx, reason, left: left / 100 })
  }
  if (diff !== 0) {
    const seen = new Set<string>()
    for (const t of recent) {
      if (t.type === 'transfer') continue
      const effect = t.type === 'income' ? cents(t.amount) : -cents(t.amount)
      if (t.account_id !== accountId) { add(t, 'other_account', effect); continue }
      const key = [norm(t.description), t.type, cents(t.amount), t.occurred_on].join('|')
      add(t, seen.has(key) ? 'duplicate' : 'wrong_account', -effect)
      seen.add(key)
    }
  }
  const rank = { duplicate: 0, other_account: 1, wrong_account: 2 }
  suspects.sort((a, b) => Math.abs(a.left) - Math.abs(b.left) || rank[a.reason] - rank[b.reason] || b.tx.occurred_on.localeCompare(a.tx.occurred_on))
  return { difference: diff / 100, since, suspects, rows: recent.filter(touches) }
}

// Puoi spendere ----------------------------------------------------------------------------------------

/** Quanto fa al giorno da oggi fino al giorno prima della prossima entrata (almeno un giorno). */
export function perDay(amount: number, today: string, nextIncomeDate: string): number {
  if (amount <= 0) return 0
  return Math.floor(cents(amount) / Math.max(1, daysBetween(today, nextIncomeDate))) / 100
}

export type Affordability = { left: number; perDay: number; level: 'yes' | 'tight' | 'no' }

/** "Me lo posso permettere?": tight se dopo resta meno di un quarto di quello che c'era prima. */
export function canAfford(available: number, price: number, today: string, nextIncomeDate: string): Affordability {
  const left = (cents(available) - cents(price)) / 100
  return { left, perDay: perDay(left, today, nextIncomeDate), level: left < 0 ? 'no' : left < available / 4 ? 'tight' : 'yes' }
}

// Ricorrenze -------------------------------------------------------------------------------------------

export type RuleLike = {
  type: string
  amount: number
  frequency: RecurringFrequency
  interval_count?: number | null
  day_of_month: number
  next_due: string
  end_date: string | null
  active: boolean
  spread_monthly?: boolean | null
}

/** Rate che mancano (compresa la prossima), quanto resta da pagare e data dell'ultima. Null senza data di fine. */
export function instalmentsLeft(rule: RuleLike): { count: number; total: number; last: string } | null {
  if (!rule.end_date || !rule.active || rule.next_due > rule.end_date) return null
  let count = 0
  let last = rule.next_due
  for (let due = rule.next_due; due <= rule.end_date && count < 600; due = addInterval(due, rule.frequency, rule.day_of_month, rule.interval_count ?? 1)) {
    count++
    last = due
  }
  return { count, total: (cents(rule.amount) * count) / 100, last }
}

/** Data dell'ultima rata sapendo quante ne mancano (compresa la prossima). */
export function endDateForInstalments(rule: Pick<RuleLike, 'next_due' | 'frequency' | 'day_of_month' | 'interval_count'>, count: number): string {
  let due = rule.next_due
  for (let i = 1; i < Math.min(600, Math.max(1, Math.trunc(count))); i++) due = addInterval(due, rule.frequency, rule.day_of_month, rule.interval_count ?? 1)
  return due
}

/** Mesi tra una volta e l'altra; null per le ricorrenze settimanali o mensili, che non si dividono. */
export function spreadMonths(rule: Pick<RuleLike, 'frequency' | 'interval_count'>): number | null {
  const n = Math.max(1, Math.trunc(Number(rule.interval_count ?? 1)) || 1)
  const months = rule.frequency === 'yearly' ? 12 * n : rule.frequency === 'monthly' ? n : 0
  return months >= 2 ? months : null
}

/** Quota mensile da mettere da parte. */
export function monthlyShare(rule: RuleLike): number | null {
  const months = spreadMonths(rule)
  return months === null ? null : Math.ceil(cents(rule.amount) / months) / 100
}

/**
 * Quanto dovrebbe essere già da parte per una spesa "a fette". Cresce con i giorni passati dall'ultima volta.
 * Zero se la spesa cade entro la prossima entrata: in quel caso "Puoi spendere" la toglie già tutta.
 */
export function setAside(rule: RuleLike, today: string, nextIncomeDate: string | null): number {
  const months = spreadMonths(rule)
  if (!rule.active || !rule.spread_monthly || rule.type !== 'expense' || months === null) return 0
  if (rule.next_due <= today || (rule.end_date && rule.next_due > rule.end_date)) return 0
  if (nextIncomeDate && rule.next_due <= nextIncomeDate) return 0
  const [y, m] = rule.next_due.split('-').map(Number)
  const index = y * 12 + (m - 1) - months
  const start = `${Math.floor(index / 12)}-${String((index % 12) + 1).padStart(2, '0')}-01`
  const total = daysBetween(start, rule.next_due)
  const passed = Math.min(total, Math.max(0, daysBetween(start, today)))
  return Math.round((cents(rule.amount) * passed) / total) / 100
}

// Soldi con le persone ---------------------------------------------------------------------------------

export type PersonDebt = { id: string; person: string; direction: 'i_owe' | 'they_owe'; amount: number; currency: string; notes: string; created_at?: string }

/** Restituito finora: uscite collegate se devo io, entrate collegate se devono a me. */
export function debtProgress(debt: Pick<PersonDebt, 'id' | 'direction' | 'amount'>, transactions: { person_debt_id?: string | null; type: string; amount: number }[]) {
  const type = debt.direction === 'i_owe' ? 'expense' : 'income'
  const paid = transactions.filter(t => t.person_debt_id === debt.id && t.type === type).reduce((sum, t) => sum + cents(t.amount), 0)
  const left = Math.max(0, cents(debt.amount) - paid)
  return { paid: paid / 100, left: left / 100, done: left === 0 }
}

// Promemoria e cestino ---------------------------------------------------------------------------------

/** Il controllo dei contanti si propone dopo 7 giorni dall'ultimo (o subito, se non è mai stato fatto). */
export const isCashCheckDue = (last: string | null, today: string) => !last || daysBetween(last, today) >= 7

export const TRASH_DAYS = 30
/** Giorni per cui un movimento resta nel cestino; 0 = scaduto. */
export const trashDaysLeft = (deletedOn: string, today: string) => Math.max(0, TRASH_DAYS - daysBetween(deletedOn, today))
