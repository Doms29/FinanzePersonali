/**
 * Aiuti per l'inserimento: una riga di testo, spese frequenti, doppioni, aumenti.
 * Stesse regole in Android (EntryHelpers.kt), verificate da shared-tests/version-3.json.
 */
import { addDays, daysBetween } from './dates.ts'

export type EntryTx = {
  id: string
  description: string
  amount: number
  type: string
  occurred_on: string
  account_id: string | null
  category_id?: string | null
  category?: string | null
  recurring_rule_id?: string | null
  external_id?: string | null
  is_adjustment?: boolean | null
  splits?: unknown
}
export type QuickEntry = { amount: number; type: 'income' | 'expense'; description: string; account_id: string | null; occurred_on: string }

const norm = (s: string) => s.toLocaleLowerCase('it').replace(/\s+/g, ' ').trim()
const cents = (n: number) => Math.round(Number(n) * 100)

/**
 * "12 pizza contanti", "pizza 12,50 revolut ieri", "+30 regalo". Serve un solo importo.
 * Il conto si riconosce dal nome (o dalla sua prima parola); se manca resta da scegliere.
 */
export function parseQuickEntry(text: string, accounts: { id: string; name: string }[], today: string): QuickEntry | null {
  let rest = ' ' + text.replace(/\s+/g, ' ').trim() + ' '
  const amounts = [...rest.matchAll(/(?<=\s)([+-]?)(?:€\s?)?(\d{1,3}(?:\.\d{3})+(?:,\d{1,2})?|\d+(?:[.,]\d{1,2})?)\s?(?:€|euro)?(?=\s)/gi)]
  if (amounts.length !== 1) return null
  const [whole, sign, raw] = amounts[0]
  const grouped = /^\d{1,3}(\.\d{3})+(,\d{1,2})?$/.test(raw)
  const amount = Number((grouped ? raw.replace(/\./g, '') : raw).replace(',', '.'))
  if (!(amount > 0)) return null
  rest = rest.replace(whole, ' ')

  let type: 'income' | 'expense' = sign === '+' ? 'income' : 'expense'
  const take = (pattern: RegExp) => {
    if (!pattern.test(rest)) return false
    rest = rest.replace(pattern, ' ')
    return true
  }
  if (take(/(?<=\s)(entrata|ricevuto|ricevuti)(?=\s)/i)) type = 'income'
  else take(/(?<=\s)(uscita|speso|pagato)(?=\s)/i)

  let occurred_on = today
  if (take(/(?<=\s)(l['’]altro ieri|altroieri)(?=\s)/i)) occurred_on = addDays(today, -2)
  else if (take(/(?<=\s)ieri(?=\s)/i)) occurred_on = addDays(today, -1)
  else take(/(?<=\s)oggi(?=\s)/i)

  let account_id: string | null = null
  const names = accounts
    .flatMap(a => [norm(a.name), norm(a.name).split(' ')[0]].map(name => ({ id: a.id, name })))
    .filter(n => n.name.length >= 3)
    .sort((a, b) => b.name.length - a.name.length)
  for (const { id, name } of names) {
    const escaped = name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
    if (take(new RegExp(`(?<=\\s)(?:(?:in|con|da|su)\\s)?${escaped}(?=\\s)`, 'i'))) { account_id = id; break }
  }
  const description = rest.replace(/\s+/g, ' ').trim()
  return { amount, type, description: description.charAt(0).toLocaleUpperCase('it') + description.slice(1), account_id, occurred_on }
}

/** Uscite ripetute a mano negli ultimi 90 giorni, uguali per nome, importo e conto (almeno due volte). */
export function frequentExpenses<T extends EntryTx>(transactions: T[], today: string, max = 6): T[] {
  const from = addDays(today, -90)
  const groups = new Map<string, { last: T; count: number }>()
  for (const t of transactions) {
    if (t.type !== 'expense' || t.is_adjustment || t.recurring_rule_id || t.splits || !t.account_id || t.occurred_on < from || t.occurred_on > today) continue
    const key = [norm(t.description), cents(t.amount), t.account_id].join('|')
    const group = groups.get(key)
    if (!group) groups.set(key, { last: t, count: 1 })
    else {
      group.count++
      if (t.occurred_on > group.last.occurred_on) group.last = t
    }
  }
  return [...groups.values()]
    .filter(g => g.count >= 2)
    .sort((a, b) => b.count - a.count || b.last.occurred_on.localeCompare(a.last.occurred_on) || a.last.description.localeCompare(b.last.description, 'it'))
    .slice(0, max)
    .map(g => g.last)
}

/** Movimento già presente con stesso tipo, conto, importo, giorno e nome. */
export function findDuplicate<T extends EntryTx>(transactions: T[], next: Omit<EntryTx, 'id'>, ignoreId?: string | null): T | null {
  return (
    transactions.find(
      t =>
        t.id !== ignoreId &&
        !t.is_adjustment &&
        t.type === next.type &&
        t.account_id === next.account_id &&
        t.occurred_on === next.occurred_on &&
        cents(t.amount) === cents(next.amount) &&
        norm(t.description) === norm(next.description),
    ) ?? null
  )
}

/**
 * Importo di prima, se un pagamento mensile è aumentato: gli ultimi due pagamenti con lo stesso nome
 * erano uguali tra loro e a circa un mese di distanza, e quello nuovo costa almeno 0,50 in più.
 */
export function previousPrice(transactions: EntryTx[], next: { description: string; type: string; amount: number; occurred_on: string }): number | null {
  if (next.type !== 'expense') return null
  const past = transactions
    .filter(t => t.type === 'expense' && !t.is_adjustment && t.occurred_on < next.occurred_on && norm(t.description) === norm(next.description))
    .sort((a, b) => b.occurred_on.localeCompare(a.occurred_on))
  const monthly = (a: string, b: string) => { const d = daysBetween(a, b); return d >= 25 && d <= 36 }
  if (past.length < 2 || cents(past[0].amount) !== cents(past[1].amount)) return null
  if (!monthly(past[1].occurred_on, past[0].occurred_on) || !monthly(past[0].occurred_on, next.occurred_on)) return null
  return cents(next.amount) - cents(past[0].amount) >= 50 ? Number(past[0].amount) : null
}
