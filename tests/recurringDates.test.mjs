import test from 'node:test'
import assert from 'node:assert/strict'
import { addInterval, recurringDatesInMonth } from '../src/lib/recurringDates.ts'

const rule = (overrides = {}) => ({
  id: 'test-rule', description: 'TEST', amount: 1, type: 'expense', category: null,
  frequency: 'monthly', next_due: '2026-12-15', active: true, day_of_month: 15,
  end_date: null, ...overrides,
})

test('calendar includes the due date in the selected month', () => {
  assert.deepEqual(recurringDatesInMonth(rule(), '2026-12'), ['2026-12-15'])
})

test('calendar projects monthly occurrences from the next due date', () => {
  assert.deepEqual(recurringDatesInMonth(rule({ next_due: '2026-10-15' }), '2026-12'), ['2026-12-15'])
})

test('calendar clamps month end and respects an end date', () => {
  assert.deepEqual(recurringDatesInMonth(rule({ next_due: '2026-01-31', day_of_month: 31, end_date: '2026-03-31' }), '2026-03'), ['2026-03-31'])
  assert.deepEqual(recurringDatesInMonth(rule({ next_due: '2026-01-31', day_of_month: 31, end_date: '2026-03-30' }), '2026-04'), [])
})

test('calendar omits inactive rules and weekly dates advance by seven days', () => {
  assert.deepEqual(recurringDatesInMonth(rule({ active: false }), '2026-12'), [])
  assert.equal(addInterval('2026-12-30', 'weekly', 30), '2027-01-06')
})

test('yearly dates clamp leap-day occurrences in non-leap years', () => {
  assert.equal(addInterval('2024-02-29', 'yearly', 29), '2025-02-28')
})
