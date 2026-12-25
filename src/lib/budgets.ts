import { convertCurrency } from './currency.ts'
import type { Currency } from './currency.ts'

export type Budget = { id: string; category_id: string; amount: number; currency: Currency }
export type BudgetCategory = { id: string; name: string; parent_id?: string | null }
export type BudgetTransaction = {
  type: 'income' | 'expense' | 'transfer'
  amount: number
  /** Valuta effettiva del movimento (quella del conto, se collegato). */
  currency: Currency
  occurred_on: string
  category_id: string | null
  category: string | null
}
export type BudgetStatus = 'ok' | 'warning' | 'over'
export type BudgetProgress = {
  budget: Budget
  categoryName: string
  /** Speso nel mese nella valuta del budget; null se manca il cambio per convertire. */
  spent: number | null
  remaining: number | null
  /** Quota usata (1 = 100%); null se non calcolabile. */
  ratio: number | null
  status: BudgetStatus
}

/** Da questa quota in poi il budget è "in esaurimento". */
export const BUDGET_WARNING_RATIO = 0.8

function sameName(a: string, b: string): boolean {
  return a.trim().toLocaleLowerCase('it') === b.trim().toLocaleLowerCase('it')
}

/**
 * Avanzamento dei budget nel mese indicato (AAAA-MM).
 * Conta le uscite collegate alla categoria; per i movimenti storici senza collegamento
 * usa il nome della categoria. Gli importi sono convertiti nella valuta del budget.
 * Il budget di una categoria principale conta anche le sue sottocategorie.
 */
export function calculateBudgetProgress(
  budgets: Budget[],
  categories: BudgetCategory[],
  transactions: BudgetTransaction[],
  month: string,
  eurToUsd: number | null,
): BudgetProgress[] {
  const monthExpenses = transactions.filter(t => t.type === 'expense' && t.occurred_on.startsWith(month))
  return budgets
    .map(budget => {
      const category = categories.find(c => c.id === budget.category_id)
      const categoryName = category?.name ?? 'Categoria eliminata'
      const family = category ? categories.filter(c => c.id === category.id || c.parent_id === category.id) : []
      const limit = Number(budget.amount)
      let spent: number | null = 0
      for (const t of monthExpenses) {
        const matches = t.category_id
          ? t.category_id === budget.category_id || family.some(c => c.id === t.category_id)
          : !!t.category && family.some(c => sameName(t.category!, c.name))
        if (!matches) continue
        const converted = convertCurrency(Number(t.amount), t.currency, budget.currency, eurToUsd)
        if (converted === null) { spent = null; break }
        spent += converted
      }
      const ratio = spent === null || limit <= 0 ? null : spent / limit
      const status: BudgetStatus = ratio === null ? 'ok' : ratio > 1 ? 'over' : ratio >= BUDGET_WARNING_RATIO ? 'warning' : 'ok'
      return { budget, categoryName, spent, remaining: spent === null ? null : limit - spent, ratio, status }
    })
    .sort((a, b) => (b.ratio ?? -1) - (a.ratio ?? -1) || a.categoryName.localeCompare(b.categoryName, 'it'))
}
