import test from 'node:test'
import assert from 'node:assert/strict'
import { calculateAccountBalance } from '../src/lib/accountBalance.ts'

test('calculates balances through today and leaves future movements out', () => {
  const transactions = [
    { occurred_on: '2026-12-01', type: 'income', amount: 10, account_id: 'a', to_account_id: null },
    { occurred_on: '2026-12-02', type: 'expense', amount: 3, account_id: 'a', to_account_id: null },
    { occurred_on: '2026-12-03', type: 'expense', amount: 8, account_id: 'a', to_account_id: null },
  ]
  assert.equal(calculateAccountBalance('a', 5, transactions, '2026-12-02'), 12)
})

test('transfers decrease the source account and increase the destination', () => {
  const transfer = [{ occurred_on: '2026-12-02', type: 'transfer', amount: 4, account_id: 'a', to_account_id: 'b' }]
  assert.equal(calculateAccountBalance('a', 10, transfer, '2026-12-02'), 6)
  assert.equal(calculateAccountBalance('b', 2, transfer, '2026-12-02'), 6)
})
