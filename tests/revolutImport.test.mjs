import test from 'node:test'
import assert from 'node:assert/strict'
import { defaultSourceLabel, findRecorded, isInternalMove, parseCsv, parseRevolutStatement, suggestCategory } from '../src/lib/revolutImport.ts'

// Estratto di esempio con dati inventati, nello stesso formato dell'export Revolut.
const HEADER = 'Type,Product,Started Date,Completed Date,Description,Amount,Fee,Currency,State,Balance'
const SAMPLE = [
  HEADER,
  'Transfer,Current,2026-12-03 12:15:28,2026-12-03 12:15:28,Pocket Withdrawal,20.00,0.00,EUR,COMPLETED,20.00',
  'Transfer,Current,2026-12-03 12:15:54,2026-12-03 12:15:54,To pocket EUR Vacanze from EUR,-20.00,0.00,EUR,COMPLETED,0.00',
  'Card Payment,Current,2026-12-04 19:02:11,2026-12-05 10:51:50,Supermercato Rossi,-23.40,0.00,EUR,COMPLETED,10.00',
  'Card Payment,Current,2026-12-04 19:02:11,2026-12-05 10:51:50,Supermercato Rossi,-23.40,0.00,EUR,COMPLETED,10.00',
  'Topup,Current,2026-12-07 21:10:36,2026-12-07 21:11:10,Top-up by *0000,50.00,0.00,EUR,COMPLETED,60.00',
  'Card Payment,Current,2026-12-08 09:00:00,,Bar Centrale,-1.20,0.00,EUR,PENDING,',
  'Card Payment,Current,2026-12-08 10:00:00,2026-12-08 10:00:00,Negozio,-5.00,0.00,EUR,REVERTED,60.00',
  'Card Payment,Current,2026-12-08 11:00:00,2026-12-08 11:00:00,Shop USA,-9.99,0.00,USD,COMPLETED,40.00',
  'Exchange,Current,2026-12-08 12:00:00,2026-12-08 12:00:00,Exchanged to USD,-10.00,0.00,EUR,COMPLETED,50.00',
  'Transfer,Savings,2026-12-01 01:20:51,2026-12-01 01:20:52,"Transfer to Mario Bianchi, affitto",-300.00,0.50,EUR,COMPLETED,1000.00',
  'Transfer,Savings,2026-12-03 12:15:28,2026-12-03 12:15:28,Pocket Withdrawal,-20.00,0.00,EUR,COMPLETED,980.00',
].join('\r\n')

test('parses quoted CSV fields, BOM and CRLF', () => {
  const rows = parseCsv('﻿a,b\r\n"x, y","say ""ciao"""\r\n\r\n')
  assert.deepEqual(rows, [['a', 'b'], ['x, y', 'say "ciao"']])
})

test('recognises moves between account and pockets', () => {
  assert.equal(isInternalMove('Transfer', 'Pocket Withdrawal'), true)
  assert.equal(isInternalMove('Transfer', 'To pocket EUR Umazing from EUR'), true)
  assert.equal(isInternalMove('Transfer', 'Transfer to Mario Bianchi'), false)
  assert.equal(isInternalMove('Card Payment', 'Pocket Withdrawal'), false)
})

test('imports completed movements and explains what was skipped', async () => {
  const parsed = await parseRevolutStatement(SAMPLE, 'EUR')
  assert.equal(parsed.rows, 11)
  assert.deepEqual(parsed.skipped, { internal: 3, pending: 1, failed: 1, currency: 1, exchange: 1, zero: 0 })
  assert.deepEqual(parsed.candidates.map(c => [c.date, c.type, c.amount, c.description, c.product]), [
    ['2026-12-04', 'expense', 23.4, 'Supermercato Rossi', 'Current'],
    ['2026-12-04', 'expense', 23.4, 'Supermercato Rossi', 'Current'],
    ['2026-12-07', 'income', 50, 'Top-up by *0000', 'Current'],
    ['2026-12-01', 'expense', 300, 'Transfer to Mario Bianchi, affitto', 'Savings'],
    ['2026-12-01', 'expense', 0.5, 'Commissione Revolut · Transfer to Mario Bianchi, affitto', 'Savings'],
  ])
  assert.deepEqual(parsed.products, ['Current', 'Savings'])
  assert.deepEqual(parsed.period, { from: '2026-12-01', to: '2026-12-07' })
})

test('gives every row a stable id, distinct for identical rows', async () => {
  const a = await parseRevolutStatement(SAMPLE, 'EUR')
  const b = await parseRevolutStatement(SAMPLE, 'EUR')
  const ids = a.candidates.map(c => c.externalId)
  assert.deepEqual(ids, b.candidates.map(c => c.externalId), 'stesso file, stessi id: la seconda importazione salta tutto')
  assert.equal(new Set(ids).size, ids.length, 'due pagamenti identici restano due movimenti')
  assert.ok(ids.every(id => /^revolut:[0-9a-f]{32}(:fee)?$/.test(id)))
})

test('rejects files that are not an English Revolut statement', async () => {
  await assert.rejects(parseRevolutStatement('Data,Importo\n2026-12-01,5', 'EUR'), /mancano le colonne/)
  await assert.rejects(parseRevolutStatement(`${HEADER}\nCard Payment,Current,2026-12-01 10:00:00,,X,abc,0,EUR,COMPLETED,0`, 'EUR'), /importo non valido/)
})

test('uses the account currency to keep only matching rows', async () => {
  const parsed = await parseRevolutStatement(SAMPLE, 'USD')
  assert.deepEqual(parsed.candidates.map(c => c.description), ['Shop USA'])
})

test('labels the source and suggests categories from history', () => {
  assert.equal(defaultSourceLabel('Current'), 'Revolut · Conto corrente')
  assert.equal(defaultSourceLabel('Savings'), 'Revolut · Risparmi')
  const history = [
    { description: 'AMAZON', category_id: 'c1', category: 'Acquisti', occurred_on: '2026-10-01' },
    { description: 'Amazon ', category_id: 'c2', category: 'Regali', occurred_on: '2026-11-20' },
    { description: 'Bar', category_id: null, category: null, occurred_on: '2026-11-21' },
  ]
  assert.deepEqual(suggestCategory('Amazon', history), { category_id: 'c2', category: 'Regali' })
  assert.equal(suggestCategory('Bar', history), null)
  assert.equal(suggestCategory('Sconosciuto', history), null)
})

test('flags rows already recorded by hand or from notifications, one movement per row', () => {
  const row = (externalId, date, amount, type = 'expense') => ({ externalId, date, amount, type })
  const tx = (occurred_on, amount, extra = {}) => ({ type: 'expense', amount, occurred_on, account_id: 'rev', ...extra })
  const recorded = [
    tx('2026-12-24', 1.2, { external_id: 'revolut-notif:abc' }),
    tx('2026-12-20', 21.96),
    tx('2026-12-24', 50, { account_id: 'altro' }),
    tx('2026-12-24', 60, { external_id: 'revolut:def' }),
    tx('2026-12-24', 70, { is_adjustment: true }),
  ]
  const rows = [row('caffe1', '2026-12-24', 1.2), row('caffe2', '2026-12-24', 1.2), row('claude', '2026-12-23', 21.96),
    row('entrata', '2026-12-20', 21.96, 'income'), row('altro', '2026-12-24', 50), row('importato', '2026-12-24', 60), row('rettifica', '2026-12-24', 70)]
  assert.deepEqual([...findRecorded(rows, recorded, 'rev')], ['caffe1', 'claude'])
})
