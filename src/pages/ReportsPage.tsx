import { BalanceTrendChart, CategoryComparisonChart, IncomeExpenseChart } from '../TrendCharts'
import { CalendarDays, ChevronDown } from 'lucide-react'
import { CategoryTile, categoryStyle } from '../components/CategoryIcon'
import { Segments } from '../components/EntryWizard'
import { useState } from 'react'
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
    reportGroups,
    monthRecap,
    categories,
  } = useFinance()
  const [type, setType] = useState<'expense' | 'income'>('expense')
  const [open, setOpen] = useState<string | null>(null)
  const groups = hasUnavailableFx ? [] : reportGroups(type)
  const top = Math.max(1, ...groups.map(g => g.amount))
  const recap = monthRecap(reportMonth, n => euro(n, displayCurrency))
  return (
    <>
      <section className="page-section">
        <div className="page-heading">
          <div>
            <h1>Analisi</h1>
            {recap && <p className="muted">{recap}</p>}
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
            <h2>{type === 'expense' ? 'Dove vanno' : 'Da dove arrivano'}</h2>
            <Segments options={[['expense', 'Uscite'], ['income', 'Entrate']]} value={type} onChange={value => { setType(value); setOpen(null) }} label="Tipo" />
          </div>
          {hasUnavailableFx ? (
            <div className="empty">Report sospeso: manca il cambio online.</div>
          ) : groups.length === 0 ? (
            <div className="empty">Nessun dato per questo mese.</div>
          ) : (
            groups.map(g => {
              const category = categories.find(c => c.id === g.id)
              const key = g.id ?? g.name
              const line = (
                <>
                  <CategoryTile category={category} categories={categories} size={34} />
                  <span className="grow">
                    <span className="bar-label">
                      <b>{g.name}</b>
                      <strong>{euro(g.amount, displayCurrency)}</strong>
                    </span>
                    <span className="bar-track">
                      <span style={{ width: `${Math.max(2, (g.amount / top) * 100)}%`, background: categoryStyle(category, categories).color }} />
                    </span>
                  </span>
                  {g.children.length > 0 && <ChevronDown size={17} className={open === key ? 'flip' : ''} />}
                </>
              )
              return (
                <div className="group-row" key={key}>
                  {g.children.length > 0 ? (
                    <button aria-expanded={open === key} onClick={() => setOpen(open === key ? null : key)}>
                      {line}
                    </button>
                  ) : (
                    <div>{line}</div>
                  )}
                  {open === key &&
                    g.children.map(c => (
                      <div className="compact-row child" key={c.name}>
                        <span className="grow">{c.name}</span>
                        <strong>{euro(c.amount, displayCurrency)}</strong>
                      </div>
                    ))}
                </div>
              )
            })
          )}
        </div>
        <div className="trend-heading">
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
