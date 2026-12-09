import type { Account, Category, Goal, Recurring, Tab, Tx, TxType } from '../types'
import type { Budget, BudgetProgress } from '../lib/budgets'
import type { ChangeEvent, FormEvent } from 'react'
import type { Currency, CurrencyRate } from '../lib/currency'
import type { ImportPreview } from '../lib/sqliteImport'
import type { PasskeyListItem, Session } from '@supabase/supabase-js'
import {
  AUTH_REDIRECT_URL,
  accentTextColor,
  emptyGoal,
  emptyRecurring,
  emptyTx,
  euro,
  kindLabel,
  monthNow,
  today,
} from '../lib/format'
import {
  BarChart3,
  CalendarDays,
  FileUp,
  Fingerprint,
  LayoutDashboard,
  Receipt,
  Repeat,
  ScanFace,
  Settings,
  Tags,
  Target,
  WalletCards,
} from 'lucide-react'
import {
  biometricLabel,
  detectDevice,
  deviceName,
  hasPlatformAuthenticator,
  isPasskeySupported,
  passkeyErrorMessage,
} from '../lib/passkeys'
import { calculateAccountBalance } from '../lib/accountBalance'
import { calculateBudgetProgress } from '../lib/budgets'
import { calculateMonthlyForecast } from '../lib/monthlyForecast'
import { calculateSpendingAllowance } from '../lib/spendingAllowance'
import { categoryComparison, lastMonths, monthEndBalances, monthlyIncomeExpense } from '../lib/trends'
import { convertCurrency, fetchLatestRate, readCachedRate } from '../lib/currency'
import { errorMessage } from '../lib/errorMessage'
import { parseEuroAmount } from '../lib/money'
import { recurringDatesInMonth } from '../lib/recurringDates'
import { supabase } from '../lib/supabase'
import { useEffect, useMemo, useRef, useState } from 'react'
import { emptyTxFilters, filterTransactions } from '../lib/transactionFilters'
import { RECEIPTS_BUCKET, compressReceipt, newReceiptPath } from '../lib/receipts'
import { expandSplits, largestPart, validSplits } from '../lib/splits'
import type { TxSplit } from '../lib/splits'
import type { TxFilters } from '../lib/transactionFilters'

/** Per quanto resta visibile l'avviso "Movimento eliminato · Annulla". */
const UNDO_DELETE_MS = 6000

