import test from 'node:test'
import assert from 'node:assert/strict'
import { calculateSpendingAllowance } from '../src/lib/spendingAllowance.ts'

const rule = (overrides = {}) => ({
  id: 'rule', description: 'TEST', amount: 1, type: 'expense', category: null,
  frequency: 'monthly', next_due: '2026-12-15', active: true, day_of_month: 15,
  end_date: null, ...overrides,
})

test('shows what remains after planned expenses before the next salary', () => {
  const allowance = calculateSpendingAllowance(569.06, '2026-12-02', [
    { id: 'klarna', description: 'Klarna', amount: 56.32, type: 'expense', occurred_on: '2026-12-03', recurring_rule_id: null },
    { id: 'scalapay', description: 'Scalapay', amount: 16.67, type: 'expense', occurred_on: '2026-12-03', recurring_rule_id: null },
  ], [
    rule({ id: 'samsung', description: 'Samsung', amount: 124.92, next_due: '2026-12-03', day_of_month: 3 }),
    rule({ id: 'creditline', description: 'CreditLine', amount: 111.38 }),
    rule({ id: 'salary', description: 'Stipendio', amount: 600, type: 'income', next_due: '2026-12-27', day_of_month: 27 }),
    rule({ id: 'dimensione', description: 'Dimensione', amount: 54.8, next_due: '2026-12-30', day_of_month: 30 }),
  ])

  assert.equal(allowance.amount, 259.77)
  assert.equal(allowance.reservedExpenses, 309.29)
  assert.equal(allowance.nextIncomeDate, '2026-12-27')
})

test('looks across months and does not count a generated recurring movement twice', () => {
  const allowance = calculateSpendingAllowance(300, '2026-12-28', [
    { id: 'generated', description: 'Rent', amount: 80, type: 'expense', occurred_on: '2027-01-15', recurring_rule_id: 'rent' },
  ], [
    rule({ id: 'rent', description: 'Rent', amount: 80, next_due: '2026-12-30', day_of_month: 15 }),
    rule({ id: 'salary', description: 'Stipendio', amount: 600, type: 'income', next_due: '2027-01-27', day_of_month: 27 }),
  ])

  assert.equal(allowance.amount, 140)
  assert.equal(allowance.nextIncomeDate, '2027-01-27')
})

test('returns no spendable estimate when no future income is entered', () => {
  assert.equal(calculateSpendingAllowance(100, '2026-12-02', [], [rule()]), null)
})
