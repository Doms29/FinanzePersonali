/**
 * Movimenti divisi su più categorie (colonna transactions.splits).
 * Stessa regola in Android (Splits.kt), verificata da shared-tests/split-categories.json.
 * Saldi e totali usano l'importo del movimento; i calcoli per categoria (budget, report,
 * confronto categorie, filtro) usano le parti.
 */
export type TxSplit = { category: string; category_id?: string | null; amount: number }

type Splittable = {
  type: string
  amount: number | string
  category: string | null
  category_id: string | null
  splits?: unknown
}

export const MAX_SPLITS = 10

/** Parti valide: 2-10, importi positivi, categoria non vuota, somma uguale all'importo (al centesimo). */
export function validSplits(splits: unknown, amount: number, type: string): splits is TxSplit[] {
  if (type === 'transfer' || !Array.isArray(splits) || splits.length < 2 || splits.length > MAX_SPLITS) return false
  let sum = 0
  for (const part of splits) {
    if (!part || typeof part !== 'object') return false
    const { amount: value, category } = part as Record<string, unknown>
    if (typeof value !== 'number' || !(value > 0) || typeof category !== 'string' || !category.trim()) return false
    sum += value
  }
  return Math.abs(sum - amount) < 0.005
}

/** Il movimento come elenco di parti per categoria; senza divisione valida è una sola parte (sé stesso). */
export function splitParts<T extends Splittable>(t: T): T[] {
  if (!validSplits(t.splits, Number(t.amount), t.type)) return [t]
  return t.splits.map(part => ({
    ...t,
    amount: part.amount,
    category: part.category.trim(),
    category_id: part.category_id ?? null,
    splits: null,
  }))
}

export function expandSplits<T extends Splittable>(rows: T[]): T[] {
  return rows.flatMap(splitParts)
}

/** Categoria "principale" da salvare nelle colonne classiche: la parte più grande (la prima a parità). */
export function largestPart(splits: TxSplit[]): TxSplit {
  return splits.reduce((best, part) => (part.amount > best.amount ? part : best))
}
