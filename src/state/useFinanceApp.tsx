import type { Tab } from '../types'
import { CalendarDays, ChartPie, House, Receipt } from 'lucide-react'
import { useAccountActions } from './useAccountActions'
import { useAuth } from './useAuth'
import { useCategoryActions } from './useCategoryActions'
import { useEntry } from './useEntry'
import { useFinanceData } from './useFinanceData'
import { useGoalActions } from './useGoalActions'
import { useImportActions } from './useImportActions'
import { useMessages } from './useMessages'
import { usePreferences } from './usePreferences'
import { useRecurringActions } from './useRecurringActions'
import { useState } from 'react'
import { useSummaries } from './useSummaries'
import { useTransactionActions } from './useTransactionActions'

/** Le quattro pagine del menu, uguali a quelle dell'app Android. `tabs` sono le schede che contengono. */
export const SECTIONS: { id: Tab; label: string; Icon: typeof House; tabs: [Tab, string][] }[] = [
  { id: 'overview', label: 'Home', Icon: House, tabs: [] },
  { id: 'transactions', label: 'Movimenti', Icon: Receipt, tabs: [] },
  {
    id: 'recurring',
    label: 'Piano',
    Icon: CalendarDays,
    tabs: [
      ['recurring', 'In arrivo'],
      ['budgets', 'Budget'],
      ['goals', 'Obiettivi'],
      ['people', 'Persone'],
      ['calendar', 'Calendario'],
    ],
  },
  { id: 'reports', label: 'Analisi', Icon: ChartPie, tabs: [['reports', 'Riepilogo'], ['categories', 'Categorie']] },
]

/**
 * Stato, dati e azioni dell'app, condivisi con le pagine tramite FinanceContext (useFinance()).
 * Ogni area vive nel proprio file in questa cartella; qui vengono messe insieme.
 */
export function useFinanceApp() {
  const [tab, setTab] = useState<Tab>('overview')
  const messages = useMessages()
  const preferences = usePreferences()
  const auth = useAuth(messages, tab)
  const data = useFinanceData(auth.session, messages, preferences)
  const summaries = useSummaries(data, preferences)
  const context = { session: auth.session, messages, data }
  const transactionActions = useTransactionActions(context, setTab)
  const accountActions = useAccountActions(context)
  const recurringActions = useRecurringActions(context)
  const goalActions = useGoalActions(context)
  const categoryActions = useCategoryActions(context, preferences.displayCurrency)
  const importActions = useImportActions(messages, data.loadAll)
  const entryActions = useEntry(context, setTab, transactionActions)

  async function logout() {
    await auth.signOut()
    data.setTransactions([])
    data.setAccounts([])
    data.setBudgets([])
  }

  return {
    tab,
    setTab,
    ...messages,
    ...preferences,
    ...auth,
    ...data,
    ...summaries,
    ...transactionActions,
    ...accountActions,
    ...recurringActions,
    ...goalActions,
    ...categoryActions,
    ...importActions,
    ...entryActions,
    logout,
  }
}
