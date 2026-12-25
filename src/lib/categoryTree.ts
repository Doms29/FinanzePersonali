/**
 * Categorie e sottocategorie (due livelli). Stesse regole in Android (CategoryTree.kt),
 * verificate da shared-tests/version-3.json. Il catalogo proposto è shared/category-catalog.json.
 */
export type TreeCategory = {
  id: string
  name: string
  kind: string
  color?: string | null
  icon?: string | null
  parent_id?: string | null
}
export type CatalogChild = { name: string; icon: string; keywords: string[] }
export type CatalogGroup = CatalogChild & { kind: string; color: string; aliases?: string[]; children: CatalogChild[] }

const norm = (s: string) => s.trim().toLocaleLowerCase('it')
export const NO_CATEGORY = 'Senza categoria'

/** Categoria principale: la madre, oppure sé stessa. */
export function mainCategory<T extends TreeCategory>(categories: T[], id: string | null | undefined): T | null {
  const own = categories.find(c => c.id === id)
  if (!own) return null
  return (own.parent_id && categories.find(c => c.id === own.parent_id)) || own
}

/** La categoria e tutte le sue sottocategorie. */
export function familyOf<T extends TreeCategory>(categories: T[], id: string): T[] {
  return categories.filter(c => c.id === id || c.parent_id === id)
}

/** Principali in ordine alfabetico, ognuna con le proprie sottocategorie. */
export function categoryTree<T extends TreeCategory>(categories: T[], type?: string): { main: T; children: T[] }[] {
  const fits = (c: T) => !type || c.kind === type || c.kind === 'both'
  const byName = (a: T, b: T) => a.name.localeCompare(b.name, 'it')
  return categories
    .filter(c => !c.parent_id || !categories.some(p => p.id === c.parent_id))
    .map(main => ({ main, children: categories.filter(c => c.parent_id === main.id && fits(c)).sort(byName) }))
    .filter(g => fits(g.main) || g.children.length > 0)
    .sort((a, b) => byName(a.main, b.main))
}

export type CategoryPart = { amount: number; category_id: string | null; category: string | null }
export type CategoryGroup = {
  id: string | null
  name: string
  amount: number
  children: { id: string | null; name: string; amount: number }[]
}

/** Somma per categoria principale; `children` divide per sottocategoria (vuoto se non c'è niente da dividere). */
export function groupByMain(parts: CategoryPart[], categories: TreeCategory[]): CategoryGroup[] {
  const groups = new Map<string, { id: string | null; name: string; subs: Map<string, { id: string | null; name: string; cents: number }> }>()
  for (const p of parts) {
    const own =
      categories.find(c => c.id === p.category_id) ??
      (p.category_id ? undefined : categories.find(c => !!p.category && norm(c.name) === norm(p.category)))
    const main = own ? mainCategory(categories, own.id)! : null
    const name = main?.name ?? (p.category?.trim() || NO_CATEGORY)
    const key = main?.id ?? 'name:' + norm(name)
    const group = groups.get(key) ?? { id: main?.id ?? null, name, subs: new Map() }
    const subKey = own && main && own.id !== main.id ? own.id : ''
    const sub = group.subs.get(subKey) ?? { id: subKey || null, name: subKey ? own!.name : 'Altro', cents: 0 }
    sub.cents += Math.round(Number(p.amount) * 100)
    group.subs.set(subKey, sub)
    groups.set(key, group)
  }
  return [...groups.values()]
    .map(g => {
      const subs = [...g.subs.values()]
      const children = subs.some(s => s.id)
        ? subs.map(s => ({ id: s.id, name: s.name, amount: s.cents / 100 })).sort((a, b) => b.amount - a.amount || a.name.localeCompare(b.name, 'it'))
        : []
      return { id: g.id, name: g.name, amount: subs.reduce((sum, s) => sum + s.cents, 0) / 100, children }
    })
    .sort((a, b) => b.amount - a.amount || a.name.localeCompare(b.name, 'it'))
}

const words = (s: string) => norm(s).split(/[^\p{L}\p{N}&]+/u).filter(Boolean)

/** Lunghezza della parola chiave trovata (0 = nessuna). Le parole di almeno 6 lettere valgono anche come inizio. */
function keywordScore(text: string[], keyword: string): number {
  const key = words(keyword)
  for (let i = 0; i + key.length <= text.length; i++) {
    if (key.every((k, j) => text[i + j] === k || (key.length === 1 && k.length >= 6 && text[i + j].startsWith(k)))) return norm(keyword).length
  }
  return 0
}

/** Nome della voce del catalogo che corrisponde meglio alla descrizione, null se nessuna. */
export function catalogMatch(description: string, type: string, groups: CatalogGroup[]): string | null {
  const text = words(description)
  let best: string | null = null
  let score = 0
  for (const group of groups) {
    if (group.kind !== type) continue
    for (const entry of [...group.children, group]) {
      for (const keyword of entry.keywords) {
        const value = keywordScore(text, keyword)
        if (value > score) { best = entry.name; score = value }
      }
    }
  }
  return best
}

export type HistoryTx = {
  description: string
  type: string
  category_id: string | null
  occurred_on: string
  is_adjustment?: boolean | null
  splits?: unknown
}

/**
 * Categoria da proporre: quella usata l'ultima volta per la stessa descrizione,
 * altrimenti quella del catalogo, se l'utente ce l'ha.
 */
export function suggestCategoryId(description: string, type: string, categories: TreeCategory[], history: HistoryTx[], groups: CatalogGroup[]): string | null {
  const key = words(description).join(' ')
  if (!key || type === 'transfer') return null
  const usable = (id: string | null) => categories.find(c => c.id === id && (c.kind === type || c.kind === 'both'))
  const last = history
    .filter(t => t.type === type && !t.is_adjustment && !t.splits && usable(t.category_id) && words(t.description).join(' ') === key)
    .sort((a, b) => b.occurred_on.localeCompare(a.occurred_on))[0]
  if (last) return last.category_id
  const name = catalogMatch(description, type, groups)
  if (!name) return null
  return categories.find(c => norm(c.name) === norm(name) && (c.kind === type || c.kind === 'both'))?.id ?? null
}

export type CategoryPlan = {
  /** Categorie esistenti da rinominare (es. "Utenze e abbonamenti" → "Casa e utenze"). */
  rename: { id: string; from: string; to: string }[]
  /** Principali e sottocategorie da creare, le principali prima. `parent` è il nome della madre. */
  create: { name: string; kind: string; icon: string; color: string; parent: string | null }[]
}

/** Cosa manca per avere tutto il catalogo, senza toccare le categorie create dall'utente. */
export function planCategories(categories: TreeCategory[], groups: CatalogGroup[]): CategoryPlan {
  const find = (name: string) => categories.find(c => norm(c.name) === norm(name))
  const plan: CategoryPlan = { rename: [], create: [] }
  for (const g of groups) {
    const existing = find(g.name)
    const alias = existing ? undefined : g.aliases?.map(find).find(c => c && !c.parent_id)
    if (alias) plan.rename.push({ id: alias.id, from: alias.name, to: g.name })
    else if (!existing) plan.create.push({ name: g.name, kind: g.kind, icon: g.icon, color: g.color, parent: null })
  }
  for (const g of groups) {
    // Se l'utente ha già spostato la madre sotto un'altra categoria, le figlie non si possono creare lì.
    if (find(g.name)?.parent_id) continue
    for (const c of g.children) if (!find(c.name)) plan.create.push({ name: c.name, kind: g.kind, icon: c.icon, color: g.color, parent: g.name })
  }
  return plan
}
