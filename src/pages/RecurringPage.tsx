import type { Currency } from '../lib/currency'
import type { Recurring, TxType } from '../types'
import { Pencil, RefreshCw, Trash2 } from 'lucide-react'
import { dateLabel, emptyRecurring, kindLabel } from '../lib/format'
import { useFinance } from '../state/FinanceContext'

export function RecurringPage() {
  const {
    accounts,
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
  } = useFinance()
  return (
    <>
      <section className="page-section">
        <div className="page-heading">
          <div>
            <p className="eyebrow">PIANIFICAZIONE</p>
            <h1>Movimenti ricorrenti</h1>
            <p className="muted">
              Regole settimanali, mensili o annuali con intervallo personalizzabile. I movimenti vengono creati quando
              generi le ricorrenze.
            </p>
          </div>
          <button className="primary" onClick={() => void generateDue()} disabled={busy}>
            <RefreshCw size={16} /> Genera ricorrenze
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
              <input value={recForm.category} onChange={e => setRecForm({ ...recForm, category: e.target.value })} />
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
                <label>Prossima ricorrenza</label>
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
                    <label>Giorno del mese</label>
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
              <label className="check-label">
                <input
                  type="checkbox"
                  checked={recForm.active}
                  onChange={e => setRecForm({ ...recForm, active: e.target.checked })}
                />{' '}
                Regola attiva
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
                <div className="grow">
                  <b>{r.description}</b>
                  <small>
                    {kindLabel(r.type)} ·{' '}
                    {r.frequency === 'weekly'
                      ? `Ogni ${r.interval_count ?? 1} settiman${(r.interval_count ?? 1) === 1 ? 'a' : 'e'}`
                      : r.frequency === 'monthly'
                        ? `Ogni ${r.interval_count ?? 1} mes${(r.interval_count ?? 1) === 1 ? 'e' : 'i'}`
                        : `Ogni ${r.interval_count ?? 1} ann${(r.interval_count ?? 1) === 1 ? 'o' : 'i'}`}{' '}
                    · Prossima ricorrenza: {dateLabel(r.next_due)}
                  </small>
                  <small>
                    {r.category ?? 'Senza categoria'} ·{' '}
                    {accounts.find(a => a.id === r.account_id)?.name ?? 'Nessun conto'}
                  </small>
                </div>
                <strong className={r.type === 'income' ? 'green' : 'red'}>
                  {formatAmount(Number(r.amount), accountCurrency(r.account_id, r.currency))}
                </strong>
                <div className="row-actions">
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
    </>
  )
}
