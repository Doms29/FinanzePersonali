import { ArrowDownLeft, ArrowUpRight, Plus, Wallet, WalletCards } from 'lucide-react'
import { BudgetBars } from '../BudgetBars'
import { TransactionList } from '../components/TransactionList'
import { dateLabel, euro, monthNow, today } from '../lib/format'
import { useFinance } from '../state/FinanceContext'

export function OverviewPage() {
  const {
    setTab,
    displayCurrency,
    currencyRate,
    dashboardMonth,
    setDashboardMonth,
    accounts,
    transactions,
    recurring,
    categories,
    busy,
    budgets,
    formatAmount,
    accountCurrency,
    hasUnavailableFx,
    stats,
    forecast,
    spendingAllowance,
    dashboardBudgets,
    dashboardCategories,
    newTransaction,
    editTransaction,
    deleteTransaction,
    generateDue,
  } = useFinance()
  return (
    <>
      <>
        <section className="welcome">
          <div>
            <p className="eyebrow">PANORAMICA</p>
            <h1>Ciao.</h1>
            <p className="muted">Ecco la situazione dei tuoi movimenti.</p>
          </div>
          <span className="cloud-status">Dati sincronizzati</span>
        </section>
        <div className="dashboard-month">
          <label>Mese di riferimento</label>
          <input type="month" value={dashboardMonth} onChange={e => setDashboardMonth(e.target.value || monthNow())} />
        </div>
        <section className="stats">
          <article className="stat balance">
            <div className="stat-head">
              <span>Saldo totale di oggi</span>
              <Wallet size={19} />
            </div>
            <strong>{hasUnavailableFx ? '—' : euro(stats.balance, displayCurrency)}</strong>
            <small>
              {hasUnavailableFx
                ? 'Riepilogo sospeso: manca il cambio di riferimento.'
                : `Saldo iniziale e movimenti fino a oggi · cambio ${currencyRate?.date ?? 'non disponibile'}`}
            </small>
          </article>
          <article className="stat">
            <div className="stat-head">
              <span>Entrate del mese</span>
              <ArrowDownLeft className="green" />
            </div>
            <strong>{hasUnavailableFx ? '—' : euro(stats.income, displayCurrency)}</strong>
            <small>Movimenti registrati · {dashboardMonth}</small>
          </article>
          <article className="stat">
            <div className="stat-head">
              <span>Uscite del mese</span>
              <ArrowUpRight className="red" />
            </div>
            <strong>{hasUnavailableFx ? '—' : euro(stats.expense, displayCurrency)}</strong>
            <small>Movimenti registrati · {dashboardMonth}</small>
          </article>
        </section>
        {dashboardMonth === monthNow() && forecast && (
          <section className="panel forecast-panel" aria-labelledby="forecast-title">
            {spendingAllowance && (
              <div className={`spending-allowance ${spendingAllowance.amount < 0 ? 'is-negative' : ''}`}>
                <div>
                  <p className="eyebrow">PER LE SPESE QUOTIDIANE</p>
                  <h2>Puoi spendere</h2>
                  <p>
                    Fino alla prossima entrata prevista: {spendingAllowance.nextIncomeDescription || 'entrata'}, il{' '}
                    {dateLabel(spendingAllowance.nextIncomeDate)}.
                  </p>
                </div>
                <strong>
                  {spendingAllowance.amount < 0
                    ? `−${euro(Math.abs(spendingAllowance.amount), displayCurrency)}`
                    : euro(spendingAllowance.amount, displayCurrency)}
                </strong>
                <small>
                  {spendingAllowance.amount < 0
                    ? 'Le scadenze previste superano il saldo di oggi.'
                    : 'Dopo aver messo da parte le uscite previste fino a quella data.'}
                </small>
              </div>
            )}
            <div className="forecast-heading">
              <div>
                <p className="eyebrow">STIMA DI FINE MESE</p>
                <h2 id="forecast-title">Saldo previsto a fine mese</h2>
                <p className="muted">Dopo le ricorrenze e i movimenti futuri registrati.</p>
              </div>
              <strong className={forecast.endingBalance < 0 ? 'red' : 'green'}>
                {euro(forecast.endingBalance, displayCurrency)}
              </strong>
            </div>
            <div className="forecast-summary">
              <span>
                Saldo totale di oggi <b>{euro(forecast.currentBalance, displayCurrency)}</b>
              </span>
              <span>
                Entrate previste <b className="green">+{euro(forecast.projectedIncome, displayCurrency)}</b>
              </span>
              <span>
                Uscite previste <b className="red">−{euro(forecast.projectedExpense, displayCurrency)}</b>
              </span>
              <span>
                Variazione{' '}
                <b className={forecast.monthlyNet < 0 ? 'red' : 'green'}>
                  {forecast.monthlyNet < 0 ? '−' : '+'}
                  {euro(Math.abs(forecast.monthlyNet), displayCurrency)}
                </b>
              </span>
            </div>
            {forecast.points.length > 0 ? (
              <>
                <h3 className="forecast-subtitle">Come cambia il saldo alle prossime scadenze</h3>
                <div className="forecast-list">
                  {forecast.points.map(point => (
                    <div className="forecast-row" key={point.date}>
                      <div>
                        <b>{dateLabel(point.date)}</b>
                        <small>
                          {point.items
                            .map(
                              item =>
                                `${item.description} ${item.type === 'income' ? '+' : '−'}${euro(item.amount, displayCurrency)}`,
                            )
                            .join(' · ')}
                        </small>
                      </div>
                      <strong className={point.balance < 0 ? 'red' : 'neutral'}>
                        {euro(point.balance, displayCurrency)}
                      </strong>
                    </div>
                  ))}
                </div>
              </>
            ) : (
              <div className="empty small-empty">Nessuna scadenza futura per questo mese.</div>
            )}
            <p className="forecast-note">
              La previsione considera solo le ricorrenze e i movimenti già registrati. Le spese quotidiane o non
              inserite non sono incluse.
            </p>
          </section>
        )}
        {budgets.length > 0 && (
          <section className="panel budget-panel" aria-labelledby="budget-title">
            <div className="panel-head">
              <div>
                <p className="eyebrow">CONTROLLO SPESE · {dashboardMonth}</p>
                <h2 id="budget-title">Budget del mese</h2>
              </div>
              <button className="text-button" onClick={() => setTab('categories')}>
                Gestisci
              </button>
            </div>
            <BudgetBars rows={dashboardBudgets} />
          </section>
        )}
        <section className="split-section">
          <div className="panel">
            <div className="panel-head">
              <div>
                <p className="eyebrow">PATRIMONIO</p>
                <h2>Conti</h2>
              </div>
              <button className="text-button" onClick={() => setTab('accounts')}>
                Tutti i conti
              </button>
            </div>
            {accounts.length === 0 ? (
              <div className="empty small-empty">Nessun conto. Importa il vecchio database o creane uno.</div>
            ) : (
              accounts.map(a => (
                <div className="account-row" key={a.id}>
                  <div className="account-icon">
                    <WalletCards size={18} />
                  </div>
                  <div className="grow">
                    <b>{a.name}</b>
                    <small>Saldo iniziale {euro(Number(a.opening_balance), a.currency)}</small>
                  </div>
                  <strong>
                    {formatAmount(
                      Number(a.opening_balance) +
                        transactions
                          .filter(t => t.occurred_on <= today())
                          .reduce(
                            (v, t) =>
                              v +
                              (t.account_id === a.id
                                ? t.type === 'income'
                                  ? Number(t.amount)
                                  : -Number(t.amount)
                                : 0) +
                              (t.type === 'transfer' && t.to_account_id === a.id ? Number(t.amount) : 0),
                            0,
                          ),
                      a.currency === 'USD' ? 'USD' : 'EUR',
                    )}
                  </strong>
                </div>
              ))
            )}
          </div>
          <div className="panel">
            <div className="panel-head">
              <div>
                <p className="eyebrow">RICORRENZE</p>
                <h2>Prossime entrate e uscite</h2>
              </div>
              <button className="text-button" onClick={() => setTab('recurring')}>
                Gestisci
              </button>
            </div>
            {recurring
              .filter(r => r.active)
              .slice(0, 5)
              .map(r => (
                <div className="compact-row" key={r.id}>
                  <div>
                    <b>{r.description}</b>
                    <small>
                      {dateLabel(r.next_due)} · {r.category ?? 'Senza categoria'}
                    </small>
                  </div>
                  <strong className={r.type === 'income' ? 'green' : r.type === 'expense' ? 'red' : 'neutral'}>
                    {r.type === 'income' ? '+' : r.type === 'expense' ? '−' : '↔ '}
                    {formatAmount(Number(r.amount), accountCurrency(r.account_id, r.currency))}
                  </strong>
                </div>
              ))}
            {recurring.filter(r => r.active).length === 0 && (
              <div className="empty small-empty">Nessuna ricorrenza attiva.</div>
            )}
            <button
              className="secondary full-width"
              onClick={() => void generateDue()}
              disabled={busy || !recurring.some(r => r.active && r.next_due <= today())}
            >
              Controlla ora
            </button>
          </div>
          <div className="panel">
            <div className="panel-head">
              <div>
                <p className="eyebrow">ANALISI MENSILE</p>
                <h2>Uscite per categoria</h2>
              </div>
              <button className="text-button" onClick={() => setTab('reports')}>
                Report
              </button>
            </div>
            {hasUnavailableFx ? (
              <div className="empty small-empty">
                Riepilogo temporaneamente sospeso: il cambio online non è disponibile.
              </div>
            ) : dashboardCategories.length === 0 ? (
              <div className="empty small-empty">Nessuna uscita per {dashboardMonth}.</div>
            ) : (
              dashboardCategories.slice(0, 8).map(([name, value]) => (
                <div className="compact-row" key={name}>
                  <b>{name}</b>
                  <strong className="red">{euro(value, displayCurrency)}</strong>
                </div>
              ))
            )}
          </div>
        </section>
        <section className="panel recent-panel">
          <div className="panel-head">
            <div>
              <p className="eyebrow">ULTIMA ATTIVITÀ</p>
              <h2>Movimenti recenti</h2>
            </div>
            <button
              className="primary"
              onClick={() => {
                newTransaction()
                setTab('transactions')
              }}
            >
              <Plus size={17} /> Nuovo movimento
            </button>
          </div>
          <TransactionList
            rows={transactions.slice(0, 6)}
            accounts={accounts}
            categories={categories}
            onEdit={editTransaction}
            onDelete={deleteTransaction}
            formatAmount={formatAmount}
          />
          {transactions.length === 0 && <div className="empty">Nessun movimento presente.</div>}
        </section>
      </>
    </>
  )
}
