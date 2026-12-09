import type { Currency } from '../lib/currency'
import { Pencil, Plus, Trash2 } from 'lucide-react'
import { dateLabel, emptyGoal } from '../lib/format'
import { useFinance } from '../state/FinanceContext'

export function GoalsPage() {
  const {
    goals,
    busy,
    goalForm,
    setGoalForm,
    editingGoal,
    setEditingGoal,
    formatAmount,
    saveGoal,
    editGoal,
    addGoalSaving,
    deleteGoal,
  } = useFinance()
  return (
    <>
      <section className="page-section">
        <div className="page-heading">
          <div>
            <p className="eyebrow">RISPARMIO</p>
            <h1>Obiettivi</h1>
            <p className="muted">Monitora i traguardi e l'avanzamento dei risparmi.</p>
          </div>
        </div>
        <div className="two-column">
          <div className="panel">
            <div className="panel-head">
              <h2>{editingGoal ? 'Modifica obiettivo' : 'Nuovo obiettivo'}</h2>
            </div>
            <form onSubmit={saveGoal} className="stack-form">
              <label>Nome</label>
              <input
                required
                value={goalForm.name}
                onChange={e => setGoalForm({ ...goalForm, name: e.target.value })}
                placeholder="Es. Fondo emergenza"
              />
              <label>Valuta obiettivo</label>
              <select
                value={goalForm.currency}
                onChange={e => setGoalForm({ ...goalForm, currency: e.target.value as Currency })}
              >
                <option value="EUR">EUR · Euro</option>
                <option value="USD">USD · Dollaro USA</option>
              </select>
              <div className="form-grid">
                <div className="field">
                  <label>Importo obiettivo ({goalForm.currency})</label>
                  <input
                    required
                    type="number"
                    min="0.01"
                    step="0.01"
                    value={goalForm.target_amount}
                    onChange={e => setGoalForm({ ...goalForm, target_amount: e.target.value })}
                  />
                </div>
                <div className="field">
                  <label>Già risparmiato ({goalForm.currency})</label>
                  <input
                    type="number"
                    min="0"
                    step="0.01"
                    value={goalForm.current_amount}
                    onChange={e => setGoalForm({ ...goalForm, current_amount: e.target.value })}
                  />
                </div>
              </div>
              <label>Data obiettivo</label>
              <input
                type="date"
                value={goalForm.target_date}
                onChange={e => setGoalForm({ ...goalForm, target_date: e.target.value })}
              />
              <label>Note</label>
              <textarea
                rows={3}
                value={goalForm.notes}
                onChange={e => setGoalForm({ ...goalForm, notes: e.target.value })}
              />
              <div className="form-actions">
                <button className="primary" disabled={busy}>
                  {editingGoal ? 'Salva obiettivo' : 'Crea obiettivo'}
                </button>
                {editingGoal && (
                  <button
                    type="button"
                    className="secondary"
                    onClick={() => {
                      setEditingGoal(null)
                      setGoalForm(emptyGoal())
                    }}
                  >
                    Annulla
                  </button>
                )}
              </div>
            </form>
          </div>
          <div className="goal-list">
            {goals.map(g => {
              const pct = Math.min(100, Math.max(0, (Number(g.current_amount) / Number(g.target_amount)) * 100))
              return (
                <article className="panel goal-card" key={g.id}>
                  <div className="panel-head">
                    <div>
                      <p className="eyebrow">OBIETTIVO</p>
                      <h2>{g.name}</h2>
                    </div>
                    <div className="row-actions">
                      <button
                        className="icon-btn"
                        onClick={() => editGoal(g)}
                        title="Modifica"
                        aria-label={`Modifica obiettivo ${g.name}`}
                      >
                        <Pencil size={15} />
                      </button>
                      <button
                        className="icon-btn"
                        onClick={event => addGoalSaving(g, event.currentTarget)}
                        title="Aggiungi quota"
                        aria-label={`Aggiungi quota a ${g.name}`}
                      >
                        <Plus size={15} />
                      </button>
                      <button
                        className="icon-btn danger-btn"
                        onClick={() => void deleteGoal(g.id)}
                        title="Elimina"
                        aria-label={`Elimina obiettivo ${g.name}`}
                      >
                        <Trash2 size={15} />
                      </button>
                    </div>
                  </div>
                  <div className="goal-amounts">
                    <strong>{formatAmount(Number(g.current_amount), g.currency ?? 'EUR')}</strong>
                    <span>di {formatAmount(Number(g.target_amount), g.currency ?? 'EUR')}</span>
                  </div>
                  <div className="progress">
                    <span style={{ width: pct + '%' }} />
                  </div>
                  <div className="goal-foot">
                    <span>{pct.toFixed(0)}% completato</span>
                    <span>{g.target_date ? dateLabel(g.target_date) : 'Senza scadenza'}</span>
                  </div>
                  {g.notes && <p className="muted">{g.notes}</p>}
                </article>
              )
            })}
            {goals.length === 0 && <div className="empty">Nessun obiettivo di risparmio. Creane uno per iniziare.</div>}
          </div>
        </div>
      </section>
    </>
  )
}
