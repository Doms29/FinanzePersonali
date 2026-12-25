import type { Currency } from '../lib/currency'
import type { Recurring, TxType } from '../types'
import { CheckCheck, Pencil, RefreshCw, Trash2 } from 'lucide-react'
import { SettleRecurringDialog } from '../components/SettleRecurringDialog'
import { dateLabel, emptyRecurring, euro, kindLabel } from '../lib/format'
import { settleLabel } from '../lib/recurringSettlement'
import { CategoryOptions, CategoryTile } from '../components/CategoryIcon'
import { endDateForInstalments, instalmentsLeft, monthlyShare, spreadMonths } from '../lib/moneyTools'
import { useFinance } from '../state/FinanceContext'

export function RecurringPage() {
  const {
    accounts,
    categories,
    recurring,
    busy,
    recForm,
    setRecForm,
    editingRec,
    setEditingRec,
    formatAmount,
    accountCurrency,
    saveRecurring,
    editRecurring,
    deleteRecurring,
    generateDue,
    settlingRule,
    setSettlingRule,
    settleRecurring,
  } = useFinance()
  const draft = {
    ...recForm,
    amount: Number(recForm.amount) || 0,
    interval_count: Number(recForm.interval_count) || 1,
    end_date: recForm.end_date || null,
    active: true,
  }
  const left = recForm.type === 'expense' ? instalmentsLeft(draft) : null
  const currency = recForm.account_id ? accountCurrency(recForm.account_id) : recForm.currency
  return (
    <>
      <section className="page-section">
        <div className="page-heading">
          <div>
            <h1>In arrivo</h1>
            <p className="muted">
              Stipendio, affitto, abbonamenti: vengono aggiunti da soli ai movimenti nel giorno previsto. Se qualcosa
              arriva prima, usa “Già ricevuto” o “Già pagato” e non verrà contato due volte.
            </p>
          </div>
          <button className="primary" onClick={() => void generateDue()} disabled={busy}>
            <RefreshCw size={16} /> Controlla ora
          </button>
        </div>
        <div className="two-column">
          <div className="panel">
            <div className="panel-head">
              <h2>{editingRec ? 'Modifica regola' : 'Nuova regola'}</h2>
            </div>
            <form onSubmit={saveRecurring} className="stack-form">
              <label>Descrizione</label>
              <input
                required
                value={recForm.description}
                onChange={e => setRecForm({ ...recForm, description: e.target.value })}
              />
              <div className="form-grid">
                <div className="field">
                  <label>Importo ({recForm.account_id ? accountCurrency(recForm.account_id) : recForm.currency})</label>
                  <input
                    type="number"
                    min="0.01"
                    step="0.01"
                    required
                    value={recForm.amount}
                    onChange={e => setRecForm({ ...recForm, amount: e.target.value })}
                  />
                </div>
                <div className="field">
                  <label>Tipo</label>
                  <select
                    value={recForm.type}
                    onChange={e => setRecForm({ ...recForm, type: e.target.value as TxType })}
                  >
                    <option value="expense">Uscita</option>
                    <option value="income">Entrata</option>
                    <option value="transfer">Giroconto</option>
                  </select>
                </div>
              </div>
              <label>Categoria</label>
              <select value={recForm.category} onChange={e => setRecForm({ ...recForm, category: e.target.value })}>
                <option value="">Senza categoria</option>
                {recForm.category && !categories.some(c => c.name === recForm.category) && <option>{recForm.category}</option>}
                <CategoryOptions categories={categories} type={recForm.type} by="name" />
              </select>
              <label>Conto</label>
              <select
                value={recForm.account_id}
                onChange={e => {
                  const account = accounts.find(a => a.id === e.target.value)
                  setRecForm({
                    ...recForm,
                    account_id: e.target.value,
                    currency: account?.currency === 'USD' ? 'USD' : 'EUR',
                  })
                }}
              >
                <option value="">Nessun conto</option>
                {accounts.map(a => (
                  <option key={a.id} value={a.id}>
                    {a.name} · {a.currency}
                  </option>
                ))}
              </select>
              {!recForm.account_id && (
                <>
                  <label>Valuta del movimento ricorrente</label>
                  <select
                    value={recForm.currency}
                    onChange={e => setRecForm({ ...recForm, currency: e.target.value as Currency })}
                  >
                    <option value="EUR">EUR · Euro</option>
                    <option value="USD">USD · Dollaro USA</option>
                  </select>
                </>
              )}
              {recForm.type === 'transfer' && (
                <>
                  <label>Conto destinazione</label>
                  <select
                    value={recForm.to_account_id}
                    onChange={e => setRecForm({ ...recForm, to_account_id: e.target.value })}
                  >
                    <option value="">Seleziona</option>
                    {accounts
                      .filter(a => a.id !== recForm.account_id)
                      .map(a => (
                        <option key={a.id} value={a.id}>
                          {a.name}
                        </option>
                      ))}
                  </select>
                </>
              )}
              <div className="form-grid">
                <div className="field">
                  <label>Frequenza</label>
                  <select
                    value={recForm.frequency}
                    onChange={e => setRecForm({ ...recForm, frequency: e.target.value as Recurring['frequency'] })}
                  >
                    <option value="weekly">Settimanale</option>
                    <option value="monthly">Mensile</option>
                    <option value="yearly">Annuale</option>
                  </select>
                </div>
                <div className="field">
                  <label>
                    {recForm.frequency === 'weekly'
                      ? 'Ogni quante settimane?'
                      : recForm.frequency === 'monthly'
                        ? 'Ogni quanti mesi?'
                        : 'Ogni quanti anni?'}
                  </label>
                  <input
                    type="number"
                    min="1"
                    max="999"
                    step="1"
                    required
                    value={recForm.interval_count}
                    onChange={e => setRecForm({ ...recForm, interval_count: e.target.value })}
                  />
                </div>
              </div>
              <div className="field">
                <label>Prossima data</label>
                <input
                  type="date"
                  required
                  value={recForm.next_due}
                  onChange={e => setRecForm({ ...recForm, next_due: e.target.value })}
                />
              </div>
              <div className="form-grid">
                {recForm.frequency !== 'weekly' && (
                  <div className="field">
                    <label>Giorno abituale del mese</label>
                    <input
                      type="number"
                      min="1"
                      max="31"
                      value={recForm.day_of_month}
                      onChange={e => setRecForm({ ...recForm, day_of_month: Number(e.target.value) })}
                    />
                  </div>
                )}
                <div className="field">
                  <label>Fine (facoltativa)</label>
                  <input
                    type="date"
                    value={recForm.end_date}
                    onChange={e => setRecForm({ ...recForm, end_date: e.target.value })}
                  />
                </div>
              </div>
              <p className="muted">
                {recForm.frequency === 'weekly'
                  ? 'La “Prossima data” è il giorno del prossimo movimento; i successivi si calcolano da lì.'
                  : 'La “Prossima data” vale solo per la prossima volta; dopo si usa il “Giorno abituale”.'}
                {editingRec ? ' Le modifiche valgono dalle prossime volte: i movimenti già registrati non cambiano.' : ''}
              </p>
              {recForm.type === 'expense' && (
                <div className="field">
                  <label htmlFor="rec-left">Quante rate mancano? (se ha una fine)</label>
                  <input
                    id="rec-left"
                    type="number"
                    min="1"
                    max="600"
                    placeholder="Senza fine"
                    value={left?.count ?? ''}
                    onChange={e =>
                      setRecForm({ ...recForm, end_date: Number(e.target.value) > 0 ? endDateForInstalments(draft, Number(e.target.value)) : '' })
                    }
                  />
                  {left && (
                    <small className="muted">
                      Ultima il {dateLabel(left.last)}, in tutto {euro(left.total, currency)} ancora da pagare.
                    </small>
                  )}
                </div>
              )}
              {recForm.type === 'expense' && spreadMonths(draft) !== null && (
                <label className="check-label">
                  <input type="checkbox" checked={recForm.spread_monthly} onChange={e => setRecForm({ ...recForm, spread_monthly: e.target.checked })} /> Metti da parte {euro(monthlyShare(draft) ?? 0, currency)} al mese (tolti da
                  “Puoi spendere”)
                </label>
              )}
              <label className="check-label">
                <input
                  type="checkbox"
                  checked={recForm.active}
                  onChange={e => setRecForm({ ...recForm, active: e.target.checked })}
                />{' '}
                Attiva (se la togli, la ricorrenza va in pausa)
              </label>
              <div className="form-actions">
                <button className="primary" disabled={busy}>
                  {editingRec ? 'Salva regola' : 'Crea ricorrenza'}
                </button>
                {editingRec && (
                  <button
                    type="button"
                    className="secondary"
                    onClick={() => {
                      setEditingRec(null)
                      setRecForm(emptyRecurring())
                    }}
                  >
                    Annulla
                  </button>
                )}
              </div>
            </form>
          </div>
          <div className="panel">
            <div className="panel-head">
              <h2>Regole configurate ({recurring.length})</h2>
            </div>
            {recurring.map(r => (
              <div className="management-row" key={r.id}>
                <CategoryTile category={categories.find(c => c.name.toLowerCase() === r.category?.toLowerCase())} categories={categories} />
                <div className="grow">
                  <b>
                    {r.description}
                    {!r.active && <span className="scheduled-pill paused-pill">In pausa</span>}
                  </b>
                  <small>
                    {kindLabel(r.type)} ·{' '}
                    {every(r)}{' '}
                    {r.active ? `· Prossima data: ${dateLabel(r.next_due)}` : ''}
                  </small>
                  <small>
                    {r.category ?? 'Senza categoria'} ·{' '}
                    {accounts.find(a => a.id === r.account_id)?.name ?? 'Nessun conto'}
                  </small>
                  <RuleExtra rule={r} />
                </div>
                <strong className={r.type === 'income' ? 'green' : r.type === 'expense' ? 'red' : 'neutral'}>
                  {r.type === 'income' ? '+' : r.type === 'expense' ? '−' : '↔ '}
                  {formatAmount(Number(r.amount), accountCurrency(r.account_id, r.currency))}
                </strong>
                <div className="row-actions">
                  {r.active && (
                    <button
                      className="secondary settle-button"
                      onClick={() => setSettlingRule(r)}
                      disabled={busy}
                      aria-label={`${settleLabel(r.type)}: ${r.description}`}
                    >
                      <CheckCheck size={15} /> {settleLabel(r.type)}
                    </button>
                  )}
                  <button
                    className="icon-btn"
                    onClick={() => editRecurring(r)}
                    aria-label={`Modifica ricorrenza ${r.description}`}
                  >
                    <Pencil size={15} />
                  </button>
                  <button
                    className="icon-btn danger-btn"
                    onClick={() => void deleteRecurring(r.id)}
                    aria-label={`Elimina ricorrenza ${r.description}`}
                  >
                    <Trash2 size={15} />
                  </button>
                </div>
              </div>
            ))}
            {recurring.length === 0 && <div className="empty">Nessuna ricorrenza configurata.</div>}
          </div>
        </div>
      </section>
      {settlingRule && (
        <SettleRecurringDialog
          key={settlingRule.id + settlingRule.next_due}
          rule={settlingRule}
          busy={busy}
          onClose={() => setSettlingRule(null)}
          onSave={settleRecurring}
        />
      )}
    </>
  )
}

/** Rate che mancano e quota da mettere da parte. */
function RuleExtra({ rule }: { rule: Recurring }) {
  const left = instalmentsLeft({ ...rule, active: rule.active })
  const share = rule.active && rule.spread_monthly ? monthlyShare(rule) : null
  const currency = rule.currency === 'USD' ? 'USD' : 'EUR'
  if (!left && share === null) return null
  return (
    <small>
      {left && (left.count === 1 ? 'Ultima rata' : `Mancano ${left.count} rate, ${euro(left.total, currency)} in tutto`)}
      {left && share !== null && ' · '}
      {share !== null && `Da parte ${euro(share, currency)} al mese`}
    </small>
  )
}

function every(r: Recurring): string {
  const n = r.interval_count ?? 1
  const [one, many] = { weekly: ['settimana', 'settimane'], monthly: ['mese', 'mesi'], yearly: ['anno', 'anni'] }[r.frequency]
  return n === 1 ? `Ogni ${one}` : `Ogni ${n} ${many}`
}
