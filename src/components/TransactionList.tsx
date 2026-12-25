import type { Account, Category, Recurring, Tx } from '../types'
import type { Currency } from '../lib/currency'
import { ArrowLeftRight, CalendarClock, Pencil, ReceiptText, Repeat, Scale, Trash2 } from 'lucide-react'
import { CategoryTile } from './CategoryIcon'
import { dateLabel, kindLabel, txKindLabel } from '../lib/format'
import { useFinance } from '../state/FinanceContext'
import { splitParts } from '../lib/splits'

export function TransactionList({
  rows,
  accounts,
  categories,
  onEdit,
  onDelete,
  formatAmount,
}: {
  rows: Tx[]
  accounts: Account[]
  categories: Category[]
  onEdit: (t: Tx) => void
  onDelete: (id: string) => void
  formatAmount: (amount: number, currency: Currency) => string
}) {
  const { openReceipt, newEntry } = useFinance()
  if (rows.length === 0) return <div className="empty">Nessun movimento presente.</div>
  return (
    <div className="transaction-list">
      {rows.map(t => {
        const category = t.category_id ? categories.find(c => c.id === t.category_id) : null
        const parts = splitParts(t)
        const categoryLabel =
          parts.length > 1
            ? parts
                .map(p => (p.category_id && categories.find(c => c.id === p.category_id)?.name) || p.category)
                .join(' + ')
            : category?.name || t.category || 'Senza categoria'
        const label = t.description || kindLabel(t.type)
        return (
          <article className="tx" key={t.id}>
            {t.is_adjustment || t.type === 'transfer' ? (
              <div className="tx-icon transfer">{t.is_adjustment ? <Scale size={18} /> : <ArrowLeftRight size={18} />}</div>
            ) : (
              <CategoryTile category={category ?? categories.find(c => !t.category_id && c.name === t.category)} categories={categories} />
            )}
            <div className="tx-main">
              <b>{label}</b>
              <span>
                {t.is_adjustment ? txKindLabel(t) + ' · ' : ''}
                {dateLabel(t.occurred_on)}
                {t.is_adjustment ? '' : ' · ' + categoryLabel}
                {t.source_label ? ' · ' + t.source_label : ''}
                {t.account_id ? ' · ' + (accounts.find(a => a.id === t.account_id)?.name ?? 'Conto') : ''}
                {t.to_account_id ? ' → ' + (accounts.find(a => a.id === t.to_account_id)?.name ?? 'Conto') : ''}
              </span>
            </div>
            <strong className={t.type === 'income' ? 'green' : 'neutral'}>
              {t.type === 'income' ? '+' : t.type === 'expense' ? '−' : ''}
              {formatAmount(
                Number(t.amount),
                accounts.find(a => a.id === t.account_id)?.currency === 'USD' ? 'USD' : (t.currency ?? 'EUR'),
              )}
            </strong>
            <div className="row-actions">
              {t.receipt_path && (
                <button
                  className="icon-btn"
                  onClick={() => openReceipt(t.receipt_path!, label)}
                  title="Vedi scontrino"
                  aria-label={`Vedi scontrino di ${label}`}
                >
                  <ReceiptText size={14} />
                </button>
              )}
              {!t.is_adjustment && (
                <button
                  className="icon-btn repeat-btn"
                  onClick={() =>
                    newEntry({ type: t.type, amount: String(t.amount).replace('.', ','), account_id: t.account_id ?? '', to_account_id: t.to_account_id, category_id: t.category_id, description: t.description })
                  }
                  title="Ripeti oggi"
                  aria-label={`Ripeti oggi ${label}`}
                >
                  <Repeat size={14} />
                </button>
              )}
              {/* Una rettifica si elimina o si rifà con "Allinea saldo", non si modifica. */}
              {!t.is_adjustment && (
                <button
                  className="icon-btn"
                  onClick={() => onEdit(t)}
                  title="Modifica"
                  aria-label={`Modifica movimento ${label}`}
                >
                  <Pencil size={14} />
                </button>
              )}
              <button
                className="icon-btn danger-btn"
                onClick={() => onDelete(t.id)}
                title="Elimina"
                aria-label={`Elimina movimento ${label}`}
              >
                <Trash2 size={14} />
              </button>
            </div>
          </article>
        )
      })}
    </div>
  )
}

export function ScheduledRecurringList({
  rows,
  accounts,
  formatAmount,
}: {
  rows: Array<{ rule: Recurring; occurred_on: string }>
  accounts: Account[]
  formatAmount: (amount: number, currency: Currency) => string
}) {
  return (
    <div className="scheduled-list">
      <h3>Scadenze programmate</h3>
      {rows.map(({ rule, occurred_on }) => (
        <article className="tx scheduled-tx" key={`${rule.id}-${occurred_on}`}>
          <div className={'tx-icon ' + rule.type}>
            <CalendarClock size={18} />
          </div>
          <div className="tx-main">
            <b>{rule.description}</b>
            <span>
              Programmato · {dateLabel(occurred_on)} · {rule.category || 'Senza categoria'}
              {rule.account_id ? ' · ' + (accounts.find(a => a.id === rule.account_id)?.name ?? 'Conto') : ''}
              {rule.to_account_id ? ' → ' + (accounts.find(a => a.id === rule.to_account_id)?.name ?? 'Conto') : ''}
            </span>
          </div>
          <strong className={rule.type === 'income' ? 'green' : rule.type === 'expense' ? 'red' : 'neutral'}>
            {rule.type === 'income' ? '+' : rule.type === 'expense' ? '−' : ''}
            {formatAmount(
              Number(rule.amount),
              accounts.find(a => a.id === rule.account_id)?.currency === 'USD' ? 'USD' : (rule.currency ?? 'EUR'),
            )}
          </strong>
          <span className="scheduled-pill">Programmato</span>
        </article>
      ))}
    </div>
  )
}
