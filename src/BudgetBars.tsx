import { Pencil, Trash2 } from 'lucide-react'
import { displayCurrency as formatCurrency } from './lib/currency'
import type { Budget, BudgetProgress } from './lib/budgets'

/** Barre di avanzamento dei budget: verde, arancione dall'80%, rossa oltre il limite. */
export function BudgetBars({ rows, onEdit, onDelete }: { rows: BudgetProgress[]; onEdit?: (b: Budget) => void; onDelete?: (b: BudgetProgress) => void }) {
  return <div className="budget-list">{rows.map(r => {
    const pct = r.ratio === null ? 0 : Math.min(100, r.ratio * 100)
    const money = (n: number) => formatCurrency(n, r.budget.currency)
    const detail = r.spent === null ? 'Riepilogo sospeso: manca il cambio di riferimento.'
      : r.status === 'over' ? `Superato di ${money(-(r.remaining ?? 0))}`
      : `Restano ${money(r.remaining ?? 0)} · ${Math.round((r.ratio ?? 0) * 100)}% usato`
    return <div className={`budget-row ${r.status}`} key={r.budget.id}>
      <div className="budget-head">
        <b>{r.categoryName}</b>
        <span>{r.spent === null ? '—' : `${money(r.spent)} di ${money(r.budget.amount)}`}</span>
        {(onEdit || onDelete) && <div className="row-actions">
          {onEdit && <button className="icon-btn" onClick={() => onEdit(r.budget)} aria-label={`Modifica budget ${r.categoryName}`}><Pencil size={14} /></button>}
          {onDelete && <button className="icon-btn danger-btn" onClick={() => onDelete(r)} aria-label={`Elimina budget ${r.categoryName}`}><Trash2 size={14} /></button>}
        </div>}
      </div>
      <div className={`progress budget-progress ${r.status}`} role="progressbar" aria-label={`Budget ${r.categoryName}`} aria-valuemin={0} aria-valuemax={100} aria-valuenow={Math.round(pct)}><span style={{ width: pct + '%' }} /></div>
      <small>{detail}</small>
    </div>
  })}</div>
}
