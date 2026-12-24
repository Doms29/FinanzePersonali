import type { TxType } from '../types'

/**
 * "Già ricevuto / Già pagato": testi e avvisi per le ricorrenze gestite in anticipo.
 * Il lavoro lo fa il server (funzione SQL settle_recurring_occurrence).
 * Stesse regole in Android (RecurringSettlement.kt), verificate da shared-tests/upcoming-rules.json.
 */
export const settleLabel = (type: TxType) =>
  type === 'income' ? 'Già ricevuto' : type === 'expense' ? 'Già pagato' : 'Già fatto'

/** Per quanti giorni prima "Allinea saldo" avvisa che una ricorrenza sta per essere aggiunta. */
export const UPCOMING_DAYS = 10

type UpcomingRule = { active: boolean; next_due: string; account_id: string | null; to_account_id: string | null }

/** Ricorrenze attive che toccano il conto nei prossimi giorni (oggi escluso), dalla più vicina. */
export function upcomingRules<T extends UpcomingRule>(rules: T[], accountId: string, today: string): T[] {
  const limit = new Date(today + 'T12:00:00Z')
  limit.setUTCDate(limit.getUTCDate() + UPCOMING_DAYS)
  const last = limit.toISOString().slice(0, 10)
  return rules
    .filter(
      r =>
        r.active &&
        r.next_due > today &&
        r.next_due <= last &&
        (r.account_id === accountId || r.to_account_id === accountId),
    )
    .sort((a, b) => a.next_due.localeCompare(b.next_due))
}
