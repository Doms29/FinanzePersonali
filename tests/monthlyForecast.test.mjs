import test from 'node:test'
import assert from 'node:assert/strict'
import { calculateMonthlyForecast } from '../src/lib/monthlyForecast.ts'

const rule = (overrides = {}) => ({
  id: 'rule', description: 'TEST', amount: 1, type: 'expense', category: null,
  frequency: 'monthly', next_due: '2026-12-15', active: true, day_of_month: 15,
  end_date: null, ...overrides,
})

test('projects salary and monthly expenses in date order', () => {
  const forecast = calculateMonthlyForecast(569.06, '2026-12', '2026-12-02', [], [
    rule({ id: 'samsung', description: 'Samsung', amount: 124.92, next_due: '2026-12-03', day_of_month: 3 }),
    rule({ id: 'creditline', description: 'CreditLine', amount: 111.38, next_due: '2026-12-15' }),
    rule({ id: 'salary', description: 'Stipendio', amount: 600, type: 'income', next_due: '2026-12-27', day_of_month: 27 }),
    rule({ id: 'dimensione', description: 'Dimensione', amount: 54.8, next_due: '2026-12-30', day_of_month: 30 }),
  ])

  assert.equal(forecast.projectedIncome, 600)
  assert.equal(forecast.projectedExpense, 291.1)
  assert.equal(forecast.monthlyNet, 308.9)
  assert.equal(forecast.endingBalance, 877.96)
  assert.deepEqual(forecast.points.map(point => Number(point.balance.toFixed(2))), [444.14, 332.76, 932.76, 877.96])
})

test('does not count a generated recurring movement twice', () => {
  const forecast = calculateMonthlyForecast(100, '2026-12', '2026-12-02', [
    { id: 'tx', description: 'Test', amount: 20, type: 'expense', occurred_on: '2026-12-15', recurring_rule_id: 'rule' },
  ], [rule({ amount: 20 })])
  assert.equal(forecast.endingBalance, 80)
})

test('includes future one-off movements and excludes transfers from total availability', () => {
  const forecast = calculateMonthlyForecast(100, '2026-12', '2026-12-02', [
    { id: 'income', description: 'Bonus', amount: 50, type: 'income', occurred_on: '2026-12-20', recurring_rule_id: null },
    { id: 'transfer', description: 'Giroconto', amount: 30, type: 'transfer', occurred_on: '2026-12-21', recurring_rule_id: null },
  ], [])
  assert.equal(forecast.endingBalance, 150)
})

test('returns no forecast when viewing a month other than the current one', () => {
  assert.equal(calculateMonthlyForecast(100, '2027-01', '2026-12-02', [], []), null)
})
