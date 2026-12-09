import type { Currency } from '../lib/currency'
import { BudgetBars } from '../BudgetBars'
import { Trash2 } from 'lucide-react'
import { useFinance } from '../state/FinanceContext'

export function CategoriesPage() {
  const {
    categories,
    busy,
    categoryForm,
    setCategoryForm,
    budgets,
    emptyBudget,
    budgetForm,
    setBudgetForm,
    editingBudget,
    setEditingBudget,
    currentBudgets,
    budgetCategories,
    addCategory,
    saveBudget,
    editBudget,
    deleteBudget,
    deleteCategory,
  } = useFinance()
  return (
    <>
      <section className="page-section">
        <div className="page-heading">
          <div>
            <p className="eyebrow">ORGANIZZAZIONE</p>
            <h1>Categorie</h1>
            <p className="muted">
              Le categorie possono essere assegnate ai movimenti. La personalizzazione di colori e icone non è ancora
              disponibile.
            </p>
          </div>
        </div>
        <div className="two-column">
          <div className="panel">
            <div className="panel-head">
              <h2>Nuova categoria</h2>
            </div>
            <form className="stack-form" onSubmit={addCategory}>
              <label>Nome</label>
              <input
                required
                value={categoryForm.name}
                onChange={e => setCategoryForm({ ...categoryForm, name: e.target.value })}
                placeholder="Es. Trasporti"
              />
              <label>Ambito</label>
              <select
                value={categoryForm.kind}
                onChange={e => setCategoryForm({ ...categoryForm, kind: e.target.value })}
              >
                <option value="both">Entrate e uscite</option>
                <option value="income">Entrate</option>
                <option value="expense">Uscite</option>
                <option value="transfer">Giroconti</option>
              </select>
              <button className="primary">Aggiungi categoria</button>
            </form>
          </div>
          <div className="panel">
            <div className="panel-head">
              <h2>Categorie disponibili ({categories.length})</h2>
            </div>
            <div className="category-list">
              {categories.map(c => (
                <div className="management-row" key={c.id}>
                  <span className="category-dot" style={{ background: c.color }} />
                  <div className="grow">
                    <b>{c.name}</b>
                    <small>
                      {c.kind === 'both'
                        ? 'Entrate e uscite'
                        : c.kind === 'income'
                          ? 'Entrate'
                          : c.kind === 'expense'
                            ? 'Uscite'
                            : 'Giroconti'}
                    </small>
                  </div>
                  <button
                    className="icon-btn danger-btn"
                    onClick={() => void deleteCategory(c.id)}
                    aria-label={`Elimina categoria ${c.name}`}
                  >
                    <Trash2 size={15} />
                  </button>
                </div>
              ))}
              {categories.length === 0 && (
                <div className="empty">
                  Le categorie compariranno qui quando ne creerai una o importerai il database.
                </div>
              )}
            </div>
          </div>
        </div>
        <div className="two-column budget-manage">
          <div className="panel">
            <div className="panel-head">
              <div>
                <p className="eyebrow">CONTROLLO SPESE</p>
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
                      {c.name}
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
                Il limite vale per ogni mese. La barra diventa arancione all’80% e rossa quando lo superi.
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
                <p className="eyebrow">MESE CORRENTE</p>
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
