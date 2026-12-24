/** Serie mensili per i grafici della pagina Report. Importi già nella valuta di visualizzazione. */
export type TrendTx = {
  type: 'income' | 'expense' | 'transfer'
  amount: number
  occurred_on: string
  category: string | null
  /** Rettifica del saldo: conta solo in monthEndBalances. */
  is_adjustment?: boolean
}
export type MonthTotals = { month: string; income: number; expense: number }
export type MonthBalance = { month: string; balance: number }
export type CategoryComparison = { category: string; current: number; previous: number }

/** Mese precedente di "AAAA-MM". */
export function previousMonth(month: string): string {
  const [y, m] = month.split('-').map(Number)
  return m === 1 ? `${y - 1}-12` : `${y}-${String(m - 1).padStart(2, '0')}`
}

/** Gli ultimi [count] mesi che terminano con [end], dal più vecchio al più recente. */
export function lastMonths(end: string, count = 12): string[] {
  const out = [end]
  while (out.length < count) out.unshift(previousMonth(out[0]))
  return out
}

/** Entrate e uscite registrate in ciascun mese (giroconti e rettifiche non contano). */
export function monthlyIncomeExpense(txs: TrendTx[], months: string[]): MonthTotals[] {
  const rows = new Map(months.map(month => [month, { month, income: 0, expense: 0 }]))
  for (const t of txs) {
    const row = rows.get(t.occurred_on.slice(0, 7))
    if (!row || t.type === 'transfer' || t.is_adjustment) continue
    if (t.type === 'income') row.income += Number(t.amount)
    else row.expense += Number(t.amount)
  }
  return months.map(month => rows.get(month)!)
}

/**
 * Saldo complessivo all'ultimo giorno di ogni mese: saldi iniziali dei conti più
 * entrate meno uscite registrate fino a quel giorno. I giroconti tra conti si annullano.
 */
export function monthEndBalances(opening: number, txs: TrendTx[], months: string[]): MonthBalance[] {
  const sorted = txs.filter(t => t.type !== 'transfer').slice().sort((a, b) => a.occurred_on.localeCompare(b.occurred_on))
  let balance = Number(opening)
  let i = 0
  return months.map(month => {
    const last = `${month}-31`
    while (i < sorted.length && sorted[i].occurred_on <= last) {
      balance += sorted[i].type === 'income' ? Number(sorted[i].amount) : -Number(sorted[i].amount)
      i++
    }
    return { month, balance }
  })
}

/**
 * Uscite per categoria nel mese indicato e nel mese precedente.
 * Le prime [maxRows] categorie (per spesa del mese) restano; le altre confluiscono in "Altre categorie".
 */
export function categoryComparison(txs: TrendTx[], month: string, maxRows = 6): CategoryComparison[] {
  const prev = previousMonth(month)
  const map = new Map<string, CategoryComparison>()
  for (const t of txs) {
    if (t.type !== 'expense' || t.is_adjustment) continue
    const m = t.occurred_on.slice(0, 7)
    if (m !== month && m !== prev) continue
    const category = t.category?.trim() || 'Senza categoria'
    const row = map.get(category) ?? { category, current: 0, previous: 0 }
    if (m === month) row.current += Number(t.amount)
    else row.previous += Number(t.amount)
    map.set(category, row)
  }
  const rows = [...map.values()].sort((a, b) => b.current - a.current || b.previous - a.previous || a.category.localeCompare(b.category, 'it'))
  if (rows.length <= maxRows) return rows
  const kept = rows.slice(0, maxRows)
  const other = rows.slice(maxRows).reduce((acc, r) => ({ ...acc, current: acc.current + r.current, previous: acc.previous + r.previous }), { category: 'Altre categorie', current: 0, previous: 0 })
  return [...kept, other]
}

/** Etichetta breve del mese in italiano, es. "dic 26". */
export function monthLabel(month: string, withYear = true): string {
  const [y, m] = month.split('-').map(Number)
  const name = new Date(Date.UTC(y, m - 1, 15)).toLocaleDateString('it-IT', { month: 'short', timeZone: 'UTC' }).replace('.', '')
  return withYear ? `${name} ${String(y).slice(2)}` : name
}
