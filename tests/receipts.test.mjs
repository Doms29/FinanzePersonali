import test from 'node:test'
import assert from 'node:assert/strict'
import { newReceiptPath, scaledSize } from '../src/lib/receipts.ts'

test('receipt path lives in the user folder and is a jpg', () => {
  assert.equal(newReceiptPath('user-1', 'abc'), 'user-1/abc.jpg')
  assert.match(newReceiptPath('user-1'), /^user-1\/[0-9a-f-]{36}\.jpg$/)
})

test('large photos are scaled to the max side keeping proportions', () => {
  assert.deepEqual(scaledSize(4000, 3000), { width: 1600, height: 1200 })
  assert.deepEqual(scaledSize(3000, 4000), { width: 1200, height: 1600 })
})

test('small photos are not enlarged', () => {
  assert.deepEqual(scaledSize(800, 600), { width: 800, height: 600 })
})
