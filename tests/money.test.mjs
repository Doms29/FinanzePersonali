import test from 'node:test'
import assert from 'node:assert/strict'
import { parseEuroAmount } from '../src/lib/money.ts'

test('parses Italian decimal and thousands separators', () => {
  assert.equal(parseEuroAmount('1,25'), 1.25)
  assert.equal(parseEuroAmount('1.234,56'), 1234.56)
})

test('accepts a dot decimal and rejects blank or non-numeric input', () => {
  assert.equal(parseEuroAmount('25.50'), 25.5)
  assert.equal(parseEuroAmount('  '), null)
  assert.equal(parseEuroAmount('abc'), null)
})
