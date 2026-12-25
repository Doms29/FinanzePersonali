import type { Category, TxType } from '../types'
import type { EntryForm } from '../state/useEntry'
import { ArrowLeft, Banknote, CreditCard, Plus, Sparkles } from 'lucide-react'
import { CategoryTile } from './CategoryIcon'
import { Dialog } from './Dialog'
import { CATEGORY_CATALOG } from '../lib/catalog'
import { addDays } from '../lib/dates'
import { calculateAccountBalance } from '../lib/accountBalance'
import { categoryTree, mainCategory, suggestCategoryId } from '../lib/categoryTree'
import { debtProgress } from '../lib/moneyTools'
import { euro, today } from '../lib/format'
import { findDuplicate, frequentExpenses, parseQuickEntry, previousPrice } from '../lib/entryHelpers'
import { isCashName } from '../state/useEntry'
import { parseBalance } from '../lib/balanceAdjustment'
import { useFinance } from '../state/FinanceContext'
import { useMemo, useState } from 'react'

const NO_ACCOUNT = ''
type Step = 0 | 1 | 2 | 3

/**
 * Inserimento passo per passo, come nell'app Android: quanto, con cosa hai pagato, per cosa, tutto giusto?
 * Il conto non è mai già scelto.
 */
export function EntryWizard({ start, onClose }: { start: EntryForm; onClose: () => void }) {
  const { accounts, transactions, categories, debts, busy, error, saveEntry, openFullForm, addCategoryNamed } = useFinance()
  const [form, setForm] = useState(start)
  const [line, setLine] = useState('')
  const [from, setFrom] = useState<string | null>(null)
  const value = parseBalance(form.amount)
  const amount = value && value > 0 ? value : null
  const transfer = form.type === 'transfer'
  const income = form.type === 'income'

  const after = (f: EntryForm, step: Step): Step => {
    if (step === 0 && (f.account_id === null || (f.type === 'transfer' && !f.to_account_id))) return 1
    if (step <= 1 && f.type !== 'transfer' && !f.category_id) return 2
    return 3
  }
  const [step, setStep] = useState<Step>(() => (parseBalance(start.amount) ? after(start, 0) : 0))
  const go = (next: EntryForm, step: Step) => {
    setForm(next)
    setStep(after(next, step))
  }
  const account = accounts.find(a => a.id === form.account_id)
  const to = accounts.find(a => a.id === form.to_account_id)
  const currency = account?.currency === 'USD' ? 'USD' : 'EUR'
  const balanceOf = (id: string, opening: number) => calculateAccountBalance(id, opening, transactions, today())
  const category = categories.find(c => c.id === form.category_id)
  const fallback = transfer ? `Verso ${to?.name ?? 'altro conto'}` : (category?.name ?? (income ? 'Entrata' : 'Uscita'))
  const title = form.description.trim() || fallback

  const frequent = useMemo(() => frequentExpenses(transactions, today()), [transactions])
  const parsed = useMemo(() => parseQuickEntry(line, accounts, today()), [line, accounts])
  const useLine = () => {
    if (!parsed) return
    go(
      { ...form, ...parsed, amount: String(parsed.amount).replace('.', ','), category_id: suggestCategoryId(parsed.description, parsed.type, categories, transactions, CATEGORY_CATALOG) },
      0,
    )
  }
  const candidate = amount && { description: title, amount, type: form.type, occurred_on: form.occurred_on, account_id: form.account_id || null }
  const duplicate = step === 3 && candidate ? findDuplicate(transactions, candidate) : null
  const before = step === 3 && candidate ? previousPrice(transactions, candidate) : null
  const hint = step === 3 && !transfer && !form.category_id ? categories.find(c => c.id === suggestCategoryId(form.description, form.type, categories, transactions, CATEGORY_CATALOG)) : null
  const openDebts = transfer ? [] : debts.filter(d => (d.direction === 'i_owe') === !income && !debtProgress(d, transactions).done)

  const tree = useMemo(() => {
    const uses = new Map<string, number>()
    for (const t of transactions) {
      const main = t.type === form.type ? mainCategory(categories, t.category_id) : null
      if (main) uses.set(main.id, (uses.get(main.id) ?? 0) + 1)
    }
    return categoryTree(categories, form.type).sort((a, b) => (uses.get(b.main.id) ?? 0) - (uses.get(a.main.id) ?? 0))
  }, [categories, transactions, form.type])
  const branch = tree.find(b => b.main.id === mainCategory(categories, form.category_id)?.id)

  async function createCategory() {
    const name = window.prompt(branch ? `Nuova sottocategoria di “${branch.main.name}”` : 'Nome della nuova categoria')?.trim()
    if (!name) return
    const id = await addCategoryNamed(name, form.type, branch?.main.id ?? null)
    if (id) setForm(f => ({ ...f, category_id: id }))
  }

  return (
    <Dialog title={['Quanto?', transfer ? (from ? 'Dove li metti?' : 'Da dove li sposti?') : income ? 'Dove li hai ricevuti?' : 'Con cosa hai pagato?', 'Per cosa?', 'Tutto giusto?'][step]} busy={busy} className="wizard" onClose={onClose}>
      <div className="wizard-steps" role="img" aria-label={`Passo ${step + 1} di 4`}>
        {[0, 1, 2, 3].map(i => (
          <i key={i} className={i <= step ? 'on' : ''} />
        ))}
      </div>
      {step === 0 && (
        <form
          onSubmit={e => {
            e.preventDefault()
            if (amount) go(form, 0)
          }}
        >
          <Segments<TxType>
            options={[['expense', 'Uscita'], ['income', 'Entrata'], ...(accounts.length > 1 ? [['transfer', 'Sposta'] as [TxType, string]] : [])]}
            value={form.type}
            onChange={type => setForm({ ...form, type, category_id: null, to_account_id: null, person_debt_id: null })}
          />
          <input
            className="wizard-amount"
            data-autofocus
            inputMode="decimal"
            autoComplete="off"
            placeholder="0"
            aria-label="Importo"
            value={form.amount}
            onChange={e => setForm({ ...form, amount: e.target.value.replace(/[^\d.,]/g, '') })}
          />
          <button className="primary full-width" disabled={!amount}>
            Avanti
          </button>
          {form.type === 'expense' && form.account_id === null && (
            <>
              {frequent.length > 0 && !form.amount && (
                <div className="chips" aria-label="Spese frequenti">
                  {frequent.map(t => (
                    <button
                      type="button"
                      className="chip"
                      key={t.id}
                      onClick={() => go({ ...form, amount: String(t.amount).replace('.', ','), description: t.description, account_id: t.account_id, category_id: t.category_id ?? null }, 0)}
                    >
                      {t.description} {euro(Number(t.amount))}
                    </button>
                  ))}
                </div>
              )}
              <label htmlFor="quick-line">Oppure scrivi tutto in una riga</label>
              <div className="quick-line">
                <input
                  id="quick-line"
                  placeholder="12 pizza contanti"
                  autoComplete="off"
                  value={line}
                  onChange={e => setLine(e.target.value)}
                  onKeyDown={e => {
                    if (e.key === 'Enter') {
                      e.preventDefault()
                      useLine()
                    }
                  }}
                />
                <button type="button" className="secondary" disabled={!parsed} onClick={useLine}>
                  Usa
                </button>
              </div>
              <small className="muted">
                {!line
                  ? 'Importo, nome e conto in qualsiasi ordine.'
                  : parsed
                    ? [euro(parsed.amount), parsed.description, accounts.find(a => a.id === parsed.account_id)?.name].filter(Boolean).join(' · ')
                    : 'Serve un solo importo, per esempio “12 pizza contanti”.'}
              </small>
            </>
          )}
        </form>
      )}
      {step === 1 && (
        <div className="wizard-list">
          {accounts
            .filter(a => !from || (a.id !== from && a.currency === accounts.find(x => x.id === from)?.currency))
            .map(a => (
              <button
                key={a.id}
                className="pick-row"
                onClick={() => {
                  if (!transfer) return go({ ...form, account_id: a.id }, 1)
                  if (from) return go({ ...form, account_id: from, to_account_id: a.id }, 1)
                  const others = accounts.filter(x => x.id !== a.id && x.currency === a.currency)
                  if (others.length === 1) go({ ...form, account_id: a.id, to_account_id: others[0].id }, 1)
                  else setFrom(a.id)
                }}
              >
                <span className="account-icon">{isCashName(a.name) ? <Banknote size={19} /> : <CreditCard size={19} />}</span>
                <span>
                  <b>{a.name}</b>
                  <small>Ora hai {euro(balanceOf(a.id, a.opening_balance), a.currency)}</small>
                </span>
              </button>
            ))}
          {!transfer && (
            <button className="text-button" onClick={() => go({ ...form, account_id: NO_ACCOUNT }, 1)}>
              Senza conto
            </button>
          )}
        </div>
      )}
      {step === 2 && (
        <>
          <div className="category-grid">
            {tree.map(({ main }) => (
              <button key={main.id} aria-pressed={branch?.main.id === main.id} onClick={() => setForm({ ...form, category_id: branch?.main.id === main.id ? null : main.id })}>
                <CategoryTile category={main} categories={categories} size={36} />
                {main.name}
              </button>
            ))}
            <button onClick={() => void createCategory()}>
              <Plus size={26} />
              Nuova
            </button>
          </div>
          {branch && branch.children.length > 0 && (
            <div className="chips">
              {branch.children.map((c: Category) => (
                <button key={c.id} className="chip" aria-pressed={form.category_id === c.id} onClick={() => setForm({ ...form, category_id: form.category_id === c.id ? branch.main.id : c.id })}>
                  {c.name}
                </button>
              ))}
            </div>
          )}
          <button className="primary full-width" onClick={() => setStep(3)}>
            {form.category_id ? 'Avanti' : 'Salta'}
          </button>
        </>
      )}
      {step === 3 && amount && (
        <form
          onSubmit={async e => {
            e.preventDefault()
            if (await saveEntry({ ...form, description: title }, amount, currency)) onClose()
          }}
        >
          <button type="button" className="wizard-total" onClick={() => setStep(0)}>
            <strong>
              {transfer ? '' : income ? '+' : '−'}
              {euro(amount, currency)}
            </strong>
            <span>
              {transfer
                ? `Da ${account?.name} a ${to?.name}.`
                : account
                  ? `${income ? 'Su' : 'Da'} ${account.name}. ${income ? 'Avrai' : 'Ti restano'} ${euro(balanceOf(account.id, account.opening_balance) + (income ? amount : -amount), currency)}.`
                  : 'Senza conto.'}
            </span>
          </button>
          <div className="wizard-answers">
            <button type="button" className="pick-row" onClick={() => { setFrom(null); setStep(1) }}>
              <span className="account-icon">{account && isCashName(account.name) ? <Banknote size={19} /> : <CreditCard size={19} />}</span>
              <span>
                <b>{transfer ? `${account?.name} → ${to?.name}` : (account?.name ?? 'Senza conto')}</b>
                <small>Conto</small>
              </span>
            </button>
            {!transfer && (
              <button type="button" className="pick-row" onClick={() => setStep(2)}>
                <CategoryTile category={category} categories={categories} />
                <span>
                  <b>{category?.name ?? 'Senza categoria'}</b>
                  <small>{category?.parent_id ? mainCategory(categories, category.id)?.name : 'Categoria'}</small>
                </span>
              </button>
            )}
          </div>
          <label htmlFor="wizard-name">Nome, se vuoi</label>
          <input id="wizard-name" data-autofocus maxLength={120} autoComplete="off" placeholder={fallback} value={form.description} onChange={e => setForm({ ...form, description: e.target.value })} />
          {hint && (
            <button type="button" className="chip hint" onClick={() => setForm({ ...form, category_id: hint.id })}>
              <Sparkles size={15} /> Mettere in “{hint.name}”?
            </button>
          )}
          <div className="chips">
            {[['Oggi', today()], ['Ieri', addDays(today(), -1)]].map(([label, day]) => (
              <button type="button" key={day} className="chip" aria-pressed={form.occurred_on === day} onClick={() => setForm({ ...form, occurred_on: day })}>
                {label}
              </button>
            ))}
            <input type="date" aria-label="Altro giorno" value={form.occurred_on} onChange={e => e.target.value && setForm({ ...form, occurred_on: e.target.value })} />
          </div>
          {openDebts.length > 0 && (
            <>
              <small className="muted">{income ? 'Ti stanno restituendo dei soldi?' : 'Stai restituendo dei soldi?'}</small>
              <div className="chips">
                {openDebts.map(d => (
                  <button type="button" key={d.id} className="chip" aria-pressed={form.person_debt_id === d.id} onClick={() => setForm({ ...form, person_debt_id: form.person_debt_id === d.id ? null : d.id })}>
                    {d.person} · {euro(debtProgress(d, transactions).left, d.currency === 'USD' ? 'USD' : 'EUR')}
                  </button>
                ))}
              </div>
            </>
          )}
          {duplicate && <p className="notice-card">C’è già un movimento uguale, stesso giorno e stesso conto. Salva solo se è davvero un’altra spesa.</p>}
          {before !== null && <p className="notice-card">Costa più del solito: l’ultima volta erano {euro(before, currency)}, adesso {euro(amount - before, currency)} in più.</p>}
          {error && <p className="error" role="alert">{error}</p>}
          <button className="primary full-width" disabled={busy}>
            {busy ? 'Salvataggio…' : duplicate ? 'Salva lo stesso' : 'Salva'}
          </button>
          <button type="button" className="text-button" onClick={() => { openFullForm({ ...form, description: title }, amount); onClose() }}>
            Note, scontrino o più categorie
          </button>
        </form>
      )}
      {step > 0 && (
        <button className="text-button wizard-back" disabled={busy} onClick={() => (step === 1 && from ? setFrom(null) : setStep((step === 3 && transfer ? 1 : step - 1) as Step))}>
          <ArrowLeft size={15} /> Indietro
        </button>
      )}
    </Dialog>
  )
}

/** Scelta tra poche voci affiancate. */
export function Segments<T extends string>({ options, value, onChange, label }: { options: [T, string][]; value: T; onChange: (value: T) => void; label?: string }) {
  return (
    <div className="segments" role="group" aria-label={label}>
      {options.map(([id, text]) => (
        <button type="button" key={id} aria-pressed={value === id} onClick={() => onChange(id)}>
          {text}
        </button>
      ))}
    </div>
  )
}
