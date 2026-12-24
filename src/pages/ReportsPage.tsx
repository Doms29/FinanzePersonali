import { BalanceTrendChart, CategoryComparisonChart, IncomeExpenseChart } from '../TrendCharts'
import { CalendarDays } from 'lucide-react'
import { euro } from '../lib/format'
import { monthLabel, previousMonth } from '../lib/trends'
import { useFinance } from '../state/FinanceContext'

export function ReportsPage() {
  const {
    displayCurrency,
    reportMonth,
    setReportMonth,
    hasUnavailableFx,
    trendBalances,
    trendTotals,
    trendEnd,
    trendCategories,
    reportIncome,
    reportExpense,
    categoryTotals,
  } = useFinance()
  return (
    <>
      <section className="page-section">
        <div className="page-heading">
          <div>
            <p className="eyebrow">ANALISI</p>
            <h1>Report</h1>
            <p className="muted">Riepilogo mensile delle entrate, uscite e categorie.</p>
          </div>
          <div className="month-picker">
            <CalendarDays size={17} />
            <input type="month" value={reportMonth} onChange={e => setReportMonth(e.target.value)} />
          </div>
        </div>
        <section className="stats report-stats">
          <article className="stat">
            <div className="stat-head">Entrate del mese</div>
            <strong className="green">{hasUnavailableFx ? '—' : euro(reportIncome, displayCurrency)}</strong>
          </article>
          <article className="stat">
            <div className="stat-head">Uscite del mese</div>
            <strong className="red">{hasUnavailableFx ? '—' : euro(reportExpense, displayCurrency)}</strong>
          </article>
          <article className="stat balance">
            <div className="stat-head">Differenza</div>
            <strong>{hasUnavailableFx ? '—' : euro(reportIncome - reportExpense, displayCurrency)}</strong>
          </article>
        </section>
        <div className="panel report-panel">
          <div className="panel-head">
            <h2>Entrate e uscite per categoria</h2>
            <span className="muted">Entrate positive, uscite negative</span>
          </div>
          {hasUnavailableFx ? (
            <div className="empty">Report temporaneamente sospeso: il cambio online non è disponibile.</div>
          ) : categoryTotals.length === 0 ? (
            <div className="empty">Nessun dato per questo mese.</div>
          ) : (
            categoryTotals.map(([name, total]) => (
              <div className="bar-row" key={name}>
                <div className="bar-label">
                  <b>{name}</b>
                  <strong className={total >= 0 ? 'green' : 'red'}>{euro(total, displayCurrency)}</strong>
                </div>
                <div className="bar-track">
                  <span
                    className={total >= 0 ? 'positive' : 'negative'}
                    style={{
                      width:
                        Math.max(2, (Math.abs(total) / Math.max(1, ...categoryTotals.map(x => Math.abs(x[1])))) * 100) +
                        '%',
                    }}
                  />
                </div>
              </div>
            ))
          )}
        </div>
        <div className="trend-heading">
          <p className="eyebrow">ANDAMENTO</p>
          <h2>Ultimi 12 mesi fino a {monthLabel(trendEnd)}</h2>
          <p className="muted">
            Importi in {displayCurrency}. Passa il mouse o usa le frecce sui grafici per leggere i valori.
          </p>
        </div>
        {hasUnavailableFx ? (
          <div className="panel empty">
            Grafici temporaneamente sospesi: il cambio online non è disponibile per convertire tutte le valute.
          </div>
        ) : (
          <>
            <div className="panel trend-panel">
              <div className="panel-head">
                <div>
                  <h2>Saldo a fine mese</h2>
                  <p className="muted">
                    Saldi iniziali dei conti più i movimenti registrati fino all’ultimo giorno del mese.
                  </p>
                </div>
              </div>
              <BalanceTrendChart rows={trendBalances} currency={displayCurrency} />
            </div>
            <div className="panel trend-panel">
              <div className="panel-head">
                <div>
                  <h2>Entrate e uscite</h2>
                  <p className="muted">Totale per mese, giroconti esclusi.</p>
                </div>
              </div>
              <IncomeExpenseChart rows={trendTotals} currency={displayCurrency} />
            </div>
            <div className="panel trend-panel">
              <div className="panel-head">
                <div>
                  <h2>Uscite per categoria</h2>
                  <p className="muted">
                    {monthLabel(trendEnd)} rispetto a {monthLabel(previousMonth(trendEnd))}.
                  </p>
                </div>
              </div>
              {trendCategories.length === 0 ? (
                <div className="empty small-empty">Nessuna uscita in questi due mesi.</div>
              ) : (
                <CategoryComparisonChart
                  rows={trendCategories}
                  month={trendEnd}
                  previous={previousMonth(trendEnd)}
                  currency={displayCurrency}
                />
              )}
            </div>
          </>
        )}
      </section>
    </>
  )
}
