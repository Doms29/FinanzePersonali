import type { ReactNode } from 'react'
import { Banknote, ChartColumn, Plus, Sparkles, WalletCards, X } from 'lucide-react'
import { AffordDialog } from '../components/AffordDialog'
import { AlignBalance } from '../components/AlignBalanceDialog'
import { BudgetBars } from '../BudgetBars'
import { CategoryTile } from '../components/CategoryIcon'
import { TransactionList } from '../components/TransactionList'
import { calculateAccountBalance } from '../lib/accountBalance'
import { dateLabel, euro, monthNow, today } from '../lib/format'
import { perDay } from '../lib/moneyTools'
import { previousMonth } from '../lib/trends'
import { useFinance } from '../state/FinanceContext'
import { useState } from 'react'

const monthName = (month: string) => new Date(month + '-15T12:00:00').toLocaleDateString('it-IT', { month: 'long' })

export function OverviewPage() {
  const app = useFinance()
  const { setTab, displayCurrency, accounts, transactions, recurring, categories, hasUnavailableFx, stats, forecast, spendingAllowance: allowance, currentBudgets, formatAmount, accountCurrency } = app
  const [affording, setAffording] = useState(false)
  const show = (n: number) => euro(n, displayCurrency)
  const balanceOf = (a: (typeof accounts)[number]) => calculateAccountBalance(a.id, a.opening_balance, transactions, today())
  const cash = app.cashAccount
  const loose = transactions.filter(t => t.type !== 'transfer' && !t.is_adjustment && !t.category_id && !t.category).length
  const last = previousMonth(monthNow())
  const recap = Number(today().slice(8)) <= 7 && !app.dismissed.includes('recap_' + last) ? app.monthRecap(last, show) : null
  const due = recurring.filter(r => r.active).slice(0, 4)
  return (
    <>
      <section className="home-top">
        <div className={`spending-allowance hero ${allowance && allowance.amount < 0 ? 'is-negative' : ''}`}>
          {allowance ? (
            <>
              <span>Puoi spendere fino al {dateLabel(allowance.nextIncomeDate)}</span>
              <strong>{show(allowance.amount)}</strong>
              {allowance.amount > 0 && <b>{show(perDay(allowance.amount, today(), allowance.nextIncomeDate))} al giorno</b>}
              <small>
                {allowance.reservedExpenses + allowance.setAside > 0 && `Già tolti ${show(allowance.reservedExpenses + allowance.setAside)} di spese previste. `}
                Sui conti hai {show(stats.balance)}.
              </small>
              <button className="secondary" onClick={() => setAffording(true)}>
                Me lo posso permettere?
              </button>
            </>
          ) : (
            <>
              <span>Sui tuoi conti</span>
              <strong>{hasUnavailableFx ? '—' : show(stats.balance)}</strong>
              <small>{hasUnavailableFx ? 'Manca il cambio online per sommare euro e dollari.' : 'Aggiungi lo stipendio per sapere quanto puoi spendere fino al prossimo.'}</small>
              {!hasUnavailableFx && (
                <button className="secondary" onClick={() => setTab('recurring')}>
                  Aggiungi lo stipendio
                </button>
              )}
            </>
          )}
        </div>
        <div className="home-accounts">
          {accounts.map(a => (
            <button className="panel account-tile" key={a.id} onClick={() => app.setAligningAccount(a)} title="Controlla il saldo">
              <span>{a.name}</span>
              <strong>{euro(balanceOf(a), a.currency)}</strong>
            </button>
          ))}
          <div className="chips">
            {app.withdraw && (
              <button className="chip" onClick={app.withdraw}>
                <Banknote size={15} /> Prelievo
              </button>
            )}
            <button className="chip" onClick={() => setTab('accounts')}>
              <WalletCards size={15} /> {accounts.length ? 'Gestisci i conti' : 'Aggiungi un conto'}
            </button>
          </div>
        </div>
      </section>

      {cash && app.cashCheckDue && (
        <Tip icon={<Banknote size={20} />} title={`Hai ancora ${euro(balanceOf(cash), cash.currency)} in contanti?`}>
          <button className="primary" onClick={app.markCashChecked}>
            Sì
          </button>
          <button className="secondary" onClick={() => app.setAligningAccount(cash)}>
            No
          </button>
        </Tip>
      )}
      {loose >= 3 && !app.dismissed.includes('organize') && (
        <Tip icon={<Sparkles size={20} />} title={`${loose} movimenti senza categoria`} text="Ti propongo categorie e sottocategorie: decidi tu." onClose={() => app.dismiss('organize')}>
          <button className="secondary" onClick={() => setTab('categories')}>
            Guarda
          </button>
        </Tip>
      )}
      {recap && (
        <Tip icon={<ChartColumn size={20} />} title={`Com’è andato ${monthName(last)}`} text={recap} onClose={() => app.dismiss('recap_' + last)}>
          <button className="secondary" onClick={() => { app.setReportMonth(last); setTab('reports') }}>
            Apri
          </button>
        </Tip>
      )}

      <section className="home-columns">
        <div className="panel">
          <Head title="In arrivo" action="Vedi tutto" onAction={() => setTab('recurring')} />
          {due.map(r => (
            <div className="compact-row" key={r.id}>
              <CategoryTile category={categories.find(c => c.name.toLowerCase() === r.category?.toLowerCase())} categories={categories} />
              <div className="grow">
                <b>{r.description}</b>
                <small>{dateLabel(r.next_due)}</small>
              </div>
              <strong className={r.type === 'income' ? 'green' : 'neutral'}>
                {r.type === 'income' ? '+' : r.type === 'expense' ? '−' : ''}
                {formatAmount(Number(r.amount), accountCurrency(r.account_id, r.currency))}
              </strong>
            </div>
          ))}
          {due.length === 0 && <div className="empty small-empty">Aggiungi stipendio, rate e abbonamenti: si registrano da soli.</div>}
          {forecast && forecast.points.length > 0 && (
            <p className="muted">
              A fine mese avrai circa <b>{show(forecast.endingBalance)}</b>, senza contare le spese di ogni giorno.
            </p>
          )}
        </div>
        {currentBudgets.length > 0 && (
          <div className="panel">
            <Head title="Budget del mese" action="Vedi tutto" onAction={() => setTab('budgets')} />
            <BudgetBars rows={currentBudgets.slice(0, 4)} />
          </div>
        )}
        <div className="panel wide">
          <Head title="Ultimi movimenti" action="Vedi tutti" onAction={() => setTab('transactions')} />
          {transactions.length ? (
            <TransactionList rows={transactions.filter(t => t.occurred_on <= today()).slice(0, 6)} accounts={accounts} categories={categories} onEdit={app.editTransaction} onDelete={app.deleteTransaction} formatAmount={formatAmount} />
          ) : (
            <div className="empty">
              <button className="primary" onClick={() => app.newEntry()}>
                <Plus size={17} /> Registra il primo
              </button>
            </div>
          )}
        </div>
      </section>
      {affording && allowance && <AffordDialog available={allowance.amount} next={allowance.nextIncomeDate} onClose={() => setAffording(false)} />}
      <AlignBalance />
    </>
  )
}

export function Head({ title, action, onAction }: { title: string; action?: string; onAction?: () => void }) {
  return (
    <div className="panel-head">
      <h2>{title}</h2>
      {action && (
        <button className="text-button" onClick={onAction}>
          {action}
        </button>
      )}
    </div>
  )
}

function Tip({ icon, title, text, onClose, children }: { icon: ReactNode; title: string; text?: string; onClose?: () => void; children: ReactNode }) {
  return (
    <section className="panel tip">
      <span className="account-icon">{icon}</span>
      <div className="grow">
        <b>{title}</b>
        {text && <small>{text}</small>}
      </div>
      <div className="tip-actions">{children}</div>
      {onClose && (
        <button className="icon-btn" onClick={onClose} aria-label="Nascondi">
          <X size={16} />
        </button>
      )}
    </section>
  )
}
