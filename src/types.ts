import type { Currency } from './lib/currency'

export type TxType = 'income' | 'expense' | 'transfer'
export type Tab =
  | 'overview'
  | 'transactions'
  | 'accounts'
  | 'recurring'
  | 'goals'
  | 'reports'
  | 'categories'
  | 'calendar'
  | 'budgets'
  | 'people'
  | 'import'
  | 'settings'
export type Account = { id: string; name: string; opening_balance: number; currency: Currency; notes: string }
export type Tx = {
  id: string
  description: string
  amount: number
  currency?: Currency
  type: TxType
  occurred_on: string
  category: string | null
  category_id: string | null
  account_id: string | null
  to_account_id: string | null
  recurring_rule_id: string | null
  notes: string | null
  external_id?: string | null
  source_label?: string | null
  /** Rettifica creata da "Allinea saldo": conta nei saldi, non nelle statistiche. */
  is_adjustment?: boolean
  receipt_path?: string | null
  created_at?: string
  /** Debito o credito che questo movimento salda (person_debts). */
  person_debt_id?: string | null
  /** Parti per categoria (movimento diviso); null = una sola categoria. */
  splits?: { category: string; category_id?: string | null; amount: number }[] | null
}
export type Recurring = {
  id: string
  description: string
  amount: number
  currency?: Currency
  type: TxType
  category: string | null
  account_id: string | null
  to_account_id: string | null
  frequency: 'weekly' | 'monthly' | 'yearly'
  interval_count?: number
  next_due: string
  active: boolean
  day_of_month: number
  start_date: string | null
  end_date: string | null
  notes: string | null
  spread_monthly?: boolean
}
export type Goal = {
  id: string
  name: string
  target_amount: number
  current_amount: number
  currency?: Currency
  target_date: string | null
  notes: string
}
export type Category = {
  id: string
  name: string
  kind: string
  color: string
  parent_id?: string | null
  icon?: string | null
}
export type DeletedTx = { id: string; payload: Tx; deleted_at: string }
