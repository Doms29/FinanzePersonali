import type { FormEvent } from 'react'
import type { Tab, Tx } from '../types'
import type { ActionContext } from './useFinanceData'
import type { TxSplit } from '../lib/splits'
import { RECEIPTS_BUCKET, compressReceipt, newReceiptPath } from '../lib/receipts'
import { emptyTx, euro, today, txKindLabel } from '../lib/format'
import { errorMessage } from '../lib/errorMessage'
import { largestPart, validSplits } from '../lib/splits'
import { supabase } from '../lib/supabase'
import { useRef, useState } from 'react'

/** Per quanto resta visibile l'avviso "Movimento eliminato · Annulla". */
const UNDO_DELETE_MS = 6000

/** Movimenti: modulo, scontrini, eliminazione con "Annulla", backup ed esportazione CSV. */
export function useTransactionActions({ session, messages, data }: ActionContext, setTab: (tab: Tab) => void) {
  const { setBusy, setError, setNotice } = messages
  const { accounts, transactions, recurring, goals, categories, budgets, debts, loadAll, accountCurrency } = data
  const [deletedTx, setDeletedTx] = useState<Tx | null>(null)
  // Scontrino nel modulo movimento: file nuovo scelto, scontrino già salvato, richiesta di rimozione.
  const [receiptFile, setReceiptFile] = useState<File | null>(null)
  const [editingReceiptPath, setEditingReceiptPath] = useState<string | null>(null)
  const [receiptRemoved, setReceiptRemoved] = useState(false)
  const [receiptView, setReceiptView] = useState<{ url: string; title: string } | null>(null)
  const undoTimer = useRef<number | undefined>(undefined)
  const pendingDeleted = useRef<Tx | null>(null)
  const [txForm, setTxForm] = useState(emptyTx())
  const [editingTx, setEditingTx] = useState<string | null>(null)
  const [showTxForm, setShowTxForm] = useState(false)

  function newTransaction() {
    setEditingTx(null)
    setShowTxForm(true)
    // Il conto non è già scelto: è così che le spese finivano su quello sbagliato.
    setTxForm(emptyTx())
    resetReceiptForm(null)
    setError('')
    setNotice('')
  }
  function editTransaction(t: Tx) {
    setShowTxForm(true)
    setEditingTx(t.id)
    setTxForm({
      description: t.description,
      amount: String(t.amount),
      currency: accountCurrency(t.account_id, t.currency),
      type: t.type,
      occurred_on: t.occurred_on,
      category: t.category_id ?? (t.category ? '__legacy__' : ''),
      categoryLegacy: t.category ?? '',
      account_id: t.account_id ?? '',
      to_account_id: t.to_account_id ?? '',
      notes: t.notes ?? '',
      person_debt_id: t.person_debt_id ?? '',
      splits: validSplits(t.splits, Number(t.amount), t.type)
        ? t.splits.map(p => ({ category: p.category_id ?? `legacy:${p.category}`, amount: String(p.amount) }))
        : [],
    })
    resetReceiptForm(t.receipt_path ?? null)
    setError('')
    setNotice('')
    setTab('transactions')
  }
  async function saveTransaction(e: FormEvent) {
    e.preventDefault()
    if (!supabase || !session) return
    if (Number(txForm.amount) <= 0) {
      setError('Inserisci un importo maggiore di zero.')
      return
    }
    if (
      txForm.type === 'transfer' &&
      (!txForm.account_id || !txForm.to_account_id || txForm.account_id === txForm.to_account_id)
    ) {
      setError('Per un giroconto seleziona due conti diversi.')
      return
    }
    if (txForm.type === 'transfer' && accountCurrency(txForm.account_id) !== accountCurrency(txForm.to_account_id)) {
      setError(
        'I due conti usano valute diverse. Per ora registra un’uscita e un’entrata separate, così puoi inserire gli importi convertiti corretti.',
      )
      return
    }
    // Movimento diviso: ogni parte ha categoria e importo, e la somma deve tornare con l'importo.
    let splits: TxSplit[] | null = null
    if (txForm.type !== 'transfer' && txForm.splits.length > 0) {
      const parts = txForm.splits.map(row => {
        const category = categories.find(c => c.id === row.category)
        const legacy = row.category.startsWith('legacy:') ? row.category.slice('legacy:'.length) : ''
        return {
          category: category?.name ?? legacy,
          category_id: category?.id ?? null,
          amount: Math.round(Number(String(row.amount).replace(',', '.')) * 100) / 100,
        }
      })
      if (parts.length < 2) return setError('Per dividere il movimento servono almeno due categorie.')
      if (parts.some(p => !p.category || !(p.amount > 0)))
        return setError('Scegli una categoria e un importo maggiore di zero per ogni parte.')
      const partsTotal = parts.reduce((s, p) => s + p.amount, 0)
      if (!validSplits(parts, Number(txForm.amount), txForm.type))
        return setError(
          `La somma delle parti (${euro(partsTotal, txForm.currency)}) deve essere uguale all’importo (${euro(Number(txForm.amount), txForm.currency)}).`,
        )
      splits = parts
    }
    const hadSplits = Boolean(editingTx && transactions.find(t => t.id === editingTx)?.splits)
    setBusy(true)
    setError('')
    let uploadedPath: string | null = null
    try {
      // Prima si carica la foto nuova, poi si salva il movimento che la indica.
      let receiptPath = receiptRemoved ? null : editingReceiptPath
      if (receiptFile) {
        const photo = await compressReceipt(receiptFile)
        uploadedPath = newReceiptPath(session.user.id)
        const upload = await supabase.storage
          .from(RECEIPTS_BUCKET)
          .upload(uploadedPath, photo, { contentType: 'image/jpeg', upsert: false })
        if (upload.error) throw new Error(`Caricamento dello scontrino non riuscito: ${upload.error.message}`)
        receiptPath = uploadedPath
      }
      const selectedCategory = categories.find(c => c.id === txForm.category)
      const currency = txForm.account_id ? accountCurrency(txForm.account_id) : txForm.currency
      // Con le parti, le colonne classiche prendono la parte più grande (per le versioni vecchie delle app).
      const main = splits ? largestPart(splits) : null
      const payload = {
        description: txForm.description.trim(),
        amount: Number(txForm.amount),
        currency,
        type: txForm.type,
        occurred_on: txForm.occurred_on,
        category_id: main ? (main.category_id ?? null) : (selectedCategory?.id ?? null),
        category: main
          ? main.category
          : (selectedCategory?.name ??
            (txForm.category === '__legacy__' ? txForm.categoryLegacy.trim() || null : null)),
        ...(splits || hadSplits ? { splits } : {}),
        account_id: txForm.account_id || null,
        to_account_id: txForm.type === 'transfer' ? txForm.to_account_id || null : null,
        notes: txForm.notes.trim() || null,
        ...(txForm.person_debt_id || transactions.find(t => t.id === editingTx)?.person_debt_id ? { person_debt_id: txForm.person_debt_id || null } : {}),
        // Inviato solo se cambia: i movimenti senza scontrino non dipendono dalla colonna.
        ...(receiptPath !== editingReceiptPath ? { receipt_path: receiptPath } : {}),
      }
      const result = editingTx
        ? await supabase.from('transactions').update(payload).eq('id', editingTx)
        : await supabase.from('transactions').insert({ ...payload, user_id: session.user.id })
      if (result.error) throw result.error
      // Il file sostituito o rimosso non serve più.
      if (editingReceiptPath && editingReceiptPath !== receiptPath) removeReceiptFile(editingReceiptPath)
      setNotice(editingTx ? 'Movimento aggiornato.' : 'Movimento salvato correttamente.')
      setTxForm(emptyTx())
      resetReceiptForm(null)
      setEditingTx(null)
      setShowTxForm(false)
      await loadAll()
    } catch (e) {
      if (uploadedPath) removeReceiptFile(uploadedPath)
      setError(errorMessage(e))
    }
    setBusy(false)
  }
  function resetReceiptForm(existingPath: string | null) {
    setReceiptFile(null)
    setReceiptRemoved(false)
    setEditingReceiptPath(existingPath)
  }
  function removeReceiptFile(path: string) {
    void supabase?.storage.from(RECEIPTS_BUCKET).remove([path])
  }
  /** Link firmato valido 2 minuti: il bucket è privato. */
  async function openReceipt(path: string, title: string) {
    if (!supabase) return
    const { data, error } = await supabase.storage.from(RECEIPTS_BUCKET).createSignedUrl(path, 120)
    if (error || !data) return setError(`Scontrino non disponibile: ${error?.message ?? 'errore sconosciuto'}`)
    setReceiptView({ url: data.signedUrl, title: title || 'Scontrino' })
  }
  // Eliminazione immediata; per qualche secondo l'avviso "Annulla" reinserisce la stessa riga (stesso id).
  async function deleteTransaction(id: string) {
    if (!supabase) return
    const row = transactions.find(t => t.id === id)
    const { error } = await supabase.from('transactions').delete().eq('id', id)
    if (error) return setError(error.message)
    finalizeDeletedTx()
    if (row) {
      setNotice('')
      setDeletedTx(row)
      pendingDeleted.current = row
      undoTimer.current = window.setTimeout(finalizeDeletedTx, UNDO_DELETE_MS)
    } else setNotice('Movimento eliminato.')
    await loadAll()
  }
  /** Chiude l'avviso "Annulla". Il movimento resta 30 giorni nel cestino, con la sua foto. */
  function finalizeDeletedTx() {
    window.clearTimeout(undoTimer.current)
    pendingDeleted.current = null
    setDeletedTx(null)
  }
  async function undoDeleteTransaction() {
    const row = pendingDeleted.current
    window.clearTimeout(undoTimer.current)
    pendingDeleted.current = null
    setDeletedTx(null)
    if (!supabase || !row) return
    const { error } = await supabase.from('transactions').insert(row)
    if (error) return setError(`Ripristino non riuscito: ${error.message}`)
    setNotice('Movimento ripristinato.')
    await loadAll()
  }
  function dismissDeletedTx() {
    finalizeDeletedTx()
  }
  function backupJson() {
    const backup = {
      format: 'finanze-personali-cloud-backup',
      version: 1,
      exported_at: new Date().toISOString(),
      accounts,
      transactions,
      recurring_rules: recurring,
      savings_goals: goals,
      categories,
      budgets,
      person_debts: debts,
    }
    const blob = new Blob([JSON.stringify(backup, null, 2)], { type: 'application/json;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `finanze-personali-backup-${today()}.json`
    a.click()
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
    setNotice('Backup JSON scaricato sul dispositivo.')
  }

  function txCsv() {
    const headers = [
      'Data',
      'Tipo',
      'Descrizione',
      'Categoria',
      'Importo',
      'Valuta',
      'Conto',
      'Conto destinazione',
      'Note',
    ]
    const lines = transactions.map(t => [
      t.occurred_on,
      txKindLabel(t),
      t.description,
      t.category ?? '',
      String(t.amount),
      accountCurrency(t.account_id, t.currency),
      accounts.find(a => a.id === t.account_id)?.name ?? '',
      accounts.find(a => a.id === t.to_account_id)?.name ?? '',
      t.notes ?? '',
    ])
    const csv = [headers, ...lines]
      .map(row => row.map(v => '"' + String(v ?? '').replace(/"/g, '""') + '"').join(';'))
      .join('\r\n')
    const blob = new Blob(['\ufeff' + csv], { type: 'text/csv;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = 'finanze-personali-movimenti.csv'
    a.click()
    URL.revokeObjectURL(url)
  }

  return {
    deletedTx,
    undoDeleteTransaction,
    dismissDeletedTx,
    receiptFile,
    setReceiptFile,
    editingReceiptPath,
    receiptRemoved,
    setReceiptRemoved,
    receiptView,
    setReceiptView,
    openReceipt,
    txForm,
    setTxForm,
    editingTx,
    setEditingTx,
    showTxForm,
    setShowTxForm,
    newTransaction,
    editTransaction,
    saveTransaction,
    deleteTransaction,
    backupJson,
    txCsv,
  }
}
