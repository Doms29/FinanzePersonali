import { recurringDatesInMonth } from './recurringDates.ts'
import type { CalendarRecurringRule } from './recurringDates.ts'

export type ForecastTransaction = {
  id: string
  description: string
  amount: number
  type: 'income' | 'expense' | 'transfer'
  occurred_on: string
  recurring_rule_id: string | null
}

export type ForecastPoint = {
  date: string
  items: Array<{ description: string; amount: number; type: 'income' | 'expense' }>
  balance: number
}

export function calculateMonthlyForecast(
  currentBalance: number,
  month: string,
  asOfDate: string,
  transactions: ForecastTransaction[],
  rules: Array<CalendarRecurringRule & { id: string }>,
) {
  if (month !== asOfDate.slice(0, 7)) return null

  const [year, monthNumber] = month.split('-').map(Number)
  const monthEnd = new Date(Date.UTC(year, monthNumber, 0, 12)).toISOString().slice(0, 10)
  const monthTransactions = transactions.filter(t => t.occurred_on.startsWith(month))
  const items: Array<{ date: string; description: string; amount: number; type: 'income' | 'expense' }> = []

  for (const transaction of monthTransactions) {
    if (transaction.occurred_on <= asOfDate || transaction.occurred_on > monthEnd || transaction.type === 'transfer') continue
    items.push({
      date: transaction.occurred_on,
      description: transaction.description,
      amount: Number(transaction.amount),
      type: transaction.type,
    })
  }

  for (const rule of rules) {
    if (rule.type === 'transfer') continue
    for (const date of recurringDatesInMonth(rule, month)) {
      if (date <= asOfDate || date > monthEnd) continue
      if (monthTransactions.some(t => t.recurring_rule_id === rule.id && t.occurred_on === date)) continue
      items.push({ date, description: rule.description, amount: Number(rule.amount), type: rule.type })
    }
  }

  items.sort((a, b) => a.date.localeCompare(b.date) || a.description.localeCompare(b.description, 'it'))
  let balance = Number(currentBalance)
  const points: ForecastPoint[] = []
  for (const item of items) {
    balance += item.type === 'income' ? item.amount : -item.amount
    const previous = points[points.length - 1]
    if (previous?.date === item.date) {
      previous.items.push({ description: item.description, amount: item.amount, type: item.type })
      previous.balance = balance
    } else {
      points.push({
        date: item.date,
        items: [{ description: item.description, amount: item.amount, type: item.type }],
        balance,
      })
    }
  }

  const projectedIncome = items.filter(item => item.type === 'income').reduce((sum, item) => sum + item.amount, 0)
  const projectedExpense = items.filter(item => item.type === 'expense').reduce((sum, item) => sum + item.amount, 0)
  return {
    currentBalance: Number(currentBalance),
    projectedIncome,
    projectedExpense,
    monthlyNet: projectedIncome - projectedExpense,
    endingBalance: balance,
    points,
  }
}
