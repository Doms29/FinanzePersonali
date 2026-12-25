import type { PersonDebt } from '../lib/moneyTools'
import { Dialog } from '../components/Dialog'
import { Pencil, Plus, Trash2 } from 'lucide-react'
import { Segments } from '../components/EntryWizard'
import { debtProgress } from '../lib/moneyTools'
import { euro } from '../lib/format'
import { parseBalance } from '../lib/balanceAdjustment'
import { suggestCategoryId } from '../lib/categoryTree'
import { CATEGORY_CATALOG } from '../lib/catalog'
import { useFinance } from '../state/FinanceContext'
import { useState } from 'react'

/** Chi mi deve dei soldi e a chi li devo. */
export function PeoplePage() {
  const { debts, transactions, categories, newEntry, deleteDebt } = useFinance()
  const [editing, setEditing] = useState<PersonDebt | 'new' | null>(null)
  const rows = debts.map(debt => ({ debt, ...debtProgress(debt, transactions) })).sort((a, b) => Number(a.done) - Number(b.done))
  return (
    <section className="page-section">
      <div className="page-heading">
        <div>
          <h1>Persone</h1>
          <p className="muted">Non cambia i saldi: segna solo quanto manca. A ogni restituzione il conto si aggiorna.</p>
        </div>
        <button className="primary" onClick={() => setEditing('new')}>
          <Plus size={17} /> Aggiungi
        </button>
      </div>
      <div className="cards">
        {rows.map(({ debt: d, paid, left, done }) => {
          const show = (n: number) => euro(n, d.currency === 'USD' ? 'USD' : 'EUR')
          const mine = d.direction === 'i_owe'
          return (
            <article className="panel" key={d.id}>
              <div className="panel-head">
                <div>
                  <h2>{d.person}</h2>
                  <small className={done ? 'green' : ''}>{done ? 'Saldato' : mine ? `Devi ancora dare ${show(left)}` : `Deve ancora darti ${show(left)}`}</small>
                </div>
                <div className="row-actions">
                  <button className="icon-btn" aria-label={`Modifica ${d.person}`} onClick={() => setEditing(d)}><Pencil size={15} /></button>
                  <button className="icon-btn danger-btn" aria-label={`Elimina ${d.person}`} onClick={() => void deleteDebt(d)}><Trash2 size={15} /></button>
                </div>
              </div>
              <div className="bar-track"><span className="positive" style={{ width: `${Math.min(100, (paid / d.amount) * 100)}%` }} /></div>
              <small>{show(paid)} di {show(d.amount)}{d.notes && ` · ${d.notes}`}</small>
              {!done && (
                <button
                  className="secondary full-width"
                  onClick={() =>
                    newEntry({
                      type: mine ? 'expense' : 'income',
                      person_debt_id: d.id,
                      description: mine ? `${d.person}, restituzione` : `Da ${d.person}`,
                      category_id: suggestCategoryId('rimborso', mine ? 'expense' : 'income', categories, [], CATEGORY_CATALOG),
                    })
                  }
                >
                  {mine ? 'Ho restituito dei soldi' : 'Ho ricevuto dei soldi'}
                </button>
              )}
            </article>
          )
        })}
      </div>
      {rows.length === 0 && <div className="panel empty">Nessun debito, nessun credito.</div>}
      {editing && <DebtDialog debt={editing === 'new' ? null : editing} onClose={() => setEditing(null)} />}
    </section>
  )
}

function DebtDialog({ debt, onClose }: { debt: PersonDebt | null; onClose: () => void }) {
  const { saveDebt, busy, error } = useFinance()
  const [direction, setDirection] = useState(debt?.direction ?? 'i_owe')
  const [person, setPerson] = useState(debt?.person ?? '')
  const [amount, setAmount] = useState(debt ? String(debt.amount).replace('.', ',') : '')
  const [notes, setNotes] = useState(debt?.notes ?? '')
  const value = parseBalance(amount)
  return (
    <Dialog title={debt ? 'Modifica' : 'Soldi con una persona'} busy={busy} onClose={onClose}>
      <form className="stack-form" onSubmit={async e => { e.preventDefault(); if (value && value > 0 && (await saveDebt(debt?.id ?? null, { person: person.trim(), direction, amount: value, notes: notes.trim() }))) onClose() }}>
        <Segments options={[['i_owe', 'Devo io'], ['they_owe', 'Mi deve']]} value={direction} onChange={setDirection} />
        <label htmlFor="debt-person">Persona</label>
        <input id="debt-person" data-autofocus required maxLength={80} value={person} onChange={e => setPerson(e.target.value)} />
        <label htmlFor="debt-amount">Quanto in tutto</label>
        <input id="debt-amount" required inputMode="decimal" value={amount} onChange={e => setAmount(e.target.value)} />
        <label htmlFor="debt-notes">Note</label>
        <input id="debt-notes" value={notes} onChange={e => setNotes(e.target.value)} />
        {error && <p className="error">{error}</p>}
        <button className="primary" disabled={busy || !person.trim() || !value || value <= 0}>Salva</button>
      </form>
    </Dialog>
  )
}
