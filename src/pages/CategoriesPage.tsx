import type { Category } from '../types'
import type { Reclass } from '../state/useEntry'
import { Pencil, Plus, Sparkles, Trash2 } from 'lucide-react'
import { CATEGORY_CATALOG } from '../lib/catalog'
import { CATEGORY_COLORS, CATEGORY_ICONS, CategoryTile, IconTile, categoryStyle } from '../components/CategoryIcon'
import { Dialog } from '../components/Dialog'
import { catalogMatch, categoryTree, planCategories } from '../lib/categoryTree'
import { euro } from '../lib/format'
import { splitParts } from '../lib/splits'
import { useFinance } from '../state/FinanceContext'
import { useMemo, useState } from 'react'

const KIND: Record<string, string> = { income: 'Entrate', expense: 'Uscite', transfer: 'Giroconti', both: 'Entrate e uscite' }

export function CategoriesPage() {
  const { categories, deleteCategory } = useFinance()
  const [editing, setEditing] = useState<{ item: Category | null; parent: string | null } | null>(null)
  const [organizing, setOrganizing] = useState(false)
  return (
    <section className="page-section">
      <div className="page-heading">
        <h1>Categorie</h1>
        <div className="heading-actions">
          <button className="secondary" onClick={() => setOrganizing(true)}>
            <Sparkles size={16} /> Organizza in automatico
          </button>
          <button className="primary" onClick={() => setEditing({ item: null, parent: null })}>
            <Plus size={17} /> Nuova
          </button>
        </div>
      </div>
      <div className="cards">
        {categoryTree(categories).map(({ main, children }) => (
          <article className="panel" key={main.id}>
            {[main, ...children].map((c, i) => (
              <div className={`compact-row ${i ? 'child' : ''}`} key={c.id}>
                <CategoryTile category={c} categories={categories} size={i ? 30 : 38} />
                <div className="grow">
                  <b>{c.name}</b>
                  {i === 0 && <small>{KIND[c.kind] ?? c.kind}</small>}
                </div>
                <button className="icon-btn" aria-label={`Modifica categoria ${c.name}`} onClick={() => setEditing({ item: c, parent: c.parent_id ?? null })}><Pencil size={14} /></button>
                <button className="icon-btn danger-btn" aria-label={`Elimina categoria ${c.name}`} onClick={() => void deleteCategory(c.id)}><Trash2 size={14} /></button>
              </div>
            ))}
            <button className="text-button" onClick={() => setEditing({ item: null, parent: main.id })}>+ Sottocategoria</button>
          </article>
        ))}
      </div>
      {categories.length === 0 && <div className="panel empty">Ancora nessuna categoria: prova “Organizza in automatico”.</div>}
      {editing && <CategoryDialog {...editing} onClose={() => setEditing(null)} />}
      {organizing && <OrganizeDialog onClose={() => setOrganizing(false)} />}
    </section>
  )
}

function CategoryDialog({ item, parent, onClose }: { item: Category | null; parent: string | null; onClose: () => void }) {
  const { categories, saveCategory, busy, error } = useFinance()
  const style = item ? categoryStyle(item, categories) : { icon: '', color: CATEGORY_COLORS[categories.length % CATEGORY_COLORS.length] }
  const [name, setName] = useState(item?.name ?? '')
  const [kind, setKind] = useState(item?.kind ?? 'expense')
  const [above, setAbove] = useState(parent ?? '')
  const [icon, setIcon] = useState(item?.icon ?? '')
  const [color, setColor] = useState(style.color)
  const mother = categories.find(c => c.id === above)
  const hasChildren = !!item && categories.some(c => c.parent_id === item.id)
  const taken = categories.some(c => c.id !== item?.id && c.name.trim().toLocaleLowerCase('it') === name.trim().toLocaleLowerCase('it'))
  const tint = mother ? categoryStyle(mother, categories).color : color
  return (
    <Dialog title={item ? 'Modifica categoria' : 'Nuova categoria'} busy={busy} onClose={onClose}>
      <form className="stack-form" onSubmit={async e => { e.preventDefault(); if (await saveCategory(item?.id ?? null, { name: name.trim(), kind: mother?.kind ?? kind, color, parent_id: above || null, icon: icon || null })) onClose() }}>
        <label htmlFor="cat-name">Nome</label>
        <input id="cat-name" data-autofocus required maxLength={60} value={name} onChange={e => setName(e.target.value)} />
        {taken && <small className="error">Hai già una categoria con questo nome.</small>}
        {!hasChildren && (
          <>
            <label htmlFor="cat-parent">Dentro</label>
            <select id="cat-parent" value={above} onChange={e => setAbove(e.target.value)}>
              <option value="">Nessuna: è una principale</option>
              {categoryTree(categories).filter(b => b.main.id !== item?.id).map(b => <option key={b.main.id} value={b.main.id}>{b.main.name}</option>)}
            </select>
          </>
        )}
        {!mother && (
          <>
            <label htmlFor="cat-kind">Per</label>
            <select id="cat-kind" value={kind} onChange={e => setKind(e.target.value)}>
              <option value="expense">Uscite</option><option value="income">Entrate</option><option value="both">Entrate e uscite</option>
            </select>
            <div className="swatches" role="group" aria-label="Colore">
              {CATEGORY_COLORS.map(c => <button type="button" key={c} aria-label={`Colore ${c}`} aria-pressed={c === color} style={{ background: c }} onClick={() => setColor(c)} />)}
            </div>
          </>
        )}
        <div className="swatches icons" role="group" aria-label="Icona">
          {CATEGORY_ICONS.map(key => <button type="button" key={key} aria-label={`Icona ${key}`} aria-pressed={key === icon} onClick={() => setIcon(key)}><IconTile icon={key} color={key === icon ? tint : 'var(--c-34445c)'} /></button>)}
        </div>
        {error && <p className="error">{error}</p>}
        <button className="primary" disabled={busy || !name.trim() || taken}>Salva</button>
      </form>
    </Dialog>
  )
}

