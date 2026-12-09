import type { FormEvent } from 'react'
import type { Goal } from '../types'
import type { ActionContext } from './useFinanceData'
import { emptyGoal, euro } from '../lib/format'
import { errorMessage } from '../lib/errorMessage'
import { parseEuroAmount } from '../lib/money'
import { supabase } from '../lib/supabase'
import { useEffect, useRef, useState } from 'react'

/** Obiettivi di risparmio: modulo, quote aggiunte (finestra accessibile da tastiera) ed eliminazione. */
export function useGoalActions({ session, messages, data }: ActionContext) {
  const { busy, setBusy, setError, setNotice } = messages
  const { goals, loadAll } = data
  const [goalForm, setGoalForm] = useState(emptyGoal())
  const [editingGoal, setEditingGoal] = useState<string | null>(null)
  const [goalSaving, setGoalSaving] = useState<Goal | null>(null)
  const [goalSavingAmount, setGoalSavingAmount] = useState('')
  const [goalSavingError, setGoalSavingError] = useState('')
  const goalSavingInput = useRef<HTMLInputElement | null>(null)
  const goalSavingDialog = useRef<HTMLElement | null>(null)
  const goalSavingTrigger = useRef<HTMLButtonElement | null>(null)

  useEffect(() => {
    if (!goalSaving) {
      goalSavingTrigger.current?.focus()
      goalSavingTrigger.current = null
      return
    }
    goalSavingInput.current?.focus()
    const handleDialogKeys = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !busy) {
        setGoalSaving(null)
        setGoalSavingError('')
        return
      }
      if (event.key !== 'Tab') return
      const focusable = goalSavingDialog.current?.querySelectorAll<HTMLElement>(
        'button:not(:disabled), input:not(:disabled)',
      )
      if (!focusable?.length) return
      const first = focusable[0],
        last = focusable[focusable.length - 1]
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault()
        last.focus()
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault()
        first.focus()
      }
    }
    window.addEventListener('keydown', handleDialogKeys)
    return () => window.removeEventListener('keydown', handleDialogKeys)
  }, [goalSaving, busy])

  async function saveGoal(e: FormEvent) {
    e.preventDefault()
    if (!supabase || !session) return
    if (Number(goalForm.target_amount) <= 0 || Number(goalForm.current_amount) < 0) {
      setError('Controlla gli importi dell’obiettivo.')
      return
    }
    const savedGoal = goals.find(goal => goal.id === editingGoal)
    if (
      savedGoal &&
      (savedGoal.currency ?? 'EUR') !== goalForm.currency &&
      (Number(savedGoal.target_amount) > 0 || Number(savedGoal.current_amount) > 0)
    ) {
      setError(
        'Per cambiare valuta a un obiettivo esistente, crea un nuovo obiettivo nella valuta desiderata: così gli importi salvati non cambiano significato.',
      )
      return
    }
    setBusy(true)
    setError('')
    const payload = {
      name: goalForm.name.trim(),
      target_amount: Number(goalForm.target_amount),
      current_amount: Number(goalForm.current_amount),
      currency: goalForm.currency,
      target_date: goalForm.target_date || null,
      notes: goalForm.notes.trim(),
    }
    const result = editingGoal
      ? await supabase.from('savings_goals').update(payload).eq('id', editingGoal)
      : await supabase.from('savings_goals').insert({ ...payload, user_id: session.user.id })
    if (result.error) setError(result.error.message)
    else {
      setGoalForm(emptyGoal())
      setEditingGoal(null)
      setNotice('Obiettivo salvato.')
      await loadAll()
    }
    setBusy(false)
  }
  function editGoal(g: Goal) {
    setEditingGoal(g.id)
    setGoalForm({
      name: g.name,
      target_amount: String(g.target_amount),
      current_amount: String(g.current_amount),
      currency: g.currency ?? 'EUR',
      target_date: g.target_date ?? '',
      notes: g.notes ?? '',
    })
  }
  function addGoalSaving(goal: Goal, trigger: HTMLButtonElement) {
    goalSavingTrigger.current = trigger
    setGoalSaving(goal)
    setGoalSavingAmount('')
    setGoalSavingError('')
    setError('')
    setNotice('')
  }
  async function saveGoalSaving(event: FormEvent) {
    event.preventDefault()
    if (!supabase || !goalSaving) return
    const amount = parseEuroAmount(goalSavingAmount)
    if (amount === null || amount <= 0) {
      setGoalSavingError('Inserisci una quota maggiore di zero.')
      return
    }
    setBusy(true)
    setGoalSavingError('')
    try {
      const { error } = await supabase
        .from('savings_goals')
        .update({ current_amount: Number(goalSaving.current_amount) + amount })
        .eq('id', goalSaving.id)
      if (error) throw error
      setGoalSaving(null)
      setGoalSavingAmount('')
      setNotice(`Aggiunti ${euro(amount)} a “${goalSaving.name}”.`)
      await loadAll()
    } catch (error) {
      setGoalSavingError(errorMessage(error))
    } finally {
      setBusy(false)
    }
  }
  async function deleteGoal(id: string) {
    if (!supabase || !window.confirm('Eliminare questo obiettivo?')) return
    const { error } = await supabase.from('savings_goals').delete().eq('id', id)
    if (error) setError(error.message)
    else {
      setNotice('Obiettivo eliminato.')
      await loadAll()
    }
  }

  return {
    goalForm,
    setGoalForm,
    editingGoal,
    setEditingGoal,
    goalSaving,
    setGoalSaving,
    goalSavingAmount,
    setGoalSavingAmount,
    goalSavingError,
    setGoalSavingError,
    goalSavingInput,
    goalSavingDialog,
    goalSavingTrigger,
    saveGoal,
    editGoal,
    addGoalSaving,
    saveGoalSaving,
    deleteGoal,
  }
}
