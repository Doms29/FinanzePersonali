import type { Currency } from '../lib/currency'
import { BudgetBars } from '../BudgetBars'
import { mainCategory } from '../lib/categoryTree'
import { useFinance } from '../state/FinanceContext'

export function BudgetsPage() {
  const { categories, busy, budgets, emptyBudget, budgetForm, setBudgetForm, editingBudget, setEditingBudget, currentBudgets, budgetCategories, saveBudget, editBudget, deleteBudget } = useFinance()
  return (
    <>
      <section className="page-section">
        <div className="page-heading">
          <h1>Budget</h1>
        </div>
        <div className="two-column budget-manage">
          <div className="panel">
            <div className="panel-head">
              <div>
                <h2>{editingBudget ? 'Modifica budget' : 'Nuovo budget mensile'}</h2>
              </div>
            </div>
            <form className="stack-form" onSubmit={saveBudget}>
              <label htmlFor="budget-category">Categoria di uscita</label>
              <select
                id="budget-category"
                value={budgetForm.category_id}
                disabled={!!editingBudget}
                onChange={e => setBudgetForm({ ...budgetForm, category_id: e.target.value })}
              >
                <option value="">Scegli una categoria</option>
                {budgetCategories
                  .filter(c => c.id === budgetForm.category_id || !budgets.some(b => b.category_id === c.id))
                  .map(c => (
                    <option key={c.id} value={c.id}>
                      {c.parent_id ? `${mainCategory(categories, c.id)?.name} › ${c.name}` : c.name}
                    </option>
                  ))}
              </select>
              <div className="form-grid">
                <div className="field">
                  <label htmlFor="budget-amount">Limite mensile</label>
                  <input
                    id="budget-amount"
                    type="text"
                    inputMode="decimal"
                    autoComplete="off"
                    placeholder="Es. 300"
                    value={budgetForm.amount}
                    onChange={e => setBudgetForm({ ...budgetForm, amount: e.target.value })}
                  />
                </div>
                <div className="field">
                  <label htmlFor="budget-currency">Valuta</label>
                  <select
                    id="budget-currency"
                    value={budgetForm.currency}
                    onChange={e => setBudgetForm({ ...budgetForm, currency: e.target.value as Currency })}
                  >
                    <option value="EUR">EUR · Euro</option>
                    <option value="USD">USD · Dollaro USA</option>
                  </select>
                </div>
              </div>
              <p className="muted budget-note">
                Una categoria principale conta anche le sue sottocategorie. La barra diventa arancione all’80% e rossa quando lo superi.
              </p>
              <div className="form-actions">
                <button className="primary" disabled={busy || budgetCategories.length === 0}>
                  {editingBudget ? 'Salva budget' : 'Crea budget'}
                </button>
                {editingBudget && (
                  <button
                    type="button"
                    className="secondary"
                    onClick={() => {
                      setEditingBudget(null)
                      setBudgetForm(emptyBudget())
                    }}
                  >
                    Annulla
                  </button>
                )}
              </div>
              {budgetCategories.length === 0 && <p className="muted">Crea prima una categoria di uscita.</p>}
            </form>
          </div>
          <div className="panel">
            <div className="panel-head">
              <div>
                <h2>Budget attivi ({budgets.length})</h2>
              </div>
            </div>
            {currentBudgets.length === 0 ? (
              <div className="empty small-empty">
                Nessun budget. Creane uno per tenere sotto controllo una categoria di spesa.
              </div>
            ) : (
              <BudgetBars rows={currentBudgets} onEdit={editBudget} onDelete={deleteBudget} />
            )}
          </div>
        </div>
      </section>
    </>
  )
}
