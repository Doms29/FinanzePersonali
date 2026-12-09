import type { FormEvent } from 'react'
import type { Budget, BudgetProgress } from '../lib/budgets'
import type { Currency } from '../lib/currency'
import type { ActionContext } from './useFinanceData'
import { errorMessage } from '../lib/errorMessage'
import { parseEuroAmount } from '../lib/money'
import { supabase } from '../lib/supabase'
import { useState } from 'react'

/** Categorie e budget mensili per categoria. */
export function useCategoryActions({ session, messages, data }: ActionContext, displayCurrency: Currency) {
  const { setBusy, setError, setNotice } = messages
  const { budgets, loadAll } = data
  const [categoryForm, setCategoryForm] = useState({ name: '', kind: 'both' })
  const emptyBudget = () => ({ category_id: '', amount: '', currency: displayCurrency as Currency })
  const [budgetForm, setBudgetForm] = useState(emptyBudget)
  const [editingBudget, setEditingBudget] = useState<string | null>(null)

  async function addCategory(e: FormEvent) {
    e.preventDefault()
    if (!supabase || !session || !categoryForm.name.trim()) return
    const { error } = await supabase
      .from('categories')
      .insert({ user_id: session.user.id, name: categoryForm.name.trim(), kind: categoryForm.kind })
    if (error) setError(error.message)
    else {
      setCategoryForm({ name: '', kind: 'both' })
      setNotice('Categoria aggiunta.')
      await loadAll()
    }
  }
  async function saveBudget(e: FormEvent) {
    e.preventDefault()
    if (!supabase || !session) return
    const amount = parseEuroAmount(budgetForm.amount)
    if (!budgetForm.category_id) {
      setError('Scegli la categoria del budget.')
      return
    }
    if (amount === null || amount <= 0) {
      setError('Inserisci un importo mensile maggiore di zero.')
      return
    }
    setBusy(true)
    setError('')
    const payload = { category_id: budgetForm.category_id, amount, currency: budgetForm.currency }
    const result = editingBudget
      ? await supabase.from('budgets').update(payload).eq('id', editingBudget)
      : await supabase.from('budgets').insert({ ...payload, user_id: session.user.id })
    if (result.error)
      setError(
        result.error.code === '23505'
          ? 'Esiste già un budget per questa categoria: modificalo dall’elenco.'
          : errorMessage(result.error),
      )
    else {
      setBudgetForm(emptyBudget())
      setEditingBudget(null)
      setNotice(editingBudget ? 'Budget aggiornato.' : 'Budget creato.')
      await loadAll()
    }
    setBusy(false)
  }
  function editBudget(b: Budget) {
    setEditingBudget(b.id)
    setBudgetForm({ category_id: b.category_id, amount: String(b.amount).replace('.', ','), currency: b.currency })
    setError('')
    setNotice('')
  }
  async function deleteBudget(b: BudgetProgress) {
    if (!supabase || !window.confirm(`Eliminare il budget di “${b.categoryName}”? I movimenti non vengono modificati.`))
      return
    const { error } = await supabase.from('budgets').delete().eq('id', b.budget.id)
    if (error) setError(errorMessage(error))
    else {
      if (editingBudget === b.budget.id) {
        setEditingBudget(null)
        setBudgetForm(emptyBudget())
      }
      setNotice('Budget eliminato.')
      await loadAll()
    }
  }
  async function deleteCategory(id: string) {
    const hasBudget = budgets.some(b => b.category_id === id)
    if (
      !supabase ||
      !window.confirm(
        `Eliminare questa categoria?${hasBudget ? ' Verrà eliminato anche il suo budget mensile.' : ''} Lo storico dei movimenti manterrà il testo della categoria.`,
      )
    )
      return
    const { error } = await supabase.from('categories').delete().eq('id', id)
    if (error) setError(error.message)
    else {
      setNotice('Categoria eliminata.')
      await loadAll()
    }
  }

  return {
    categoryForm,
    setCategoryForm,
    emptyBudget,
    budgetForm,
    setBudgetForm,
    editingBudget,
    setEditingBudget,
    addCategory,
    saveBudget,
    editBudget,
    deleteBudget,
    deleteCategory,
  }
}
