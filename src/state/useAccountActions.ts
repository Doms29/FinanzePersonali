import type { FormEvent } from 'react'
import type { Currency } from '../lib/currency'
import type { ActionContext } from './useFinanceData'
import { supabase } from '../lib/supabase'
import { useState } from 'react'

/** Conti: modulo, salvataggio ed eliminazione. */
export function useAccountActions({ session, messages, data }: ActionContext) {
  const { setBusy, setError, setNotice } = messages
  const { accounts, transactions, recurring, loadAll, accountCurrency } = data
  const [accountForm, setAccountForm] = useState({
    name: '',
    opening_balance: '0',
    currency: 'EUR' as Currency,
    notes: '',
  })
  const [editingAccount, setEditingAccount] = useState<string | null>(null)

  async function saveAccount(e: FormEvent) {
    e.preventDefault()
    if (!supabase || !session || !accountForm.name.trim()) return
    setBusy(true)
    setError('')
    const payload = {
      name: accountForm.name.trim(),
      opening_balance: Number(accountForm.opening_balance) || 0,
      currency: accountForm.currency,
      notes: accountForm.notes.trim(),
    }
    const changedCurrency = editingAccount && accountCurrency(editingAccount) !== accountForm.currency
    const hasActivity =
      editingAccount &&
      (transactions.some(t => t.account_id === editingAccount || t.to_account_id === editingAccount) ||
        recurring.some(r => r.account_id === editingAccount || r.to_account_id === editingAccount))
    if (changedCurrency && hasActivity) {
      setError(
        'Non puoi cambiare valuta a un conto che ha già movimenti o ricorrenze: i saldi esistenti restano nella valuta originale.',
      )
      setBusy(false)
      return
    }
    const result = editingAccount
      ? await supabase.from('accounts').update(payload).eq('id', editingAccount)
      : await supabase.from('accounts').insert({ ...payload, user_id: session.user.id })
    if (result.error) setError(result.error.message)
    else {
      setAccountForm({ name: '', opening_balance: '0', currency: 'EUR', notes: '' })
      setEditingAccount(null)
      setNotice('Conto salvato.')
      await loadAll()
    }
    setBusy(false)
  }
  async function deleteAccount(id: string) {
    if (!supabase) return
    if (accounts.length <= 1) {
      setError('Deve rimanere almeno un conto.')
      return
    }
    const usedByTransactions = transactions.some(t => t.account_id === id || t.to_account_id === id)
    const usedByRecurring = recurring.some(r => r.account_id === id || r.to_account_id === id)
    if (usedByTransactions || usedByRecurring) {
      setError('Non puoi eliminare un conto collegato a movimenti o ricorrenze. Modifica prima i collegamenti.')
      return
    }
    if (!window.confirm('Eliminare il conto selezionato?')) return
    const { error } = await supabase.from('accounts').delete().eq('id', id)
    if (error) setError(error.message)
    else {
      setNotice('Conto eliminato.')
      await loadAll()
    }
  }

  return { accountForm, setAccountForm, editingAccount, setEditingAccount, saveAccount, deleteAccount }
}
