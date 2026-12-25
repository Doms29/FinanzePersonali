import { recurringDatesInMonth } from './recurringDates.ts'
import type { CalendarRecurringRule } from './recurringDates.ts'
import { setAside } from './moneyTools.ts'

type AllowanceTransaction = {
  id: string
  description: string
  amount: number
  type: 'income' | 'expense' | 'transfer'
  occurred_on: string
  recurring_rule_id: string | null
}

export type SpendingAllowance = {
  amount: number
  nextIncomeDate: string
  nextIncomeDescription: string
  reservedExpenses: number
  /** Già messo da parte per le spese annuali "a fette". */
  setAside: number
}

function monthAfter(month: string, offset: number): string {
  const [year, monthNumber] = month.split('-').map(Number)
  const date = new Date(Date.UTC(year, monthNumber - 1 + offset, 1, 12))
  return `${date.getUTCFullYear()}-${String(date.getUTCMonth() + 1).padStart(2, '0')}`
}

export function calculateSpendingAllowance(
  currentBalance: number,
  asOfDate: string,
  transactions: AllowanceTransaction[],
  rules: Array<CalendarRecurringRule & { id: string }>,
): SpendingAllowance | null {
  const firstMonth = asOfDate.slice(0, 7)
  const lastMonth = monthAfter(firstMonth, 12)
  const endDate = `${lastMonth}-01`
  const items: Array<{ date: string; description: string; amount: number; type: 'income' | 'expense' }> = []

  for (const transaction of transactions) {
    if (transaction.occurred_on <= asOfDate || transaction.occurred_on >= endDate || transaction.type === 'transfer') continue
    items.push({ date: transaction.occurred_on, description: transaction.description, amount: Number(transaction.amount), type: transaction.type })
  }

  for (const rule of rules) {
    if (rule.type === 'transfer') continue
    for (let offset = 0; offset <= 12; offset++) {
      for (const date of recurringDatesInMonth(rule, monthAfter(firstMonth, offset))) {
        if (date <= asOfDate || date >= endDate) continue
        if (transactions.some(transaction => transaction.recurring_rule_id === rule.id && transaction.occurred_on === date)) continue
        items.push({ date, description: rule.description, amount: Number(rule.amount), type: rule.type })
      }
    }
  }

  const nextIncome = items
    .filter(item => item.type === 'income')
    .sort((a, b) => a.date.localeCompare(b.date))[0]
  if (!nextIncome) return null

  // Reserve expenses due on payday too, so the estimate stays conservative.
  const reservedExpenseCents = items
    .filter(item => item.type === 'expense' && item.date <= nextIncome.date)
    .reduce((sum, item) => sum + Math.round(item.amount * 100), 0)
  const reservedExpenses = reservedExpenseCents / 100
  const setAsideCents = rules.reduce((sum, rule) => sum + Math.round(setAside(rule, asOfDate, nextIncome.date) * 100), 0)

  return {
    amount: (Math.round(Number(currentBalance) * 100) - reservedExpenseCents - setAsideCents) / 100,
    nextIncomeDate: nextIncome.date,
    nextIncomeDescription: nextIncome.description,
    reservedExpenses,
    setAside: setAsideCents / 100,
  }
}
