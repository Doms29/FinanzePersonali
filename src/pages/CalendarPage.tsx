import { CalendarDays } from 'lucide-react'
import { ScheduledRecurringList, TransactionList } from '../components/TransactionList'
import { monthNow } from '../lib/format'
import { useFinance } from '../state/FinanceContext'

export function CalendarPage() {
  const {
    setTab,
    calendarMonth,
    setCalendarMonth,
    accounts,
    categories,
    formatAmount,
    editTransaction,
    deleteTransaction,
    calendarTransactions,
    scheduledOccurrences,
  } = useFinance()
  return (
    <>
      <section className="page-section">
        <div className="page-heading">
          <div>
            <p className="eyebrow">PIANIFICAZIONE</p>
            <h1>Scadenze e calendario</h1>
            <p className="muted">Movimenti registrati e scadenze ricorrenti previste nel mese selezionato.</p>
          </div>
          <div className="month-picker">
            <CalendarDays size={17} />
            <input
              type="month"
              aria-label="Mese da visualizzare"
              value={calendarMonth}
              onChange={e => setCalendarMonth(e.target.value || monthNow())}
            />
          </div>
        </div>
        <div className="panel list-panel">
          <div className="panel-head">
            <h2>
              {calendarTransactions.length} movimenti registrati · {scheduledOccurrences.length} scadenze programmate
            </h2>
            <button className="secondary" onClick={() => setTab('transactions')}>
              Apri registro
            </button>
          </div>
          {calendarTransactions.length > 0 && (
            <TransactionList
              rows={calendarTransactions.sort((a, b) => a.occurred_on.localeCompare(b.occurred_on))}
              accounts={accounts}
              categories={categories}
              onEdit={editTransaction}
              onDelete={deleteTransaction}
              formatAmount={formatAmount}
            />
          )}
          {scheduledOccurrences.length > 0 && (
            <ScheduledRecurringList rows={scheduledOccurrences} accounts={accounts} formatAmount={formatAmount} />
          )}
          {calendarTransactions.length === 0 && scheduledOccurrences.length === 0 && (
            <div className="empty">Nessun movimento o scadenza programmata questo mese.</div>
          )}
        </div>
      </section>
    </>
  )
}
