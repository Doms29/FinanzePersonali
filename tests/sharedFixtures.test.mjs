// Esegue i casi di prova condivisi con l'app Android (cartella shared-tests/).
import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { addInterval } from '../src/lib/recurringDates.ts'
import { calculateBudgetProgress } from '../src/lib/budgets.ts'
import { categoryComparison, lastMonths, monthEndBalances, monthlyIncomeExpense } from '../src/lib/trends.ts'
import { calculateSpendingAllowance } from '../src/lib/spendingAllowance.ts'
import { formatCurrency } from '../src/lib/currency.ts'
import { emptyTxFilters, filterTransactions } from '../src/lib/transactionFilters.ts'
import { balanceDifference, parseBalance } from '../src/lib/balanceAdjustment.ts'
import { upcomingRules } from '../src/lib/recurringSettlement.ts'
import { splitParts } from '../src/lib/splits.ts'

const load = name => JSON.parse(readFileSync(new URL(`../shared-tests/${name}`, import.meta.url), 'utf8'))
const close = (actual, expected, label) => {
  if (expected === null) return assert.equal(actual, null, label)
  assert.ok(actual !== null && Math.abs(actual - expected) < 1e-6, `${label}: atteso ${expected}, ottenuto ${actual}`)
}

for (const c of load('recurring-dates.json').cases) {
  test(`[condiviso] date ricorrenti: ${c.name}`, () => {
    assert.equal(addInterval(c.from, c.frequency, c.day, c.interval ?? undefined), c.expected)
  })
}

for (const c of load('budgets.json').cases) {
  test(`[condiviso] budget: ${c.name}`, () => {
    const lines = calculateBudgetProgress(c.budgets, c.categories, c.transactions, c.month, c.eurToUsd)
    assert.deepEqual(lines.map(l => l.budget.id), c.expected.map(e => e.id), 'ordine dei budget')
    lines.forEach((line, i) => {
      const e = c.expected[i]
      assert.equal(line.categoryName, e.categoryName)
      assert.equal(line.status, e.status)
      close(line.spent, e.spent, 'speso'); close(line.remaining, e.remaining, 'restante'); close(line.ratio, e.ratio, 'quota')
    })
  })
}

for (const c of load('trends.json').cases) {
  test(`[condiviso] grafici: ${c.name}`, () => {
    const months = lastMonths(c.endMonth, c.count)
    assert.deepEqual(months, c.expected.months)
    assert.deepEqual(monthEndBalances(c.opening, c.transactions, months).map(r => r.balance), c.expected.balances)
    assert.deepEqual(monthlyIncomeExpense(c.transactions, months), c.expected.totals)
    assert.deepEqual(categoryComparison(c.transactions, c.endMonth, c.maxCategories), c.expected.categories)
  })
}

for (const c of load('money-format.json').cases) {
  test(`[condiviso] formato importi: ${c.name}`, () => {
    assert.equal(formatCurrency(c.amount, c.currency), c.expected)
  })
}

{
  const fixture = load('transaction-filters.json')
  for (const c of fixture.cases) {
    test(`[condiviso] filtri movimenti: ${c.name}`, () => {
      const rows = filterTransactions(fixture.transactions, { ...emptyTxFilters(), ...c.filters })
      assert.deepEqual(rows.map(t => t.id), c.expected)
    })
  }
}

for (const c of load('split-categories.json').cases) {
  test(`[condiviso] parti per categoria: ${c.name}`, () => {
    const parts = splitParts(c.transaction).map(p => ({ category: p.category, category_id: p.category_id ?? null, amount: Number(p.amount) }))
    assert.deepEqual(parts, c.expected)
  })
}

for (const c of load('balance-adjustment.json').cases) {
  test(`[condiviso] allinea saldo: ${c.name}`, () => {
    const actual = parseBalance(c.input)
    assert.equal(actual, c.actual)
    if (actual !== null) assert.equal(balanceDifference(c.current, actual), c.difference)
  })
}

for (const c of load('spending-allowance.json').cases) {
  test(`[condiviso] puoi spendere: ${c.name}`, () => {
    // Il sito riceve il saldo già calcolato: è lo stesso che l'app Android deve ottenere dai conti.
    const result = calculateSpendingAllowance(c.expected.balance, c.today, c.transactions, c.recurring)
    if (c.expected.amount === null) return assert.equal(result, null)
    close(result.amount, c.expected.amount, 'puoi spendere')
    close(result.reservedExpenses, c.expected.reserved, 'riservato')
    assert.equal(result.nextIncomeDate, c.expected.nextIncomeDate)
  })
}

test('[condiviso] Allinea saldo: ricorrenze in arrivo sul conto', () => {
  const c = load('upcoming-rules.json')
  assert.deepEqual(upcomingRules(c.recurring, c.account, c.today).map(r => r.id), c.expected)
})
