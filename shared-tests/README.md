# Casi di prova condivisi

Questi file JSON descrivono **input e risultato atteso** dei calcoli che esistono sia nel sito
(TypeScript, `src/lib/`) sia nell'app Android (Kotlin). Entrambe le versioni devono superarli:

- sito: `tests/sharedFixtures.test.mjs` (`npm test`);
- Android: `androidApp/src/test/.../SharedFixturesTest.kt` (eseguito da GitHub Actions a ogni modifica dell'app).

Se si cambia una regola di calcolo, si aggiorna prima il caso qui e poi le due implementazioni:
se una delle due non viene aggiornata, i test lo segnalano prima della pubblicazione.

| File | Sito | Android |
|---|---|---|
| `recurring-dates.json` | `addInterval` | `nextRecurringDate` |
| `budgets.json` | `calculateBudgetProgress` | `calculateBudgetProgress` |
| `trends.json` | `monthEndBalances`, `monthlyIncomeExpense`, `categoryComparison` | stesse funzioni in `Trends.kt` |
| `spending-allowance.json` | `calculateSpendingAllowance` | `calculateAllowance` |
| `money-format.json` | `formatCurrency` | `money` (`Formatting.kt`) |
| `transaction-filters.json` | `filterTransactions` | `filterTransactions` (`TransactionFilters.kt`) |
| `balance-adjustment.json` | `parseBalance`, `balanceDifference` (`src/lib/balanceAdjustment.ts`) | stesse funzioni in `Adjustments.kt` |
| `split-categories.json` | `splitParts` (`src/lib/splits.ts`) | `splitParts` (`Splits.kt`) |
| `version-3.json` | `categoryTree.ts`, `entryHelpers.ts`, `moneyTools.ts` (`tests/version3.test.mjs`) | `CategoryTree.kt`, `EntryHelpers.kt`, `MoneyTools.kt` (`Version3Test.kt`) |
| `upcoming-rules.json` | `upcomingRules` (`src/lib/recurringSettlement.ts`) | `upcomingRules` (`RecurringSettlement.kt`) |

Le righe usano gli stessi campi delle tabelle Supabase (`occurred_on`, `next_due`, `interval_count`…).
