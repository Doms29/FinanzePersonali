import test from 'node:test'
import assert from 'node:assert/strict'
import { categoryComparison, lastMonths, monthEndBalances, monthLabel, monthlyIncomeExpense, previousMonth } from '../src/lib/trends.ts'

const tx = (occurred_on, type, amount, category = null) => ({ occurred_on, type, amount, category })

test('builds the last twelve months across the year boundary', () => {
  assert.equal(previousMonth('2026-01'), '2025-12')
  const months = lastMonths('2026-03', 12)
  assert.equal(months.length, 12)
  assert.equal(months[0], '2025-04')
  assert.equal(months[11], '2026-03')
})

test('totals income and expense per month, ignoring transfers and other months', () => {
  const rows = monthlyIncomeExpense([
    tx('2026-02-01', 'income', 1500), tx('2026-02-03', 'expense', 700), tx('2026-02-10', 'transfer', 999),
    tx('2026-03-05', 'expense', 40), tx('2025-01-05', 'expense', 999),
  ], ['2026-02', '2026-03'])
  assert.deepEqual(rows, [{ month: '2026-02', income: 1500, expense: 700 }, { month: '2026-03', income: 0, expense: 40 }])
})

test('computes the balance at the end of each month from the opening balance', () => {
  const rows = monthEndBalances(1000, [
    tx('2025-12-20', 'expense', 100),            // prima del periodo: conta nel saldo
    tx('2026-01-31', 'income', 500),             // ultimo giorno del mese
    tx('2026-02-01', 'expense', 200),
    tx('2026-02-15', 'transfer', 999),           // giroconto: non cambia il totale
  ], ['2026-01', '2026-02', '2026-03'])
  assert.deepEqual(rows, [{ month: '2026-01', balance: 1400 }, { month: '2026-02', balance: 1200 }, { month: '2026-03', balance: 1200 }])
})

test('compares category expenses with the previous month and folds the tail', () => {
  const txs = [
    tx('2026-03-01', 'expense', 300, 'Spesa'), tx('2026-02-01', 'expense', 250, 'Spesa'),
    tx('2026-03-02', 'expense', 50, 'Svago'), tx('2026-02-02', 'expense', 80, ' Svago '),
    tx('2026-02-03', 'expense', 20, null), tx('2026-03-04', 'income', 999, 'Spesa'),
    tx('2026-03-05', 'expense', 10, 'A'), tx('2026-03-06', 'expense', 5, 'B'),
  ]
  assert.deepEqual(categoryComparison(txs, '2026-03', 10), [
    { category: 'Spesa', current: 300, previous: 250 },
    { category: 'Svago', current: 50, previous: 80 },
    { category: 'A', current: 10, previous: 0 },
    { category: 'B', current: 5, previous: 0 },
    { category: 'Senza categoria', current: 0, previous: 20 },
  ])
  const folded = categoryComparison(txs, '2026-03', 2)
  assert.deepEqual(folded.map(r => r.category), ['Spesa', 'Svago', 'Altre categorie'])
  assert.deepEqual(folded[2], { category: 'Altre categorie', current: 15, previous: 20 })
})

test('formats short Italian month labels', () => {
  assert.equal(monthLabel('2026-12'), 'dic 26')
  assert.equal(monthLabel('2026-01', false), 'gen')
})
