/**
 * Filtri della lista movimenti. Stessa regola in Android (TransactionFilters.kt),
 * verificata dai casi condivisi in shared-tests/transaction-filters.json.
 */
import { splitParts } from './splits.ts'

export type TxFilters = { search: string; type: string; account: string; month: string; category: string }

export type FilterableTx = {
  description: string
  type: string
  occurred_on: string
  category: string | null
  category_id: string | null
  account_id: string | null
  to_account_id: string | null
  notes: string | null
  amount: number | string
  splits?: unknown
}

export const emptyTxFilters = (): TxFilters => ({ search: '', type: 'all', account: 'all', month: 'all', category: 'all' })

/** Prefisso per le categorie "storiche": movimenti con il solo nome della categoria, senza category_id. */
export const LEGACY_CATEGORY_PREFIX = 'legacy:'

/**
 * Un movimento diviso corrisponde se almeno una delle sue parti corrisponde (categoria e testo).
 * Scegliendo una categoria principale si vedono anche le sue sottocategorie.
 */
export function filterTransactions<T extends FilterableTx>(
  rows: T[],
  filters: TxFilters,
  categories: { id: string; parent_id?: string | null }[] = [],
): T[] {
  const term = filters.search.trim().toLocaleLowerCase('it')
  const categoryMatches = (p: { category: string | null; category_id: string | null }) =>
    p.category_id === filters.category ||
    (!!p.category_id && categories.some(c => c.id === p.category_id && c.parent_id === filters.category)) ||
    (!p.category_id &&
      filters.category.startsWith(LEGACY_CATEGORY_PREFIX) &&
      p.category === filters.category.slice(LEGACY_CATEGORY_PREFIX.length))
  return rows.filter(t => {
    const parts = splitParts(t)
    return (
      (!term ||
        [t.description, t.category ?? '', t.notes ?? '', ...parts.map(p => p.category ?? '')].some(v =>
          v.toLocaleLowerCase('it').includes(term),
        )) &&
      (filters.type === 'all' || t.type === filters.type) &&
      (filters.account === 'all' || t.account_id === filters.account || t.to_account_id === filters.account) &&
      (filters.month === 'all' || t.occurred_on.startsWith(filters.month)) &&
      (filters.category === 'all' || parts.some(categoryMatches))
    )
  })
}
