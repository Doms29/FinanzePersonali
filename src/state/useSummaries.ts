import type { Currency } from '../lib/currency'
import type { FinanceData } from './useFinanceData'
import type { Preferences } from './usePreferences'
import type { TxFilters } from '../lib/transactionFilters'
import { calculateAccountBalance } from '../lib/accountBalance'
import { calculateBudgetProgress } from '../lib/budgets'
import { calculateMonthlyForecast } from '../lib/monthlyForecast'
import { calculateSpendingAllowance } from '../lib/spendingAllowance'
import { categoryComparison, lastMonths, monthEndBalances, monthlyIncomeExpense } from '../lib/trends'
import { convertCurrency } from '../lib/currency'
import { groupByMain, mainCategory } from '../lib/categoryTree'
import { emptyTxFilters, filterTransactions } from '../lib/transactionFilters'
import { expandSplits } from '../lib/splits'
import { monthNow, today } from '../lib/format'
import { recurringDatesInMonth } from '../lib/recurringDates'
import { useMemo, useState } from 'react'
import { withoutAdjustments } from '../lib/balanceAdjustment'

/** Riepiloghi calcolati dai dati: Panoramica, previsioni, budget, grafici, report, calendario e filtri. */
export function useSummaries(data: FinanceData, preferences: Preferences) {
  const { accounts, transactions, recurring, categories, budgets, toDisplay, accountCurrency, hasUnavailableFx } = data
  const { displayCurrency, currencyRate } = preferences
  const [dashboardMonth, setDashboardMonth] = useState(monthNow())
  const [calendarMonth, setCalendarMonth] = useState(monthNow())
  const [filters, setFilters] = useState<TxFilters>(emptyTxFilters())
  const [reportMonth, setReportMonth] = useState(monthNow())

  // Per entrate/uscite, categorie e budget: le rettifiche del saldo non contano (nei saldi invece sì).
  const statTransactions = useMemo(() => withoutAdjustments(transactions), [transactions])
  const stats = useMemo(() => {
    const inDisplay = (amount: number, currency: Currency) =>
      convertCurrency(amount, currency, displayCurrency, currencyRate?.eurToUsd ?? null)
    const monthRows = statTransactions.filter(t => t.occurred_on.startsWith(dashboardMonth))
    const income = monthRows
      .filter(t => t.type === 'income')
      .reduce((s, t) => s + (inDisplay(Number(t.amount), accountCurrency(t.account_id, t.currency)) ?? 0), 0)
    const expense = monthRows
      .filter(t => t.type === 'expense')
      .reduce((s, t) => s + (inDisplay(Number(t.amount), accountCurrency(t.account_id, t.currency)) ?? 0), 0)
    const asOfDate = today()
    const asOfToday = transactions.filter(t => t.occurred_on <= asOfDate)
    const balances = accounts.map(
      a =>
        inDisplay(
          calculateAccountBalance(a.id, a.opening_balance, transactions, asOfDate),
          a.currency === 'USD' ? 'USD' : 'EUR',
        ) ?? 0,
    )
    const unassigned = asOfToday
      .filter(t => !t.account_id && t.type !== 'transfer')
      .reduce(
        (s, t) => s + (inDisplay(t.type === 'income' ? Number(t.amount) : -Number(t.amount), t.currency ?? 'EUR') ?? 0),
        0,
      )
    return { income, expense, balance: balances.reduce((s, n) => s + n, 0) + unassigned }
  }, [accounts, transactions, dashboardMonth, displayCurrency, currencyRate])
  const convertedTransactions = useMemo(
    () =>
      transactions.map(t => ({
        ...t,
        amount: toDisplay(Number(t.amount), accountCurrency(t.account_id, t.currency)) ?? 0,
      })),
    [transactions, accounts, displayCurrency, currencyRate],
  )
  // Per i calcoli per categoria: i movimenti divisi diventano una riga per parte (prima della conversione).
  const categoryParts = useMemo(() => expandSplits(statTransactions), [statTransactions])
  const convertedCategoryParts = useMemo(
    () =>
      categoryParts.map(t => ({
        ...t,
        amount: toDisplay(Number(t.amount), accountCurrency(t.account_id, t.currency)) ?? 0,
      })),
    [categoryParts, accounts, displayCurrency, currencyRate],
  )
  const convertedRecurring = useMemo(
    () =>
      recurring.map(r => ({
        ...r,
        amount: toDisplay(Number(r.amount), accountCurrency(r.account_id, r.currency)) ?? 0,
      })),
    [recurring, accounts, displayCurrency, currencyRate],
  )
  const forecast = useMemo(
    () =>
      hasUnavailableFx
        ? null
        : calculateMonthlyForecast(stats.balance, monthNow(), today(), convertedTransactions, convertedRecurring),
    [hasUnavailableFx, stats.balance, convertedTransactions, convertedRecurring],
  )
  const spendingAllowance = useMemo(
    () =>
      hasUnavailableFx
        ? null
        : calculateSpendingAllowance(stats.balance, today(), convertedTransactions, convertedRecurring),
    [hasUnavailableFx, stats.balance, convertedTransactions, convertedRecurring],
  )
  const budgetTransactions = useMemo(
    () =>
      categoryParts.map(t => ({
        type: t.type,
        amount: Number(t.amount),
        currency: accountCurrency(t.account_id, t.currency),
        occurred_on: t.occurred_on,
        category_id: t.category_id,
        category: t.category,
      })),
    [categoryParts, accounts],
  )
  const dashboardBudgets = useMemo(
    () =>
      calculateBudgetProgress(budgets, categories, budgetTransactions, dashboardMonth, currencyRate?.eurToUsd ?? null),
    [budgets, categories, budgetTransactions, dashboardMonth, currencyRate],
  )
  const currentBudgets = useMemo(
    () => calculateBudgetProgress(budgets, categories, budgetTransactions, monthNow(), currencyRate?.eurToUsd ?? null),
    [budgets, categories, budgetTransactions, currencyRate],
  )
  const trendMonths = useMemo(
    () => lastMonths(/^\d{4}-\d{2}$/.test(reportMonth) ? reportMonth : monthNow(), 12),
    [reportMonth],
  )
  const trendOpening = useMemo(
    () =>
      accounts.reduce(
        (s, a) => s + (toDisplay(Number(a.opening_balance), a.currency === 'USD' ? 'USD' : 'EUR') ?? 0),
        0,
      ),
    [accounts, displayCurrency, currencyRate],
  )
  const trendBalances = useMemo(
    () => monthEndBalances(trendOpening, convertedTransactions, trendMonths),
    [trendOpening, convertedTransactions, trendMonths],
  )
  const trendTotals = useMemo(
    () => monthlyIncomeExpense(convertedTransactions, trendMonths),
    [convertedTransactions, trendMonths],
  )
  const trendEnd = trendMonths[trendMonths.length - 1]
  const trendCategories = useMemo(
    () =>
      categoryComparison(
        convertedCategoryParts.map(t => ({ ...t, category: mainCategory(categories, t.category_id)?.name ?? t.category })),
        trendEnd,
        6,
      ),
    [convertedCategoryParts, trendEnd, categories],
  )
  const budgetCategories = categories.filter(c => c.kind === 'expense' || c.kind === 'both')
  const filtered = useMemo(() => filterTransactions(transactions, filters, categories), [transactions, filters, categories])
  const reportRows = statTransactions.filter(t => t.occurred_on.startsWith(reportMonth))
  const reportIncome = reportRows
    .filter(t => t.type === 'income')
    .reduce((s, t) => s + (toDisplay(Number(t.amount), accountCurrency(t.account_id, t.currency)) ?? 0), 0)
  const reportExpense = reportRows
    .filter(t => t.type === 'expense')
    .reduce((s, t) => s + (toDisplay(Number(t.amount), accountCurrency(t.account_id, t.currency)) ?? 0), 0)
  /** Uscite o entrate del mese scelto, per categoria principale e sottocategoria. */
  const reportGroups = (type: 'expense' | 'income') =>
    groupByMain(
      convertedCategoryParts.filter(t => t.type === type && t.occurred_on.startsWith(reportMonth)),
      categories,
    )
  /** Riepilogo in una frase del mese indicato, null se è vuoto o manca il cambio. */
  function monthRecap(month: string, format: (n: number) => string): string | null {
    if (hasUnavailableFx) return null
    const [before, now] = monthlyIncomeExpense(convertedTransactions, lastMonths(month, 2))
    if (!now.income && !now.expense) return null
    const change = now.expense - before.expense
    const top = groupByMain(convertedCategoryParts.filter(t => t.type === 'expense' && t.occurred_on.startsWith(month)), categories)[0]
    return [
      `Entrati ${format(now.income)}, usciti ${format(now.expense)}.`,
      before.expense > 0 && Math.abs(change) >= 1 ? `${format(Math.abs(change))} ${change > 0 ? 'in più' : 'in meno'} del mese prima.` : '',
      top ? `Di più in ${top.name}: ${format(top.amount)}.` : '',
    ]
      .filter(Boolean)
      .join(' ')
  }
  const calendarTransactions = transactions.filter(t => t.occurred_on.startsWith(calendarMonth))
  const scheduledOccurrences = recurring
    .flatMap(rule => recurringDatesInMonth(rule, calendarMonth).map(occurred_on => ({ rule, occurred_on })))
    .filter(
      ({ rule, occurred_on }) =>
        !transactions.some(t => t.recurring_rule_id === rule.id && t.occurred_on === occurred_on),
    )

  return {
    dashboardMonth,
    setDashboardMonth,
    calendarMonth,
    setCalendarMonth,
    filters,
    setFilters,
    reportMonth,
    setReportMonth,
    stats,
    convertedTransactions,
    convertedRecurring,
    forecast,
    spendingAllowance,
    budgetTransactions,
    dashboardBudgets,
    currentBudgets,
    trendMonths,
    trendOpening,
    trendBalances,
    trendTotals,
    trendEnd,
    trendCategories,
    budgetCategories,
    filtered,
    reportRows,
    reportIncome,
    reportExpense,
    reportGroups,
    monthRecap,
    calendarTransactions,
    scheduledOccurrences,
  }
}
