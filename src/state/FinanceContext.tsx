import { createContext, useContext } from 'react'
import type { useFinanceApp } from './useFinanceApp'

export type FinanceApp = ReturnType<typeof useFinanceApp>
export const FinanceContext = createContext<FinanceApp | null>(null)

/** Accesso allo stato condiviso dell'app dalle pagine. */
export function useFinance(): FinanceApp {
  const value = useContext(FinanceContext)
  if (!value) throw new Error('useFinance va usato dentro FinanceContext.Provider')
  return value
}
