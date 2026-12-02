import test from 'node:test'
import assert from 'node:assert/strict'
import { errorMessage } from '../src/lib/errorMessage.ts'

test('formats structured Supabase errors instead of showing [object Object]', () => {
  assert.equal(errorMessage({ message: 'Network request failed', code: 'FETCH_ERROR' }), 'Network request failed')
})

test('explains expired sessions in Italian', () => {
  assert.equal(errorMessage({ message: 'JWT expired', code: 'PGRST301' }), 'La sessione è scaduta. Esci e accedi di nuovo per continuare.')
})

test('provides a useful fallback for empty and primitive errors', () => {
  assert.equal(errorMessage({}), 'Si è verificato un errore imprevisto. Riprova.')
  assert.equal(errorMessage(new Error('Problema di rete')), 'Problema di rete')
})
