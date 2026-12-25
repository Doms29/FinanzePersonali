// Regole della versione 3.0, con i casi condivisi con Android (shared-tests/version-3.json).
import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { catalogMatch, categoryTree, groupByMain, planCategories, suggestCategoryId } from '../src/lib/categoryTree.ts'
import { findDuplicate, frequentExpenses, parseQuickEntry, previousPrice } from '../src/lib/entryHelpers.ts'
import { canAfford, debtProgress, endDateForInstalments, findDifference, instalmentsLeft, isCashCheckDue, monthlyShare, perDay, setAside, trashDaysLeft } from '../src/lib/moneyTools.ts'
import { calculateBudgetProgress } from '../src/lib/budgets.ts'
import { emptyTxFilters, filterTransactions } from '../src/lib/transactionFilters.ts'
import { calculateSpendingAllowance } from '../src/lib/spendingAllowance.ts'

const read = path => JSON.parse(readFileSync(new URL(path, import.meta.url), 'utf8'))
const c = read('../shared-tests/version-3.json')
const { groups } = read('../shared/category-catalog.json')

for (const k of c.groupByMain) test(`[3.0] categorie principali: ${k.name}`, () => {
  assert.deepEqual(groupByMain(k.parts, c.categories).map(g => ({ ...g, children: g.children.map(s => [s.name, s.amount]) })), k.expected)
})
for (const k of c.catalogMatch) test(`[3.0] catalogo: ${k.type} "${k.text}"`, () => assert.equal(catalogMatch(k.text, k.type, groups), k.expected))
for (const k of c.suggestCategory) test(`[3.0] categoria proposta: ${k.name}`, () => assert.equal(suggestCategoryId(k.text, k.type, c.categories, k.history, groups), k.expected))
for (const k of c.quickEntry.cases) test(`[3.0] una riga: ${k.text}`, () => assert.deepEqual(parseQuickEntry(k.text, c.quickEntry.accounts, c.quickEntry.today), k.expected))
test('[3.0] spese frequenti', () => assert.deepEqual(frequentExpenses(c.frequent.transactions, c.frequent.today).map(t => t.id), c.frequent.expected))
for (const k of c.duplicates) test(`[3.0] doppioni: ${k.name}`, () => assert.equal(findDuplicate(c.frequent.transactions, k.next)?.id ?? null, k.expected))
for (const k of c.previousPrice) test(`[3.0] aumento: ${k.name}`, () => {
  const past = k.past.map(([occurred_on, amount], i) => ({ id: String(i), description: 'Musica', type: 'expense', account_id: 'r', occurred_on, amount }))
  assert.equal(previousPrice(past, { description: 'musica', type: 'expense', amount: k.amount, occurred_on: k.date }), k.expected)
})
for (const k of c.difference.cases) test(`[3.0] trova la differenza: ${k.name}`, () => {
  const r = findDifference('c', k.current, k.actual, c.difference.transactions, c.difference.today)
  assert.equal(r.difference, k.difference); assert.equal(r.since, k.since)
  assert.deepEqual(r.suspects.map(s => [s.tx.id, s.reason, s.left]), k.suspects)
  assert.deepEqual(r.rows.map(t => t.id), c.difference.rows)
})
for (const k of c.perDay) test(`[3.0] al giorno: ${k.amount}`, () => assert.equal(perDay(k.amount, k.today, k.next), k.expected))
for (const k of c.afford) test(`[3.0] me lo posso permettere: ${k.price} su ${k.available}`, () =>
  assert.deepEqual(canAfford(k.available, k.price, '2026-01-01', '2026-01-11'), { left: k.left, perDay: k.perDay, level: k.level }))