/** Stato, dati e azioni dell'app (prima erano nel componente App). */
export function useFinanceApp() {
  const [session, setSession] = useState<Session | null>(null)
  const [authReady, setAuthReady] = useState(false)
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [authMode, setAuthMode] = useState<'login' | 'signup'>('login')
  const [authMessage, setAuthMessage] = useState('')
  const [resetPasswordMode, setResetPasswordMode] = useState(false)
  const [tab, setTab] = useState<Tab>('overview')
  const [displayCurrency, setDisplayCurrency] = useState<Currency>(() =>
    localStorage.getItem('finanze-personali-display-currency') === 'USD' ? 'USD' : 'EUR',
  )
  const [accentColor, setAccentColor] = useState(() => {
    const saved = localStorage.getItem('finanze-personali-accent-color')
    return saved && /^#[0-9a-fA-F]{6}$/.test(saved) ? saved : '#a6f06c'
  })
  const [showAccentPicker, setShowAccentPicker] = useState(false)
  const [currencyRate, setCurrencyRate] = useState<CurrencyRate | null>(() => readCachedRate())
  const [rateMessage, setRateMessage] = useState('')
  const [dashboardMonth, setDashboardMonth] = useState(monthNow())
  const [calendarMonth, setCalendarMonth] = useState(monthNow())
  const autoGenerationDone = useRef(false)
  const [accounts, setAccounts] = useState<Account[]>([])
  const [transactions, setTransactions] = useState<Tx[]>([])
  const [recurring, setRecurring] = useState<Recurring[]>([])
  const [goals, setGoals] = useState<Goal[]>([])
  const [categories, setCategories] = useState<Category[]>([])
  const [loading, setLoading] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setErrorState] = useState('')
  const [notice, setNotice] = useState('')
  const [deletedTx, setDeletedTx] = useState<Tx | null>(null)
  // Scontrino nel modulo movimento: file nuovo scelto, scontrino già salvato, richiesta di rimozione.
  const [receiptFile, setReceiptFile] = useState<File | null>(null)
  const [editingReceiptPath, setEditingReceiptPath] = useState<string | null>(null)
  const [receiptRemoved, setReceiptRemoved] = useState(false)
  const [receiptView, setReceiptView] = useState<{ url: string; title: string } | null>(null)
  const undoTimer = useRef<number | undefined>(undefined)
  const pendingDeleted = useRef<Tx | null>(null)
  const setError = (message: string) => {
    setErrorState(message)
    if (message) setNotice('')
  }
  const [txForm, setTxForm] = useState(emptyTx())
  const [editingTx, setEditingTx] = useState<string | null>(null)
  const [showTxForm, setShowTxForm] = useState(false)
  const [accountForm, setAccountForm] = useState({
    name: '',
    opening_balance: '0',
    currency: 'EUR' as Currency,
    notes: '',
  })
  const [editingAccount, setEditingAccount] = useState<string | null>(null)
  const [recForm, setRecForm] = useState(emptyRecurring())
  const [editingRec, setEditingRec] = useState<string | null>(null)
  const [goalForm, setGoalForm] = useState(emptyGoal())
  const [editingGoal, setEditingGoal] = useState<string | null>(null)
  const [goalSaving, setGoalSaving] = useState<Goal | null>(null)
  const [goalSavingAmount, setGoalSavingAmount] = useState('')
  const [goalSavingError, setGoalSavingError] = useState('')
  const goalSavingInput = useRef<HTMLInputElement | null>(null)
  const goalSavingDialog = useRef<HTMLElement | null>(null)
  const goalSavingTrigger = useRef<HTMLButtonElement | null>(null)
  const [categoryForm, setCategoryForm] = useState({ name: '', kind: 'both' })
  const [budgets, setBudgets] = useState<Budget[]>([])
  const emptyBudget = () => ({ category_id: '', amount: '', currency: displayCurrency as Currency })
  const [budgetForm, setBudgetForm] = useState(emptyBudget)
  const [editingBudget, setEditingBudget] = useState<string | null>(null)
  const [filters, setFilters] = useState<TxFilters>(emptyTxFilters())
  const [reportMonth, setReportMonth] = useState(monthNow())
  const [importPreview, setImportPreview] = useState<ImportPreview | null>(null)
  const [importResult, setImportResult] = useState<{
    accounts: number
    transactions: number
    recurring: number
    goals: number
    skipped: number
  } | null>(null)
  const [importFileName, setImportFileName] = useState('')
  const [importBusy, setImportBusy] = useState(false)
  const device = useMemo(() => detectDevice(navigator.userAgent, navigator.maxTouchPoints), [])
  const bioLabel = biometricLabel(device)
  const BioIcon = device === 'ios' ? ScanFace : Fingerprint
  const [passkeySupported] = useState(() => isPasskeySupported())
  const [platformAuthenticator, setPlatformAuthenticator] = useState<boolean | null>(null)
  const [passkeys, setPasskeys] = useState<PasskeyListItem[]>([])
  const [passkeysLoading, setPasskeysLoading] = useState(false)
  const [passkeyBusy, setPasskeyBusy] = useState(false)

  useEffect(() => {
    void hasPlatformAuthenticator().then(setPlatformAuthenticator)
  }, [])

  useEffect(() => {
    document.documentElement.style.setProperty('--accent', accentColor)
    document.documentElement.style.setProperty('--accent-ink', accentTextColor(accentColor))
    localStorage.setItem('finanze-personali-accent-color', accentColor)
  }, [accentColor])

  useEffect(() => {
    if (!supabase) {
      setAuthReady(true)
      return
    }
    let active = true
    supabase.auth.getSession().then(({ data }) => {
      if (active) {
        setSession(data.session)
        setAuthReady(true)
      }
    })
    const { data } = supabase.auth.onAuthStateChange((event, next) => {
      if (event === 'PASSWORD_RECOVERY') setResetPasswordMode(true)
      setSession(next)
      setAuthReady(true)
    })
    return () => {
      active = false
      data.subscription.unsubscribe()
    }
  }, [])

  async function loadAll() {
    if (!supabase || !session) return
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
      setAccounts((results[0].data ?? []) as Account[])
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
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setLoading(false)
    }
  }
  useEffect(() => {
    if (session) void loadAll()
  }, [session])
  useEffect(() => {
    localStorage.setItem('finanze-personali-display-currency', displayCurrency)
    let active = true
    fetchLatestRate()
      .then(rate => {
        if (active) {
          setCurrencyRate(rate)
          setRateMessage('')
        }
      })
      .catch(() => {
        if (active)
          setRateMessage(
            'Cambio online non disponibile: se usi entrambe le valute, i riepiloghi saranno sospesi finché il tasso non sarà aggiornato.',
          )
      })
    return () => {
      active = false
    }
  }, [])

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
  useEffect(() => {
    if (!goalSaving) {
      goalSavingTrigger.current?.focus()
      goalSavingTrigger.current = null
      return
    }
    goalSavingInput.current?.focus()
    const handleDialogKeys = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !busy) {
        setGoalSaving(null)
        setGoalSavingError('')
        return
      }
      if (event.key !== 'Tab') return
      const focusable = goalSavingDialog.current?.querySelectorAll<HTMLElement>(
        'button:not(:disabled), input:not(:disabled)',
      )
      if (!focusable?.length) return
      const first = focusable[0],
        last = focusable[focusable.length - 1]
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault()
        last.focus()
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault()
        first.focus()
      }
    }
    window.addEventListener('keydown', handleDialogKeys)
    return () => window.removeEventListener('keydown', handleDialogKeys)
  }, [goalSaving, busy])

  const stats = useMemo(() => {
    const inDisplay = (amount: number, currency: Currency) =>
      convertCurrency(amount, currency, displayCurrency, currencyRate?.eurToUsd ?? null)
    const monthRows = transactions.filter(t => t.occurred_on.startsWith(dashboardMonth))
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
  const categoryParts = useMemo(() => expandSplits(transactions), [transactions])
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
    () => categoryComparison(convertedCategoryParts, trendEnd, 6),
    [convertedCategoryParts, trendEnd],
  )
  const budgetCategories = categories.filter(c => c.kind === 'expense' || c.kind === 'both')
  const dashboardCategories = useMemo(
    () =>
      Object.entries(
        hasUnavailableFx
          ? {}
          : categoryParts
              .filter(t => t.type === 'expense' && t.occurred_on.startsWith(dashboardMonth))
              .reduce<Record<string, number>>((acc, t) => {
                const k = t.category || 'Senza categoria'
                acc[k] = (acc[k] || 0) + (toDisplay(Number(t.amount), accountCurrency(t.account_id, t.currency)) ?? 0)
                return acc
              }, {}),
      ).sort((a, b) => b[1] - a[1]),
    [categoryParts, dashboardMonth, accounts, displayCurrency, currencyRate, hasUnavailableFx],
  )

  async function login(e: FormEvent) {
    e.preventDefault()
    if (!supabase) return
    setBusy(true)
    setError('')
    setAuthMessage('')
    try {
      if (authMode === 'signup') {
        const { data, error } = await supabase.auth.signUp({
          email: email.trim(),
          password,
          options: { emailRedirectTo: AUTH_REDIRECT_URL },
        })
        if (error) throw error
        if (data.session) setAuthMessage('Account creato. Accesso effettuato.')
        else
          setAuthMessage(
            'Account creato. Controlla la tua email e conferma l’indirizzo: dopo la conferma potrai accedere con email e password.',
          )
      } else {
        const { error } = await supabase.auth.signInWithPassword({ email: email.trim(), password })
        if (error) throw error
      }
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }
  async function resetPassword() {
    if (!supabase || !email.trim()) {
      setError('Inserisci prima il tuo indirizzo email.')
      return
    }
    setBusy(true)
    setError('')
    setAuthMessage('')
    const { error } = await supabase.auth.resetPasswordForEmail(email.trim(), { redirectTo: AUTH_REDIRECT_URL })
    if (error) setError(error.message)
    else setAuthMessage('Se l’indirizzo è registrato, riceverai un’email con il link per reimpostare la password.')
    setBusy(false)
  }
  async function saveNewPassword(e: FormEvent) {
    e.preventDefault()
    if (!supabase) return
    if (password.length < 8) {
      setError('La password deve contenere almeno 8 caratteri.')
      return
    }
    setBusy(true)
    setError('')
    const { error } = await supabase.auth.updateUser({ password })
    if (error) setError(error.message)
    else {
      setResetPasswordMode(false)
      setPassword('')
      setAuthMessage('Password aggiornata correttamente.')
    }
    setBusy(false)
  }

  async function loginWithPasskey() {
    if (!supabase) return
    setBusy(true)
    setError('')
    setAuthMessage('')
    try {
      const { error } = await supabase.auth.signInWithPasskey()
      if (error) throw error
    } catch (e) {
      setError(passkeyErrorMessage(e))
    } finally {
      setBusy(false)
    }
  }
  async function loadPasskeys() {
    if (!supabase || !session) return
    setPasskeysLoading(true)
    try {
      const { data, error } = await supabase.auth.passkey.list()
      if (error) throw error
      setPasskeys(data ?? [])
    } catch (e) {
      setError(passkeyErrorMessage(e))
    } finally {
      setPasskeysLoading(false)
    }
  }
  useEffect(() => {
    if (session && tab === 'settings') void loadPasskeys()
  }, [session, tab])
  async function enablePasskey() {
    if (!supabase || !session) return
    setPasskeyBusy(true)
    setError('')
    setNotice('')
    try {
      const { data, error } = await supabase.auth.registerPasskey()
      if (error) throw error
      const name = deviceName(device, navigator.userAgent)
      const friendly = data.friendly_name ? `${name} · ${data.friendly_name}` : name
      await supabase.auth.passkey.update({ passkeyId: data.id, friendlyName: friendly.slice(0, 120) })
      setNotice(`Accesso con ${bioLabel} attivato su questo dispositivo.`)
      await loadPasskeys()
    } catch (e) {
      setError(passkeyErrorMessage(e))
    } finally {
      setPasskeyBusy(false)
    }
  }
  async function removePasskey(item: PasskeyListItem) {
    if (!supabase) return
    if (
      !window.confirm(
        `Rimuovere l’accesso biometrico per “${item.friendly_name || 'questo dispositivo'}”? Su quel dispositivo dovrai di nuovo accedere con email e password.`,
      )
    )
      return
    setPasskeyBusy(true)
    setError('')
    setNotice('')
    try {
      const { error } = await supabase.auth.passkey.delete({ passkeyId: item.id })
      if (error) throw error
      setNotice(
        'Dispositivo rimosso. Ricorda di eliminare la passkey anche dalle impostazioni del dispositivo, se non ti serve più.',
      )
      await loadPasskeys()
    } catch (e) {
      setError(passkeyErrorMessage(e))
    } finally {
      setPasskeyBusy(false)
    }
  }

  async function logout() {
    await supabase?.auth.signOut()
    setTransactions([])
    setAccounts([])
    setPasskeys([])
    setBudgets([])
  }

  async function ensureCategory(name: string, kind: TxType) {
    if (!supabase || !session || !name.trim()) return
    const scope = kind === 'transfer' ? 'transfer' : kind
    const exists = categories.some(
      c =>
        c.name.toLocaleLowerCase('it') === name.trim().toLocaleLowerCase('it') &&
        (c.kind === scope || c.kind === 'both'),
    )
    if (!exists) {
      const { error } = await supabase
        .from('categories')
        .insert({ user_id: session.user.id, name: name.trim(), kind: scope })
      if (error && error.code !== '23505') throw error
    }
  }
  function newTransaction() {
    const account = accounts[0]
    setEditingTx(null)
    setShowTxForm(true)
    setTxForm({ ...emptyTx(), account_id: account?.id ?? '', currency: account?.currency === 'USD' ? 'USD' : 'EUR' })
    resetReceiptForm(null)
    setError('')
    setNotice('')
  }
  function editTransaction(t: Tx) {
    setShowTxForm(true)
    setEditingTx(t.id)
    setTxForm({
      description: t.description,
      amount: String(t.amount),
      currency: accountCurrency(t.account_id, t.currency),
      type: t.type,
      occurred_on: t.occurred_on,
      category: t.category_id ?? (t.category ? '__legacy__' : ''),
      categoryLegacy: t.category ?? '',
      account_id: t.account_id ?? '',
      to_account_id: t.to_account_id ?? '',
      notes: t.notes ?? '',
      splits: validSplits(t.splits, Number(t.amount), t.type)
        ? t.splits.map(p => ({ category: p.category_id ?? `legacy:${p.category}`, amount: String(p.amount) }))
        : [],
    })
    resetReceiptForm(t.receipt_path ?? null)
    setError('')
    setNotice('')
    setTab('transactions')
  }
  async function saveTransaction(e: FormEvent) {
    e.preventDefault()
    if (!supabase || !session) return
    if (Number(txForm.amount) <= 0) {
      setError('Inserisci un importo maggiore di zero.')
      return
    }
    if (
      txForm.type === 'transfer' &&
      (!txForm.account_id || !txForm.to_account_id || txForm.account_id === txForm.to_account_id)
    ) {
      setError('Per un giroconto seleziona due conti diversi.')
      return
    }
    if (txForm.type === 'transfer' && accountCurrency(txForm.account_id) !== accountCurrency(txForm.to_account_id)) {
      setError(
        'I due conti usano valute diverse. Per ora registra un’uscita e un’entrata separate, così puoi inserire gli importi convertiti corretti.',
      )
      return
    }
    // Movimento diviso: ogni parte ha categoria e importo, e la somma deve tornare con l'importo.
    let splits: TxSplit[] | null = null
    if (txForm.type !== 'transfer' && txForm.splits.length > 0) {
      const parts = txForm.splits.map(row => {
        const category = categories.find(c => c.id === row.category)
        const legacy = row.category.startsWith('legacy:') ? row.category.slice('legacy:'.length) : ''
        return {
          category: category?.name ?? legacy,
          category_id: category?.id ?? null,
          amount: Math.round(Number(String(row.amount).replace(',', '.')) * 100) / 100,
        }
      })
      if (parts.length < 2) return setError('Per dividere il movimento servono almeno due categorie.')
      if (parts.some(p => !p.category || !(p.amount > 0)))
        return setError('Scegli una categoria e un importo maggiore di zero per ogni parte.')
      const partsTotal = parts.reduce((s, p) => s + p.amount, 0)
      if (!validSplits(parts, Number(txForm.amount), txForm.type))
        return setError(
          `La somma delle parti (${euro(partsTotal, txForm.currency)}) deve essere uguale all’importo (${euro(Number(txForm.amount), txForm.currency)}).`,
        )
      splits = parts
    }
    const hadSplits = Boolean(editingTx && transactions.find(t => t.id === editingTx)?.splits)
    setBusy(true)
    setError('')
    let uploadedPath: string | null = null
    try {
      // Prima si carica la foto nuova, poi si salva il movimento che la indica.
      let receiptPath = receiptRemoved ? null : editingReceiptPath
      if (receiptFile) {
        const photo = await compressReceipt(receiptFile)
        uploadedPath = newReceiptPath(session.user.id)
        const upload = await supabase.storage
          .from(RECEIPTS_BUCKET)
          .upload(uploadedPath, photo, { contentType: 'image/jpeg', upsert: false })
        if (upload.error) throw new Error(`Caricamento dello scontrino non riuscito: ${upload.error.message}`)
        receiptPath = uploadedPath
      }
      const selectedCategory = categories.find(c => c.id === txForm.category)
      const currency = txForm.account_id ? accountCurrency(txForm.account_id) : txForm.currency
      // Con le parti, le colonne classiche prendono la parte più grande (per le versioni vecchie delle app).
      const main = splits ? largestPart(splits) : null
      const payload = {
        description: txForm.description.trim(),
        amount: Number(txForm.amount),
        currency,
        type: txForm.type,
        occurred_on: txForm.occurred_on,
        category_id: main ? (main.category_id ?? null) : (selectedCategory?.id ?? null),
        category: main
          ? main.category
          : (selectedCategory?.name ??
            (txForm.category === '__legacy__' ? txForm.categoryLegacy.trim() || null : null)),
        ...(splits || hadSplits ? { splits } : {}),
        account_id: txForm.account_id || null,
        to_account_id: txForm.type === 'transfer' ? txForm.to_account_id || null : null,
        notes: txForm.notes.trim() || null,
        // Inviato solo se cambia: i movimenti senza scontrino non dipendono dalla colonna.
        ...(receiptPath !== editingReceiptPath ? { receipt_path: receiptPath } : {}),
      }
      const result = editingTx
        ? await supabase.from('transactions').update(payload).eq('id', editingTx)
        : await supabase.from('transactions').insert({ ...payload, user_id: session.user.id })
      if (result.error) throw result.error
      // Il file sostituito o rimosso non serve più.
      if (editingReceiptPath && editingReceiptPath !== receiptPath) removeReceiptFile(editingReceiptPath)
      setNotice(editingTx ? 'Movimento aggiornato.' : 'Movimento salvato correttamente.')
      setTxForm(emptyTx())
      resetReceiptForm(null)
      setEditingTx(null)
      setShowTxForm(false)
      await loadAll()
    } catch (e) {
      if (uploadedPath) removeReceiptFile(uploadedPath)
      setError(errorMessage(e))
    }
    setBusy(false)
  }
  function resetReceiptForm(existingPath: string | null) {
    setReceiptFile(null)
    setReceiptRemoved(false)
    setEditingReceiptPath(existingPath)
  }
  function removeReceiptFile(path: string) {
    void supabase?.storage.from(RECEIPTS_BUCKET).remove([path])
  }
  /** Link firmato valido 2 minuti: il bucket è privato. */
  async function openReceipt(path: string, title: string) {
    if (!supabase) return
    const { data, error } = await supabase.storage.from(RECEIPTS_BUCKET).createSignedUrl(path, 120)
    if (error || !data) return setError(`Scontrino non disponibile: ${error?.message ?? 'errore sconosciuto'}`)
    setReceiptView({ url: data.signedUrl, title: title || 'Scontrino' })
  }
  // Eliminazione immediata; per qualche secondo l'avviso "Annulla" reinserisce la stessa riga (stesso id).
  async function deleteTransaction(id: string) {
    if (!supabase) return
    const row = transactions.find(t => t.id === id)
    const { error } = await supabase.from('transactions').delete().eq('id', id)
    if (error) return setError(error.message)
    finalizeDeletedTx()
    if (row) {
      setNotice('')
      setDeletedTx(row)
      pendingDeleted.current = row
      undoTimer.current = window.setTimeout(finalizeDeletedTx, UNDO_DELETE_MS)
    } else setNotice('Movimento eliminato.')
    await loadAll()
  }
  /** Chiude l'avviso "Annulla": da qui l'eliminazione è definitiva e si cancella anche la foto dello scontrino. */
  function finalizeDeletedTx() {
    window.clearTimeout(undoTimer.current)
    const row = pendingDeleted.current
    pendingDeleted.current = null
    setDeletedTx(null)
    if (row?.receipt_path) removeReceiptFile(row.receipt_path)
  }
  async function undoDeleteTransaction() {
    const row = pendingDeleted.current
    window.clearTimeout(undoTimer.current)
    pendingDeleted.current = null
    setDeletedTx(null)
    if (!supabase || !row) return
    const { error } = await supabase.from('transactions').insert(row)
    if (error) return setError(`Ripristino non riuscito: ${error.message}`)
    setNotice('Movimento ripristinato.')
    await loadAll()
  }
  function dismissDeletedTx() {
    finalizeDeletedTx()
  }
  function backupJson() {
    const backup = {
      format: 'finanze-personali-cloud-backup',
      version: 1,
      exported_at: new Date().toISOString(),
      accounts,
      transactions,
      recurring_rules: recurring,
      savings_goals: goals,
      categories,
      budgets,
    }
    const blob = new Blob([JSON.stringify(backup, null, 2)], { type: 'application/json;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `finanze-personali-backup-${today()}.json`
    a.click()
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
    setNotice('Backup JSON scaricato sul dispositivo.')
  }

  function txCsv() {
    const headers = [
      'Data',
      'Tipo',
      'Descrizione',
      'Categoria',
      'Importo',
      'Valuta',
      'Conto',
      'Conto destinazione',
      'Note',
    ]
    const lines = transactions.map(t => [
      t.occurred_on,
      kindLabel(t.type),
      t.description,
      t.category ?? '',
      String(t.amount),
      accountCurrency(t.account_id, t.currency),
      accounts.find(a => a.id === t.account_id)?.name ?? '',
      accounts.find(a => a.id === t.to_account_id)?.name ?? '',
      t.notes ?? '',
    ])
    const csv = [headers, ...lines]
      .map(row => row.map(v => '"' + String(v ?? '').replace(/"/g, '""') + '"').join(';'))
      .join('\r\n')
    const blob = new Blob(['\ufeff' + csv], { type: 'text/csv;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = 'finanze-personali-movimenti.csv'
    a.click()
    URL.revokeObjectURL(url)
  }

  async function saveAccount(e: FormEvent) {
    e.preventDefault()
    if (!supabase || !session || !accountForm.name.trim()) return
    setBusy(true)
    setError('')
    const payload = {
      name: accountForm.name.trim(),
      opening_balance: Number(accountForm.opening_balance) || 0,
      currency: accountForm.currency,
      notes: accountForm.notes.trim(),
    }
    const changedCurrency = editingAccount && accountCurrency(editingAccount) !== accountForm.currency
    const hasActivity =
      editingAccount &&
      (transactions.some(t => t.account_id === editingAccount || t.to_account_id === editingAccount) ||
        recurring.some(r => r.account_id === editingAccount || r.to_account_id === editingAccount))
    if (changedCurrency && hasActivity) {
      setError(
        'Non puoi cambiare valuta a un conto che ha già movimenti o ricorrenze: i saldi esistenti restano nella valuta originale.',
      )
      setBusy(false)
      return
    }
    const result = editingAccount
      ? await supabase.from('accounts').update(payload).eq('id', editingAccount)
      : await supabase.from('accounts').insert({ ...payload, user_id: session.user.id })
    if (result.error) setError(result.error.message)
    else {
      setAccountForm({ name: '', opening_balance: '0', currency: 'EUR', notes: '' })
      setEditingAccount(null)
      setNotice('Conto salvato.')
      await loadAll()
    }
    setBusy(false)
  }
  async function deleteAccount(id: string) {
    if (!supabase) return
    if (accounts.length <= 1) {
      setError('Deve rimanere almeno un conto.')
      return
    }
    const usedByTransactions = transactions.some(t => t.account_id === id || t.to_account_id === id)
    const usedByRecurring = recurring.some(r => r.account_id === id || r.to_account_id === id)
    if (usedByTransactions || usedByRecurring) {
      setError('Non puoi eliminare un conto collegato a movimenti o ricorrenze. Modifica prima i collegamenti.')
      return
    }
    if (!window.confirm('Eliminare il conto selezionato?')) return
    const { error } = await supabase.from('accounts').delete().eq('id', id)
    if (error) setError(error.message)
    else {
      setNotice('Conto eliminato.')
      await loadAll()
    }
  }
  async function saveRecurring(e: FormEvent) {
    e.preventDefault()
    if (!supabase || !session) return
    if (Number(recForm.amount) <= 0) {
      setError('Inserisci un importo valido.')
      return
    }
    if (
      recForm.type === 'transfer' &&
      (!recForm.account_id || !recForm.to_account_id || recForm.account_id === recForm.to_account_id)
    ) {
      setError('Seleziona due conti diversi per il giroconto.')
      return
    }
    if (recForm.type === 'transfer' && accountCurrency(recForm.account_id) !== accountCurrency(recForm.to_account_id)) {
      setError(
        'I due conti usano valute diverse. Per ora registra un’uscita e un’entrata separate, con gli importi convertiti corretti.',
      )
      return
    }
    setBusy(true)
    setError('')
    try {
      await ensureCategory(recForm.category, recForm.type)
      const currency = recForm.account_id ? accountCurrency(recForm.account_id) : recForm.currency
      const payload = {
        description: recForm.description.trim(),
        amount: Number(recForm.amount),
        currency,
        type: recForm.type,
        category: recForm.category.trim() || null,
        account_id: recForm.account_id || null,
        to_account_id: recForm.type === 'transfer' ? recForm.to_account_id || null : null,
        frequency: recForm.frequency,
        interval_count: Math.max(1, Math.min(999, Number(recForm.interval_count) || 1)),
        next_due: recForm.next_due,
        active: recForm.active,
        day_of_month: Number(recForm.day_of_month),
        start_date: recForm.start_date || null,
        end_date: recForm.end_date || null,
        notes: recForm.notes.trim(),
      }
      const result = editingRec
        ? await supabase.from('recurring_rules').update(payload).eq('id', editingRec)
        : await supabase.from('recurring_rules').insert({ ...payload, user_id: session.user.id })
      if (result.error) throw result.error
      if (editingRec && recForm.frequency === 'monthly' && Number(recForm.interval_count) === 1) {
        const [year, month] = monthNow().split('-').map(Number)
        const lastDay = new Date(year, month, 0).getDate()
        const txDate = `${monthNow()}-${String(Math.min(Number(recForm.day_of_month) || 1, lastDay)).padStart(2, '0')}`
        const firstDay = `${monthNow()}-01`
        const nextMonthDate = new Date(year, month, 1)
        const afterMonth = `${nextMonthDate.getFullYear()}-${String(nextMonthDate.getMonth() + 1).padStart(2, '0')}-01`
        const sync = await supabase
          .from('transactions')
          .update({
            description: payload.description,
            amount: payload.amount,
            currency: payload.currency,
            type: payload.type,
            category: payload.category,
            account_id: payload.account_id,
            to_account_id: payload.to_account_id,
            occurred_on: txDate,
          })
          .eq('recurring_rule_id', editingRec)
          .gte('occurred_on', firstDay)
          .lt('occurred_on', afterMonth)
        if (sync.error) throw sync.error
      }
      setRecForm(emptyRecurring())
      setEditingRec(null)
      setNotice('Ricorrenza salvata.')
      await loadAll()
    } catch (e) {
      setError(errorMessage(e))
    }
    setBusy(false)
  }
  function editRecurring(r: Recurring) {
    setEditingRec(r.id)
    setRecForm({
      description: r.description,
      amount: String(r.amount),
      currency: accountCurrency(r.account_id, r.currency),
      type: r.type,
      category: r.category ?? '',
      account_id: r.account_id ?? '',
      to_account_id: r.to_account_id ?? '',
      frequency: r.frequency,
      interval_count: String(r.interval_count ?? 1),
      next_due: r.next_due,
      active: r.active,
      day_of_month: r.day_of_month || 1,
      start_date: r.start_date ?? r.next_due,
      end_date: r.end_date ?? '',
      notes: r.notes ?? '',
    })
  }
  async function deleteRecurring(id: string) {
    if (
      !supabase ||
      !window.confirm('Eliminare questa regola ricorrente? I movimenti già generati non verranno cancellati.')
    )
      return
    const { error } = await supabase.from('recurring_rules').delete().eq('id', id)
    if (error) setError(error.message)
    else {
      setNotice('Ricorrenza eliminata.')
      await loadAll()
    }
  }
  async function generateDue() {
    if (!supabase || !session) return
    setBusy(true)
    setError('')
    let generated = 0
    try {
      // La generazione avviene sul server (funzione SQL generate_due_recurring), la stessa usata
      // dall'app Android e dal job orario: qui la richiediamo subito, senza attendere il job.
      // La funzione crea al massimo 36 movimenti per regola a chiamata: si ripete finché serve.
      for (let round = 0; round < 10; round++) {
        const { data, error } = await supabase.rpc('generate_due_recurring')
        if (error) throw error
        const created = Number(data) || 0
        generated += created
        if (created === 0) break
      }
      setNotice(
        generated
          ? `Generati ${generated} movimenti ricorrenti.`
          : 'Non ci sono movimenti ricorrenti da generare oggi.',
      )
      await loadAll()
    } catch (e) {
      setError(errorMessage(e))
    }
    setBusy(false)
  }

  useEffect(() => {
    if (session && !autoGenerationDone.current && recurring.some(r => r.active && r.next_due <= today())) {
      autoGenerationDone.current = true
      void generateDue()
    }
  }, [session, recurring.length, recurring.map(r => r.next_due + String(r.active)).join('|')])

  async function saveGoal(e: FormEvent) {
    e.preventDefault()
    if (!supabase || !session) return
    if (Number(goalForm.target_amount) <= 0 || Number(goalForm.current_amount) < 0) {
      setError('Controlla gli importi dell’obiettivo.')
      return
    }
    const savedGoal = goals.find(goal => goal.id === editingGoal)
    if (
      savedGoal &&
      (savedGoal.currency ?? 'EUR') !== goalForm.currency &&
      (Number(savedGoal.target_amount) > 0 || Number(savedGoal.current_amount) > 0)
    ) {
      setError(
        'Per cambiare valuta a un obiettivo esistente, crea un nuovo obiettivo nella valuta desiderata: così gli importi salvati non cambiano significato.',
      )
      return
    }
    setBusy(true)
    setError('')
    const payload = {
      name: goalForm.name.trim(),
      target_amount: Number(goalForm.target_amount),
      current_amount: Number(goalForm.current_amount),
      currency: goalForm.currency,
      target_date: goalForm.target_date || null,
      notes: goalForm.notes.trim(),
    }
    const result = editingGoal
      ? await supabase.from('savings_goals').update(payload).eq('id', editingGoal)
      : await supabase.from('savings_goals').insert({ ...payload, user_id: session.user.id })
    if (result.error) setError(result.error.message)
    else {
      setGoalForm(emptyGoal())
      setEditingGoal(null)
      setNotice('Obiettivo salvato.')
      await loadAll()
    }
    setBusy(false)
  }
  function editGoal(g: Goal) {
    setEditingGoal(g.id)
    setGoalForm({
      name: g.name,
      target_amount: String(g.target_amount),
      current_amount: String(g.current_amount),
      currency: g.currency ?? 'EUR',
      target_date: g.target_date ?? '',
      notes: g.notes ?? '',
    })
  }
  function addGoalSaving(goal: Goal, trigger: HTMLButtonElement) {
    goalSavingTrigger.current = trigger
    setGoalSaving(goal)
    setGoalSavingAmount('')
    setGoalSavingError('')
    setError('')
    setNotice('')
  }
  async function saveGoalSaving(event: FormEvent) {
    event.preventDefault()
    if (!supabase || !goalSaving) return
    const amount = parseEuroAmount(goalSavingAmount)
    if (amount === null || amount <= 0) {
      setGoalSavingError('Inserisci una quota maggiore di zero.')
      return
    }
    setBusy(true)
    setGoalSavingError('')
    try {
      const { error } = await supabase
        .from('savings_goals')
        .update({ current_amount: Number(goalSaving.current_amount) + amount })
        .eq('id', goalSaving.id)
      if (error) throw error
      setGoalSaving(null)
      setGoalSavingAmount('')
      setNotice(`Aggiunti ${euro(amount)} a “${goalSaving.name}”.`)
      await loadAll()
    } catch (error) {
      setGoalSavingError(errorMessage(error))
    } finally {
      setBusy(false)
    }
  }
  async function deleteGoal(id: string) {
    if (!supabase || !window.confirm('Eliminare questo obiettivo?')) return
    const { error } = await supabase.from('savings_goals').delete().eq('id', id)
    if (error) setError(error.message)
    else {
      setNotice('Obiettivo eliminato.')
      await loadAll()
    }
  }
  async function addCategory(e: FormEvent) {
    e.preventDefault()
    if (!supabase || !session || !categoryForm.name.trim()) return
    const { error } = await supabase
      .from('categories')
      .insert({ user_id: session.user.id, name: categoryForm.name.trim(), kind: categoryForm.kind })
    if (error) setError(error.message)
    else {
      setCategoryForm({ name: '', kind: 'both' })
      setNotice('Categoria aggiunta.')
      await loadAll()
    }
  }
  async function saveBudget(e: FormEvent) {
    e.preventDefault()
    if (!supabase || !session) return
    const amount = parseEuroAmount(budgetForm.amount)
    if (!budgetForm.category_id) {
      setError('Scegli la categoria del budget.')
      return
    }
    if (amount === null || amount <= 0) {
      setError('Inserisci un importo mensile maggiore di zero.')
      return
    }
    setBusy(true)
    setError('')
    const payload = { category_id: budgetForm.category_id, amount, currency: budgetForm.currency }
    const result = editingBudget
      ? await supabase.from('budgets').update(payload).eq('id', editingBudget)
      : await supabase.from('budgets').insert({ ...payload, user_id: session.user.id })
    if (result.error)
      setError(
        result.error.code === '23505'
          ? 'Esiste già un budget per questa categoria: modificalo dall’elenco.'
          : errorMessage(result.error),
      )
    else {
      setBudgetForm(emptyBudget())
      setEditingBudget(null)
      setNotice(editingBudget ? 'Budget aggiornato.' : 'Budget creato.')
      await loadAll()
    }
    setBusy(false)
  }
  function editBudget(b: Budget) {
    setEditingBudget(b.id)
    setBudgetForm({ category_id: b.category_id, amount: String(b.amount).replace('.', ','), currency: b.currency })
    setError('')
    setNotice('')
  }
  async function deleteBudget(b: BudgetProgress) {
    if (!supabase || !window.confirm(`Eliminare il budget di “${b.categoryName}”? I movimenti non vengono modificati.`))
      return
    const { error } = await supabase.from('budgets').delete().eq('id', b.budget.id)
    if (error) setError(errorMessage(error))
    else {
      if (editingBudget === b.budget.id) {
        setEditingBudget(null)
        setBudgetForm(emptyBudget())
      }
      setNotice('Budget eliminato.')
      await loadAll()
    }
  }
  async function deleteCategory(id: string) {
    const hasBudget = budgets.some(b => b.category_id === id)
    if (
      !supabase ||
      !window.confirm(
        `Eliminare questa categoria?${hasBudget ? ' Verrà eliminato anche il suo budget mensile.' : ''} Lo storico dei movimenti manterrà il testo della categoria.`,
      )
    )
      return
    const { error } = await supabase.from('categories').delete().eq('id', id)
    if (error) setError(error.message)
    else {
      setNotice('Categoria eliminata.')
      await loadAll()
    }
  }

  async function inspectFile(e: ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0]
    if (!file) return
    setImportBusy(true)
    setError('')
    setImportPreview(null)
    setImportResult(null)
    setImportFileName(file.name)
    try {
      const { inspectSQLiteFile } = await import('../lib/sqliteImport')
      const p = await inspectSQLiteFile(file)
      setImportPreview(p)
      setNotice('Analisi completata. Il database non è ancora stato importato.')
    } catch (err) {
      setError(errorMessage(err))
    }
    setImportBusy(false)
    e.target.value = ''
  }
  async function runImport() {
    if (!importPreview) return
    if (
      !window.confirm(
        'Avviare l’importazione? I dati esistenti non saranno cancellati; i record già importati verranno saltati.',
      )
    )
      return
    setImportBusy(true)
    setError('')
    try {
      const { importSQLitePreview } = await import('../lib/sqliteImport')
      const result = await importSQLitePreview(importPreview)
      setImportResult(result)
      setNotice('Importazione completata.')
      await loadAll()
    } catch (e) {
      setError(errorMessage(e))
    }
    setImportBusy(false)
  }

  const filtered = useMemo(() => filterTransactions(transactions, filters), [transactions, filters])
  const reportRows = transactions.filter(t => t.occurred_on.startsWith(reportMonth))
  const reportIncome = reportRows
    .filter(t => t.type === 'income')
    .reduce((s, t) => s + (toDisplay(Number(t.amount), accountCurrency(t.account_id, t.currency)) ?? 0), 0)
  const reportExpense = reportRows
    .filter(t => t.type === 'expense')
    .reduce((s, t) => s + (toDisplay(Number(t.amount), accountCurrency(t.account_id, t.currency)) ?? 0), 0)
  const categoryTotals = Object.entries(
    expandSplits(reportRows)
      .filter(t => t.type !== 'transfer')
      .reduce<Record<string, number>>((a, t) => {
        const k = t.category || 'Senza categoria'
        a[k] =
          (a[k] || 0) +
          (t.type === 'income' ? 1 : -1) * (toDisplay(Number(t.amount), accountCurrency(t.account_id, t.currency)) ?? 0)
        return a
      }, {}),
  ).sort((a, b) => Math.abs(b[1]) - Math.abs(a[1]))
  const calendarTransactions = transactions.filter(t => t.occurred_on.startsWith(calendarMonth))
  const scheduledOccurrences = recurring
    .flatMap(rule => recurringDatesInMonth(rule, calendarMonth).map(occurred_on => ({ rule, occurred_on })))
    .filter(
      ({ rule, occurred_on }) =>
        !transactions.some(t => t.recurring_rule_id === rule.id && t.occurred_on === occurred_on),
    )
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
    session,
    setSession,
    authReady,
    setAuthReady,
    email,
    setEmail,
    password,
    setPassword,
    authMode,
    setAuthMode,
    authMessage,
    setAuthMessage,
    resetPasswordMode,
    setResetPasswordMode,
    tab,
    setTab,
    displayCurrency,
    setDisplayCurrency,
    accentColor,
    setAccentColor,
    showAccentPicker,
    setShowAccentPicker,
    currencyRate,
    setCurrencyRate,
    rateMessage,
    setRateMessage,
    dashboardMonth,
    setDashboardMonth,
    calendarMonth,
    setCalendarMonth,
    autoGenerationDone,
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
    loading,
    setLoading,
    busy,
    setBusy,
    error,
    setErrorState,
    notice,
    setNotice,
    deletedTx,
    undoDeleteTransaction,
    dismissDeletedTx,
    receiptFile,
    setReceiptFile,
    editingReceiptPath,
    receiptRemoved,
    setReceiptRemoved,
    receiptView,
    setReceiptView,
    openReceipt,
    setError,
    txForm,
    setTxForm,
    editingTx,
    setEditingTx,
    showTxForm,
    setShowTxForm,
    accountForm,
    setAccountForm,
    editingAccount,
    setEditingAccount,
    recForm,
    setRecForm,
    editingRec,
    setEditingRec,
    goalForm,
    setGoalForm,
    editingGoal,
    setEditingGoal,
    goalSaving,
    setGoalSaving,
    goalSavingAmount,
    setGoalSavingAmount,
    goalSavingError,
    setGoalSavingError,
    goalSavingInput,
    goalSavingDialog,
    goalSavingTrigger,
    categoryForm,
    setCategoryForm,
    budgets,
    setBudgets,
    emptyBudget,
    budgetForm,
    setBudgetForm,
    editingBudget,
    setEditingBudget,
    filters,
    setFilters,
    reportMonth,
    setReportMonth,
    importPreview,
    setImportPreview,
    importResult,
    setImportResult,
    importFileName,
    setImportFileName,
    importBusy,
    setImportBusy,
    device,
    bioLabel,
    BioIcon,
    passkeySupported,
    platformAuthenticator,
    setPlatformAuthenticator,
    passkeys,
    setPasskeys,
    passkeysLoading,
    setPasskeysLoading,
    passkeyBusy,
    setPasskeyBusy,
    loadAll,
    toDisplay,
    formatAmount,
    accountCurrency,
    hasUnavailableFx,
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
    dashboardCategories,
    login,
    resetPassword,
    saveNewPassword,
    loginWithPasskey,
    loadPasskeys,
    enablePasskey,
    removePasskey,
    logout,
    ensureCategory,
    newTransaction,
    editTransaction,
    saveTransaction,
    deleteTransaction,
    backupJson,
    txCsv,
    saveAccount,
    deleteAccount,
    saveRecurring,
    editRecurring,
    deleteRecurring,
    generateDue,
    saveGoal,
    editGoal,
    addGoalSaving,
    saveGoalSaving,
    deleteGoal,
    addCategory,
    saveBudget,
    editBudget,
    deleteBudget,
    deleteCategory,
    inspectFile,
    runImport,
    filtered,
    reportRows,
    reportIncome,
    reportExpense,
    categoryTotals,
    calendarTransactions,
    scheduledOccurrences,
    nav,
  }
}
