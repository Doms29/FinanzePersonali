import type { FormEvent } from 'react'
import type { Recurring, TxType } from '../types'
import type { ActionContext } from './useFinanceData'
import { emptyRecurring, monthNow, today } from '../lib/format'
import { errorMessage } from '../lib/errorMessage'
import { supabase } from '../lib/supabase'
import { useEffect, useRef, useState } from 'react'

/** Ricorrenze: modulo, salvataggio, eliminazione e generazione dei movimenti in scadenza (sul server). */
export function useRecurringActions({ session, messages, data }: ActionContext) {
  const { setBusy, setError, setNotice } = messages
  const { recurring, categories, loadAll, accountCurrency } = data
  const autoGenerationDone = useRef(false)
  const [recForm, setRecForm] = useState(emptyRecurring())
  const [editingRec, setEditingRec] = useState<string | null>(null)

  async function ensureCategory(name: string, kind: TxType) {
    if (!supabase || !session || !name.trim()) return
    const scope = kind === 'transfer' ? 'transfer' : kind
    const exists = categories.some(
      c =>
        c.name.toLocaleLowerCase('it') === name.trim().toLocaleLowerCase('it') &&
        (c.kind === scope || c.kind === 'both'),
    )
    if (!exists) {
      const { error } = await supabase
        .from('categories')
        .insert({ user_id: session.user.id, name: name.trim(), kind: scope })
      if (error && error.code !== '23505') throw error
    }
  }
  async function saveRecurring(e: FormEvent) {
    e.preventDefault()
    if (!supabase || !session) return
    if (Number(recForm.amount) <= 0) {
      setError('Inserisci un importo valido.')
      return
    }
    if (
      recForm.type === 'transfer' &&
      (!recForm.account_id || !recForm.to_account_id || recForm.account_id === recForm.to_account_id)
    ) {
      setError('Seleziona due conti diversi per il giroconto.')
      return
    }
    if (recForm.type === 'transfer' && accountCurrency(recForm.account_id) !== accountCurrency(recForm.to_account_id)) {
      setError(
        'I due conti usano valute diverse. Per ora registra un’uscita e un’entrata separate, con gli importi convertiti corretti.',
      )
      return
    }
    setBusy(true)
    setError('')
    try {
      await ensureCategory(recForm.category, recForm.type)
      const currency = recForm.account_id ? accountCurrency(recForm.account_id) : recForm.currency
      const payload = {
        description: recForm.description.trim(),
        amount: Number(recForm.amount),
        currency,
        type: recForm.type,
        category: recForm.category.trim() || null,
        account_id: recForm.account_id || null,
        to_account_id: recForm.type === 'transfer' ? recForm.to_account_id || null : null,
        frequency: recForm.frequency,
        interval_count: Math.max(1, Math.min(999, Number(recForm.interval_count) || 1)),
        next_due: recForm.next_due,
        active: recForm.active,
        day_of_month: Number(recForm.day_of_month),
        start_date: recForm.start_date || null,
        end_date: recForm.end_date || null,
        notes: recForm.notes.trim(),
      }
      const result = editingRec
        ? await supabase.from('recurring_rules').update(payload).eq('id', editingRec)
        : await supabase.from('recurring_rules').insert({ ...payload, user_id: session.user.id })
      if (result.error) throw result.error
      if (editingRec && recForm.frequency === 'monthly' && Number(recForm.interval_count) === 1) {
        const [year, month] = monthNow().split('-').map(Number)
        const lastDay = new Date(year, month, 0).getDate()
        const txDate = `${monthNow()}-${String(Math.min(Number(recForm.day_of_month) || 1, lastDay)).padStart(2, '0')}`
        const firstDay = `${monthNow()}-01`
        const nextMonthDate = new Date(year, month, 1)
        const afterMonth = `${nextMonthDate.getFullYear()}-${String(nextMonthDate.getMonth() + 1).padStart(2, '0')}-01`
        const sync = await supabase
          .from('transactions')
          .update({
            description: payload.description,
            amount: payload.amount,
            currency: payload.currency,
            type: payload.type,
            category: payload.category,
            account_id: payload.account_id,
            to_account_id: payload.to_account_id,
            occurred_on: txDate,
          })
          .eq('recurring_rule_id', editingRec)
          .gte('occurred_on', firstDay)
          .lt('occurred_on', afterMonth)
        if (sync.error) throw sync.error
      }
      setRecForm(emptyRecurring())
      setEditingRec(null)
      setNotice('Ricorrenza salvata.')
      await loadAll()
    } catch (e) {
      setError(errorMessage(e))
    }
    setBusy(false)
  }
  function editRecurring(r: Recurring) {
    setEditingRec(r.id)
    setRecForm({
      description: r.description,
      amount: String(r.amount),
      currency: accountCurrency(r.account_id, r.currency),
      type: r.type,
      category: r.category ?? '',
      account_id: r.account_id ?? '',
      to_account_id: r.to_account_id ?? '',
      frequency: r.frequency,
      interval_count: String(r.interval_count ?? 1),
      next_due: r.next_due,
      active: r.active,
      day_of_month: r.day_of_month || 1,
      start_date: r.start_date ?? r.next_due,
      end_date: r.end_date ?? '',
      notes: r.notes ?? '',
    })
  }
  async function deleteRecurring(id: string) {
    if (
      !supabase ||
      !window.confirm('Eliminare questa regola ricorrente? I movimenti già generati non verranno cancellati.')
    )
      return
    const { error } = await supabase.from('recurring_rules').delete().eq('id', id)
    if (error) setError(error.message)
    else {
      setNotice('Ricorrenza eliminata.')
      await loadAll()
    }
  }
  async function generateDue() {
    if (!supabase || !session) return
    setBusy(true)
    setError('')
    let generated = 0
    try {
      // La generazione avviene sul server (funzione SQL generate_due_recurring), la stessa usata
      // dall'app Android e dal job orario: qui la richiediamo subito, senza attendere il job.
      // La funzione crea al massimo 36 movimenti per regola a chiamata: si ripete finché serve.
      for (let round = 0; round < 10; round++) {
        const { data, error } = await supabase.rpc('generate_due_recurring')
        if (error) throw error
        const created = Number(data) || 0
        generated += created
        if (created === 0) break
      }
      setNotice(
        generated
          ? `Generati ${generated} movimenti ricorrenti.`
          : 'Non ci sono movimenti ricorrenti da generare oggi.',
      )
      await loadAll()
    } catch (e) {
      setError(errorMessage(e))
    }
    setBusy(false)
  }

  useEffect(() => {
    if (session && !autoGenerationDone.current && recurring.some(r => r.active && r.next_due <= today())) {
      autoGenerationDone.current = true
      void generateDue()
    }
  }, [session, recurring.length, recurring.map(r => r.next_due + String(r.active)).join('|')])

  return {
    autoGenerationDone,
    recForm,
    setRecForm,
    editingRec,
    setEditingRec,
    ensureCategory,
    saveRecurring,
    editRecurring,
    deleteRecurring,
    generateDue,
  }
}
