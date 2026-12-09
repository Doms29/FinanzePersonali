/**
 * Filtri della lista movimenti. Stessa regola in Android (TransactionFilters.kt),
 * verificata dai casi condivisi in shared-tests/transaction-filters.json.
 */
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
}

export const emptyTxFilters = (): TxFilters => ({ search: '', type: 'all', account: 'all', month: 'all', category: 'all' })

/** Prefisso per le categorie "storiche": movimenti con il solo nome della categoria, senza category_id. */
export const LEGACY_CATEGORY_PREFIX = 'legacy:'

export function filterTransactions<T extends FilterableTx>(rows: T[], filters: TxFilters): T[] {
  const term = filters.search.trim().toLocaleLowerCase('it')
  return rows.filter(
    t =>
      (!term || [t.description, t.category ?? '', t.notes ?? ''].some(v => v.toLocaleLowerCase('it').includes(term))) &&
      (filters.type === 'all' || t.type === filters.type) &&
      (filters.account === 'all' || t.account_id === filters.account || t.to_account_id === filters.account) &&
      (filters.month === 'all' || t.occurred_on.startsWith(filters.month)) &&
      (filters.category === 'all' ||
        t.category_id === filters.category ||
        (!t.category_id &&
          filters.category.startsWith(LEGACY_CATEGORY_PREFIX) &&
          t.category === filters.category.slice(LEGACY_CATEGORY_PREFIX.length))),
  )
}
