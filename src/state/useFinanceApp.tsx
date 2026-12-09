import type { Tab } from '../types'
import {
  BarChart3,
  CalendarDays,
  FileUp,
  LayoutDashboard,
  Receipt,
  Repeat,
  Settings,
  Tags,
  Target,
  WalletCards,
} from 'lucide-react'
import { useAccountActions } from './useAccountActions'
import { useAuth } from './useAuth'
import { useCategoryActions } from './useCategoryActions'
import { useFinanceData } from './useFinanceData'
import { useGoalActions } from './useGoalActions'
import { useImportActions } from './useImportActions'
import { useMessages } from './useMessages'
import { usePreferences } from './usePreferences'
import { useRecurringActions } from './useRecurringActions'
import { useState } from 'react'
import { useSummaries } from './useSummaries'
import { useTransactionActions } from './useTransactionActions'

/**
 * Stato, dati e azioni dell'app, condivisi con le pagine tramite FinanceContext (useFinance()).
 * Ogni area vive nel proprio file in questa cartella; qui vengono messe insieme con gli stessi nomi di prima.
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

  async function logout() {
    await auth.signOut()
    data.setTransactions([])
    data.setAccounts([])
    data.setBudgets([])
  }

  const nav: [Tab, string, typeof LayoutDashboard][] = [
    ['overview', 'Panoramica', LayoutDashboard],
    ['transactions', 'Movimenti', Receipt],
    ['accounts', 'Conti', WalletCards],
    ['recurring', 'Ricorrenze', Repeat],
    ['goals', 'Obiettivi', Target],
    ['reports', 'Report', BarChart3],
    ['categories', 'Categorie', Tags],
    ['calendar', 'Scadenze', CalendarDays],
    ['import', 'Importa', FileUp],
    ['settings', 'Impostazioni', Settings],
  ]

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
    logout,
    nav,
  }
}
