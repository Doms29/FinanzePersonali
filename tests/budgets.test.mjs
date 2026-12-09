import test from 'node:test'
import assert from 'node:assert/strict'
import { calculateBudgetProgress } from '../src/lib/budgets.ts'

const categories = [{ id: 'spesa', name: 'Spesa' }, { id: 'svago', name: 'Svago' }]
const tx = (amount, extra = {}) => ({ type: 'expense', amount, currency: 'EUR', occurred_on: '2026-12-05', category_id: 'spesa', category: 'Spesa', ...extra })

test('sums only the expenses of the category in the selected month', () => {
  const [p] = calculateBudgetProgress(
    [{ id: 'b1', category_id: 'spesa', amount: 300, currency: 'EUR' }],
    categories,
    [
      tx(100),
      tx(50),
      tx(999, { occurred_on: '2026-11-30' }),            // altro mese
      tx(999, { category_id: 'svago', category: 'Svago' }), // altra categoria
      tx(999, { type: 'income' }),                         // non è un'uscita
    ],
    '2026-12', null)
  assert.equal(p.spent, 150)
  assert.equal(p.remaining, 150)
  assert.equal(p.ratio, 0.5)
  assert.equal(p.status, 'ok')
  assert.equal(p.categoryName, 'Spesa')
})

test('counts legacy movements linked only by category name', () => {
  const [p] = calculateBudgetProgress(
    [{ id: 'b1', category_id: 'spesa', amount: 100, currency: 'EUR' }],
    categories,
    [tx(30, { category_id: null, category: ' spesa ' }), tx(20, { category_id: null, category: 'Svago' })],
    '2026-12', null)
  assert.equal(p.spent, 30)
})

test('marks budgets close to the limit and over the limit', () => {
  const rows = calculateBudgetProgress(
    [
      { id: 'warn', category_id: 'spesa', amount: 100, currency: 'EUR' },
      { id: 'over', category_id: 'svago', amount: 50, currency: 'EUR' },
    ],
    categories,
    [tx(80), tx(60, { category_id: 'svago', category: 'Svago' })],
    '2026-12', null)
  assert.deepEqual(rows.map(r => [r.budget.id, r.status]), [['over', 'over'], ['warn', 'warning']])
  assert.equal(rows[0].remaining, -10)
})

test('converts other currencies and suspends the total when the rate is missing', () => {
  const budgets = [{ id: 'b1', category_id: 'spesa', amount: 100, currency: 'EUR' }]
  const movements = [tx(50), tx(55, { currency: 'USD' })]
  const [withRate] = calculateBudgetProgress(budgets, categories, movements, '2026-12', 1.1)
  assert.equal(Math.round(withRate.spent * 100) / 100, 100)
  assert.equal(withRate.status, 'warning')
  const [withoutRate] = calculateBudgetProgress(budgets, categories, movements, '2026-12', null)
  assert.equal(withoutRate.spent, null)
  assert.equal(withoutRate.ratio, null)
})

test('keeps budgets whose category was removed', () => {
  const [p] = calculateBudgetProgress([{ id: 'b1', category_id: 'gone', amount: 10, currency: 'EUR' }], categories, [tx(5)], '2026-12', null)
  assert.equal(p.categoryName, 'Categoria eliminata')
  assert.equal(p.spent, 0)
})
