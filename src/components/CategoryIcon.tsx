import type { Category } from '../types'
import {
  Baby, Briefcase, Building2, BusFront, Car, CarFront, Coffee, CreditCard, Dumbbell, Fuel, Gamepad2, Gift, GraduationCap, HeartPulse, House, Monitor, Music,
  PawPrint, Plane, Repeat, Scissors, Shirt, ShoppingBag, ShoppingCart, Tag, Undo2, Users, Utensils, Wifi, Wrench, Zap,
} from 'lucide-react'
import { CATEGORY_CATALOG } from '../lib/catalog'
import { categoryTree, mainCategory } from '../lib/categoryTree'

const ICONS: Record<string, typeof Tag> = {
  tag: Tag, food: Utensils, cart: ShoppingCart, coffee: Coffee, home: House, wifi: Wifi, bolt: Zap, repeat: Repeat, car: Car, fuel: Fuel, parking: CarFront,
  bus: BusFront, card: CreditCard, bank: Building2, gift: Gift, undo: Undo2, people: Users, game: Gamepad2, sport: Dumbbell, health: HeartPulse, cut: Scissors,
  bag: ShoppingBag, shirt: Shirt, device: Monitor, work: Briefcase, pet: PawPrint, school: GraduationCap, baby: Baby, flight: Plane, music: Music, tools: Wrench,
}
export const CATEGORY_ICONS = Object.keys(ICONS)
export const CATEGORY_COLORS = ['#e8833a', '#3f8cf0', '#2ba6a0', '#7a6cf0', '#e0568f', '#a657d8', '#e5484d', '#c08a1e', '#35a35a', '#6b7a90']
const UNSET = '#9aa7b8'

function fromCatalog(name: string): { icon: string; color: string } | null {
  const same = (n: string) => n.toLocaleLowerCase('it') === name.trim().toLocaleLowerCase('it')
  for (const g of CATEGORY_CATALOG) {
    if (same(g.name) || g.aliases?.some(same)) return g
    const child = g.children.find(c => same(c.name))
    if (child) return { icon: child.icon, color: g.color }
  }
  return null
}

/** Icona e colore: quelli scelti, altrimenti quelli della categoria principale o del catalogo. */
export function categoryStyle(category: Category | null | undefined, categories: Category[]): { icon: string; color: string } {
  if (!category) return { icon: 'tag', color: '#6b7a90' }
  const main = mainCategory(categories, category.id) ?? category
  const catalog = fromCatalog(category.name) ?? fromCatalog(main.name)
  const chosen = (c: Category) => (c.color && c.color.toLowerCase() !== UNSET ? c.color : null)
  return {
    icon: category.icon ?? fromCatalog(category.name)?.icon ?? main.icon ?? catalog?.icon ?? 'tag',
    color: chosen(main) ?? chosen(category) ?? catalog?.color ?? '#6b7a90',
  }
}

export function IconTile({ icon, color, size = 38 }: { icon: string; color: string; size?: number }) {
  const Icon = ICONS[icon] ?? Tag
  return (
    <span className="icon-tile" style={{ background: color, width: size, height: size, borderRadius: size * 0.32 }} aria-hidden="true">
      <Icon size={Math.round(size * 0.52)} />
    </span>
  )
}

export function CategoryTile({ category, categories, size }: { category: Category | null | undefined; categories: Category[]; size?: number }) {
  return <IconTile {...categoryStyle(category, categories)} size={size} />
}

/** Voci per i menu a tendina: le sottocategorie sono rientrate sotto la principale. */
export function CategoryOptions({ categories, type, by = 'id' }: { categories: Category[]; type?: string; by?: 'id' | 'name' }) {
  return (
    <>
      {categoryTree(categories, type).flatMap(({ main, children }) =>
        [main, ...children].map((c, i) => (
          <option key={c.id} value={c[by]}>
            {i ? `\u2003${c.name}` : c.name}
          </option>
        )),
      )}
    </>
  )
}
