import test from 'node:test'
import assert from 'node:assert/strict'
import { passwordLeakCount, pwnedCount, sha1Hex } from '../src/lib/pwnedPassword.ts'

test('sha1 of a known password', async () => {
  assert.equal(await sha1Hex('password'), '5BAA61E4C9B93F3F0682250B6CF8331B7EE68FD8')
})

test('finds the suffix count and ignores padding rows', () => {
  const body = '0018A45C4D1DEF81644B54AB7F969B88D65:1\r\n1E4C9B93F3F0682250B6CF8331B7EE68FD8:9545824\r\nABCDEF0000000000000000000000000000:0'
  assert.equal(pwnedCount(body, '1e4c9b93f3f0682250b6cf8331b7ee68fd8'), 9545824)
  assert.equal(pwnedCount(body, 'ABCDEF0000000000000000000000000000'), 0)
  assert.equal(pwnedCount(body, 'FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF'), 0)
})

test('sends only the 5-character prefix and reads the count', async () => {
  let requested = ''
  const fetcher = async url => {
    requested = url
    return { ok: true, text: async () => '1E4C9B93F3F0682250B6CF8331B7EE68FD8:42' }
  }
  assert.equal(await passwordLeakCount('password', fetcher), 42)
  assert.equal(requested, 'https://api.pwnedpasswords.com/range/5BAA6')
})

test('does not block when the service is unavailable', async () => {
  assert.equal(await passwordLeakCount('password', async () => ({ ok: false, text: async () => '' })), null)
  assert.equal(await passwordLeakCount('password', async () => { throw new Error('offline') }), null)
})
