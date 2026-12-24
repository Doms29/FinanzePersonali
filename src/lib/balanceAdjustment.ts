/**
 * "Allinea saldo": rettifica che porta il saldo calcolato di un conto a quello reale.
 * Stesse regole in Android (Adjustments.kt), verificate da shared-tests/balance-adjustment.json.
 * Le rettifiche contano nei saldi, ma non in entrate/uscite, categorie e budget.
 */
export const ADJUSTMENT_DESCRIPTION = 'Rettifica saldo'

/** Movimenti che contano nelle statistiche (entrate/uscite, categorie, budget): tutti tranne le rettifiche. */
export function withoutAdjustments<T extends { is_adjustment?: boolean | null }>(rows: T[]): T[] {
  return rows.filter(t => !t.is_adjustment)
}

/**
 * Saldo scritto dall'utente: "1240", "1240,50", "1240.50", "1.240" e "1.240,50"; può essere negativo.
 * Un punto seguito da tre cifre separa le migliaia. null se non è un importo con al massimo 2 decimali.
 */
export function parseBalance(input: string): number | null {
  const value = input.replace(/[\s€$]/g, '').replace('−', '-')
  const grouped = /^-?\d{1,3}(\.\d{3})+(,\d{1,2})?$/.test(value)
  if (!grouped && !/^-?\d+([.,]\d{1,2})?$/.test(value)) return null
  return Number((grouped ? value.replace(/\./g, '') : value).replace(',', '.'))
}

/** Differenza da registrare, arrotondata al centesimo: positiva se sul conto ci sono più soldi del previsto. */
export function balanceDifference(current: number, actual: number): number {
  return (Math.round(actual * 100) - Math.round(current * 100)) / 100
}
