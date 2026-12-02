export type BalanceTransaction = {
  occurred_on: string
  type: 'income' | 'expense' | 'transfer'
  amount: number
  account_id: string | null
  to_account_id: string | null
}

export function calculateAccountBalance(
  accountId: string,
  openingBalance: number,
  transactions: BalanceTransaction[],
  asOfDate: string,
): number {
  return Number(openingBalance) + transactions.reduce((balance, transaction) => {
    if (transaction.occurred_on > asOfDate) return balance
    if (transaction.account_id === accountId) {
      if (transaction.type === 'income') return balance + Number(transaction.amount)
      return balance - Number(transaction.amount)
    }
    if (transaction.type === 'transfer' && transaction.to_account_id === accountId) {
      return balance + Number(transaction.amount)
    }
    return balance
  }, 0)
}
