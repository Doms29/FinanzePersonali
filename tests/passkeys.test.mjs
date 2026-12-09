import test from 'node:test'
import assert from 'node:assert/strict'
import { biometricLabel, detectDevice, deviceName, formatPasskeyDate, passkeyErrorMessage } from '../src/lib/passkeys.ts'

const IPHONE = 'Mozilla/5.0 (iPhone; CPU iPhone OS 19_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/19.0 Mobile/15E148 Safari/604.1'
const IPAD_DESKTOP_MODE = 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/19.0 Safari/605.1.15'
const ANDROID = 'Mozilla/5.0 (Linux; Android 16; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Mobile Safari/537.36'
const WINDOWS = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Safari/537.36'

test('recognises the device and the matching biometric method', () => {
  assert.equal(detectDevice(IPHONE), 'ios')
  assert.equal(biometricLabel(detectDevice(IPHONE)), 'Face ID')
  assert.equal(detectDevice(IPAD_DESKTOP_MODE, 5), 'ios')
  assert.equal(detectDevice(IPAD_DESKTOP_MODE, 0), 'mac')
  assert.equal(biometricLabel(detectDevice(ANDROID)), 'impronta o volto')
  assert.equal(biometricLabel(detectDevice(WINDOWS)), 'Windows Hello')
  assert.equal(detectDevice('curl/8.0'), 'other')
})

test('names the device for the passkey list', () => {
  assert.equal(deviceName('ios', IPHONE), 'iPhone')
  assert.equal(deviceName('ios', IPAD_DESKTOP_MODE), 'iPad')
  assert.equal(deviceName('android', ANDROID), 'Android')
})

test('translates Supabase passkey error codes', () => {
  assert.match(passkeyErrorMessage({ code: 'webauthn_credential_not_found', message: 'x' }), /Nessun accesso biometrico/)
  assert.match(passkeyErrorMessage({ code: 'passkey_disabled', message: 'x' }), /non è attivo sul server/)
})

test('treats a cancelled biometric prompt as a cancellation', () => {
  const cause = { name: 'NotAllowedError', message: 'The operation either timed out or was not allowed.' }
  assert.equal(passkeyErrorMessage({ code: 'ERROR_PASSTHROUGH_SEE_CAUSE_PROPERTY', message: cause.message, cause }), 'Operazione annullata o tempo scaduto. Riprova.')
  assert.equal(passkeyErrorMessage({ code: 'ERROR_CEREMONY_ABORTED', message: 'aborted' }), 'Operazione annullata.')
})

test('falls back to the generic error message', () => {
  assert.equal(passkeyErrorMessage(new Error('Problema di rete')), 'Problema di rete')
})

test('formats passkey dates and handles missing values', () => {
  assert.equal(formatPasskeyDate(undefined), '—')
  assert.equal(formatPasskeyDate('non una data'), '—')
  assert.match(formatPasskeyDate('2026-12-09T10:30:00Z'), /09\/12\/2026/)
})
