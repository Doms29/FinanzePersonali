import type { Account, Category, Goal, Recurring, Tx } from '../types'
import type { Budget } from '../lib/budgets'
import type { Currency } from '../lib/currency'
import type { Session } from '@supabase/supabase-js'
import type { Messages } from './useMessages'
import type { Preferences } from './usePreferences'
import { convertCurrency } from '../lib/currency'
import { errorMessage } from '../lib/errorMessage'
import { euro } from '../lib/format'
import { supabase } from '../lib/supabase'
import { useEffect, useState } from 'react'

/** Dati dell'utente da Supabase (conti, movimenti, ricorrenze, obiettivi, categorie, budget) e conversioni di valuta. */
export function useFinanceData(session: Session | null, messages: Messages, preferences: Preferences) {
  const { setError } = messages
  const { displayCurrency, currencyRate } = preferences
  const [accounts, setAccounts] = useState<Account[]>([])
  const [transactions, setTransactions] = useState<Tx[]>([])
  const [recurring, setRecurring] = useState<Recurring[]>([])
  const [goals, setGoals] = useState<Goal[]>([])
  const [categories, setCategories] = useState<Category[]>([])
  const [loading, setLoading] = useState(false)
  const [budgets, setBudgets] = useState<Budget[]>([])

  /** Ricarica tutto; restituisce conti e movimenti appena letti, null se il caricamento non riesce. */
  async function loadAll(): Promise<{ accounts: Account[]; transactions: Tx[] } | null> {
    if (!supabase || !session) return null
    setLoading(true)
    setError('')
    try {
      const results = await Promise.all([
        supabase.from('accounts').select('*').order('created_at', { ascending: true }),
        supabase.from('recurring_rules').select('*').order('next_due', { ascending: true }),
        supabase.from('savings_goals').select('*').order('created_at', { ascending: false }),
        supabase.from('categories').select('*').order('name', { ascending: true }),
        supabase.from('budgets').select('id,category_id,amount,currency').order('created_at', { ascending: true }),
      ])
      const failed = results.find(r => r.error)
      if (failed?.error) throw failed.error
      const allTransactions: Tx[] = []
      const pageSize = 1000
      for (let offset = 0; ; offset += pageSize) {
        const page = await supabase
          .from('transactions')
          .select('*')
          .order('occurred_on', { ascending: false })
          .order('id', { ascending: false })
          .range(offset, offset + pageSize - 1)
        if (page.error) throw page.error
        const batch = (page.data ?? []) as Tx[]
        allTransactions.push(...batch)
        if (batch.length < pageSize) break
      }
      const allAccounts = (results[0].data ?? []) as Account[]
      setAccounts(allAccounts)
      setRecurring((results[1].data ?? []) as Recurring[])
      setGoals((results[2].data ?? []) as Goal[])
      setCategories((results[3].data ?? []) as Category[])
      setBudgets(
        ((results[4].data ?? []) as Budget[]).map(b => ({
          ...b,
          amount: Number(b.amount),
          currency: b.currency === 'USD' ? 'USD' : 'EUR',
        })),
      )
      setTransactions(allTransactions)
      return { accounts: allAccounts, transactions: allTransactions }
    } catch (e) {
      setError(errorMessage(e))
      return null
    } finally {
      setLoading(false)
    }
  }
  useEffect(() => {
    if (session) void loadAll()
  }, [session])

  function toDisplay(amount: number, from: Currency): number | null {
    return convertCurrency(amount, from, displayCurrency, currencyRate?.eurToUsd ?? null)
  }
  function formatAmount(amount: number, from: Currency): string {
    const converted = toDisplay(amount, from)
    return converted === null ? euro(amount, from) : euro(converted, displayCurrency)
  }
  function accountCurrency(accountId: string | null | undefined, fallback: Currency = 'EUR'): Currency {
    return accounts.find(account => account.id === accountId)?.currency === 'USD'
      ? 'USD'
      : accounts.find(account => account.id === accountId)?.currency === 'EUR'
        ? 'EUR'
        : fallback
  }
  const hasUnavailableFx =
    !currencyRate &&
    [
      ...accounts.map(account => account.currency),
      ...transactions.map(tx => accountCurrency(tx.account_id, tx.currency)),
      ...recurring.map(rule => accountCurrency(rule.account_id, rule.currency)),
      ...goals.map(goal => goal.currency ?? 'EUR'),
    ].some(currency => currency !== displayCurrency)

  return {
    accounts,
    setAccounts,
    transactions,
    setTransactions,
    recurring,
    setRecurring,
    goals,
    setGoals,
    categories,
    setCategories,
    budgets,
    setBudgets,
    loading,
    setLoading,
    loadAll,
    toDisplay,
    formatAmount,
    accountCurrency,
    hasUnavailableFx,
  }
}

export type FinanceData = ReturnType<typeof useFinanceData>

/** Ciò che serve alle azioni di ogni area. */
export type ActionContext = {
  session: Session | null
  messages: Messages
  data: FinanceData
}
