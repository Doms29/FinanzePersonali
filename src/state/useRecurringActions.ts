import type { FormEvent } from 'react'
import type { Recurring, TxType } from '../types'
import type { SettleChoice } from '../components/SettleRecurringDialog'
import type { ActionContext } from './useFinanceData'
import { dateLabel, emptyRecurring, today } from '../lib/format'
import { errorMessage } from '../lib/errorMessage'
import { supabase } from '../lib/supabase'
import { spreadMonths } from '../lib/moneyTools'
import { useEffect, useRef, useState } from 'react'

/** Ricorrenze: modulo, salvataggio, eliminazione e generazione dei movimenti in scadenza (sul server). */
export function useRecurringActions({ session, messages, data }: ActionContext) {
  const { setBusy, setError, setNotice } = messages
  const { recurring, categories, loadAll, accountCurrency } = data
  const autoGenerationDone = useRef(false)
  const [recForm, setRecForm] = useState(emptyRecurring())
  const [editingRec, setEditingRec] = useState<string | null>(null)
  const [settlingRule, setSettlingRule] = useState<Recurring | null>(null)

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
        ...(recForm.spread_monthly || recurring.find(r => r.id === editingRec)?.spread_monthly ? { spread_monthly: recForm.spread_monthly && spreadMonths({ frequency: recForm.frequency, interval_count: Number(recForm.interval_count) }) !== null } : {}),
      }
      const result = editingRec
        ? await supabase.from('recurring_rules').update(payload).eq('id', editingRec)
        : await supabase.from('recurring_rules').insert({ ...payload, user_id: session.user.id })
      if (result.error) throw result.error
      // I movimenti già registrati non si toccano: la modifica vale dalle prossime volte.
      setRecForm(emptyRecurring())
      setEditingRec(null)
      setNotice(editingRec ? 'Ricorrenza salvata: vale dalle prossime volte.' : 'Ricorrenza salvata.')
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
      spread_monthly: r.spread_monthly ?? false,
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
  /**
   * "Già ricevuto / Già pagato": il server crea il movimento (o lo salta) e passa alla data successiva.
   * La data prevista fa da controllo: se è già stata gestita altrove, il server si ferma.
   */
  async function settleRecurring(rule: Recurring, choice: SettleChoice) {
    if (!supabase || !session) return
    setBusy(true)
    setError('')
    try {
      const { data, error } = await supabase.rpc('settle_recurring_occurrence', {
        p_rule_id: rule.id,
        p_due: rule.next_due,
        p_record: choice.record,
        p_date: choice.record ? choice.date : null,
        p_amount: choice.record ? choice.amount : null,
      })
      if (error) throw error
      setSettlingRule(null)
      const done = choice.record ? 'movimento aggiunto' : 'questa volta non verrà aggiunto'
      setNotice(
        `${rule.description}: ${done}. ${data ? `Prossima data: ${dateLabel(String(data))}.` : 'La ricorrenza è finita.'}`,
      )
      await loadAll()
    } finally {
      setBusy(false)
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
        generated === 0
          ? 'Tutto aggiornato: oggi non c’è nessuna ricorrenza da aggiungere.'
          : generated === 1
            ? 'Aggiunto 1 movimento ricorrente.'
            : `Aggiunti ${generated} movimenti ricorrenti.`,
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
    settlingRule,
    setSettlingRule,
    settleRecurring,
  }
}