/** Propone le categorie pronte e i movimenti da ordinare. Non cambia nulla finché non si tocca Salva. */
function OrganizeDialog({ onClose }: { onClose: () => void }) {
  const { categories, transactions, organize, busy, error } = useFinance()
  const plan = useMemo(() => planCategories(categories, CATEGORY_CATALOG), [categories])
  const rows = useMemo<Reclass[]>(() => {
    const same = (a: string, b: string) => a.toLocaleLowerCase('it') === b.toLocaleLowerCase('it')
    const group = (name: string) => CATEGORY_CATALOG.find(g => same(g.name, name) || g.aliases?.some(a => same(a, name)) || g.children.some(c => same(c.name, name)))?.name
    return transactions.flatMap((tx): Reclass[] => {
      if (tx.type === 'transfer' || tx.is_adjustment || splitParts(tx).length > 1) return []
      const name = catalogMatch(tx.description, tx.type, CATEGORY_CATALOG)
      if (!name) return []
      const now = categories.find(c => c.id === tx.category_id) ?? (tx.category_id ? undefined : categories.find(c => tx.category && same(c.name, tx.category)))
      if (!now) return [{ tx, name, from: tx.category, preset: true }]
      // Già in una sottocategoria o in una categoria dell'utente: non si tocca.
      if (same(now.name, name) || now.parent_id || !group(now.name)) return []
      return [{ tx, name, from: now.name, preset: group(now.name) === group(name) }]
    })
  }, [transactions, categories])
  const [create, setCreate] = useState(true)
  const [picked, setPicked] = useState(() => new Set(rows.filter(r => r.preset).map(r => r.tx.id)))
  const hasPlan = plan.create.length > 0 || plan.rename.length > 0
  const all = picked.size === rows.length
  return (
    <Dialog title="Organizza le categorie" busy={busy} className="wide" onClose={onClose}>
      <p className="muted">Non cambia nulla finché non tocchi Salva. I saldi restano uguali: cambia solo come sono raggruppati i movimenti.</p>
      {hasPlan && (
        <>
          <label className="check-label"><input type="checkbox" checked={create} onChange={e => setCreate(e.target.checked)} /> <b>Aggiungi le categorie pronte</b></label>
          {plan.rename.map(r => <p key={r.id}>“{r.from}” diventa “{r.to}”</p>)}
          <div className="plan-grid">
            {CATEGORY_CATALOG.map(g => {
              const children = plan.create.filter(c => c.parent === g.name)
              if (!children.length && !plan.create.some(c => c.name === g.name)) return null
              return <div className="compact-row" key={g.name}><IconTile icon={g.icon} color={g.color} size={32} /><div className="grow"><b>{g.name}</b><small>{children.map(c => c.name).join(' · ')}</small></div></div>
            })}
          </div>
        </>
      )}
      {rows.length > 0 && (
        <>
          <div className="panel-head"><h3>Movimenti da ordinare</h3><button className="text-button" onClick={() => setPicked(all ? new Set() : new Set(rows.map(r => r.tx.id)))}>{all ? 'Nessuno' : 'Tutti'}</button></div>
          <div className="reclass-list">
            {rows.map(({ tx, name, from }) => (
              <label key={tx.id} className="compact-row">
                <input type="checkbox" checked={picked.has(tx.id)} onChange={() => setPicked(set => { const next = new Set(set); if (!next.delete(tx.id)) next.add(tx.id); return next })} />
                <span className="grow"><b>{tx.description}</b><small>{from ? `${from} → ` : ''}{name}</small></span>
                <span>{euro(Number(tx.amount), tx.currency ?? 'EUR')}</span>
              </label>
            ))}
          </div>
        </>
      )}
      {error && <p className="error">{error}</p>}
      {hasPlan || rows.length ? (
        <button className="primary full-width" disabled={busy || (!(create && hasPlan) && picked.size === 0)} onClick={async () => { if (await organize(create ? plan : null, rows.filter(r => picked.has(r.tx.id)))) onClose() }}>{busy ? 'Salvataggio…' : 'Salva'}</button>
      ) : <p>È già tutto in ordine.</p>}
    </Dialog>
  )
}