for (const k of c.instalments) test(`[3.0] rate: ${k.name}`, () => {
  assert.deepEqual(instalmentsLeft(k.rule), k.expected)
  if (k.expected) assert.equal(endDateForInstalments(k.rule, k.expected.count), k.expected.last)
})
for (const k of c.spread) test(`[3.0] a fette: ${k.name}`, () => {
  assert.equal(setAside(k.rule, k.today, k.next), k.expected); assert.equal(monthlyShare(k.rule), k.share)
})
for (const k of c.debts) test(`[3.0] soldi con le persone: ${k.name}`, () => assert.deepEqual(debtProgress(k.debt, c.debtTransactions), k.expected))

test('[3.0] catalogo: nomi unici (vincolo del database) e parole mai ripetute nello stesso tipo', () => {
  const entries = groups.flatMap(g => [g, ...g.children].map(e => ({ ...e, kind: g.kind })))
  assert.equal(new Set(entries.map(e => e.name.toLowerCase())).size, entries.length)
  const words = entries.flatMap(e => e.keywords.map(k => `${e.kind}|${k}`))
  assert.equal(new Set(words).size, words.length)
})
test('[3.0] piano categorie: rinomina, crea il resto e non ripete nulla', () => {
  const mine = [{ id: '1', name: 'Utenze e abbonamenti', kind: 'expense' }, { id: '2', name: 'Rate e finanziamenti', kind: 'expense' }, { id: '3', name: 'Stipendio', kind: 'income' }]
  const plan = planCategories(mine, groups)
  assert.deepEqual(plan.rename, [{ id: '1', from: 'Utenze e abbonamenti', to: 'Casa e utenze' }])
  assert.ok(!plan.create.some(p => ['Casa e utenze', 'Rate e finanziamenti', 'Stipendio'].includes(p.name)))
  assert.equal(plan.create.find(p => p.name === 'Abbonamenti').parent, 'Casa e utenze')
  const done = []
  for (const p of planCategories([], groups).create) done.push({ id: p.name, name: p.name, kind: p.kind, parent_id: p.parent })
  assert.deepEqual(planCategories(done, groups), { rename: [], create: [] })
  assert.equal(categoryTree(done, 'income').length, 3)
})
test('[3.0] budget e filtro della principale comprendono le sottocategorie', () => {
  const tx = (id, category_id, category, amount) => ({ id, description: id, amount, type: 'expense', currency: 'EUR', occurred_on: '2026-03-02', category_id, category, account_id: null, to_account_id: null, notes: null })
  const rows = [tx('a', 'out', 'Fuori casa', 10), tx('b', 'food', 'Cibo e bar', 5), tx('c', null, 'bar e snack', 2), tx('d', 'mine', 'Mia', 50)]
  const budgets = [{ id: 'x', category_id: 'food', amount: 100, currency: 'EUR' }, { id: 'y', category_id: 'out', amount: 100, currency: 'EUR' }]
  assert.deepEqual(calculateBudgetProgress(budgets, c.categories, rows, '2026-03', null).map(l => [l.budget.id, l.spent]), [['x', 17], ['y', 10]])
  assert.deepEqual(filterTransactions(rows, { ...emptyTxFilters(), category: 'food' }, c.categories).map(t => t.id), ['a', 'b'])
})
test('[3.0] puoi spendere toglie la quota delle spese a fette', () => {
  const rule = { ...c.spread[0].rule, id: 'bollo', description: 'Bollo', category: null }
  const pay = { id: 'pay', description: 'Stipendio', type: 'income', amount: 1000, category: null, frequency: 'monthly', next_due: '2026-07-27', active: true, day_of_month: 27, end_date: null }
  const r = calculateSpendingAllowance(500, '2026-07-02', [], [rule, pay])
  assert.equal(r.setAside, 179.51); assert.equal(r.amount, 320.49)
})
test('[3.0] controllo contanti e cestino', () => {
  assert.equal(isCashCheckDue(null, '2026-03-08'), true); assert.equal(isCashCheckDue('2026-03-01', '2026-03-08'), true); assert.equal(isCashCheckDue('2026-03-02', '2026-03-08'), false)
  assert.equal(trashDaysLeft('2026-03-01', '2026-03-02'), 29); assert.equal(trashDaysLeft('2026-01-01', '2026-03-02'), 0)
})
