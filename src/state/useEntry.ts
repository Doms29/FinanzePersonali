import type { Currency } from '../lib/currency'
import type { Category, Tab, Tx, TxType } from '../types'
import type { ActionContext } from './useFinanceData'
import type { useTransactionActions } from './useTransactionActions'
import type { CategoryPlan } from '../lib/categoryTree'
import type { PersonDebt } from '../lib/moneyTools'
import { RECEIPTS_BUCKET } from '../lib/receipts'
import { TRASH_DAYS, isCashCheckDue } from '../lib/moneyTools'
import { addDays } from '../lib/dates'
import { emptyTx, today } from '../lib/format'
import { errorMessage } from '../lib/errorMessage'
import { supabase } from '../lib/supabase'
import { useEffect, useRef, useState } from 'react'

/** Movimento in preparazione nell'inserimento guidato. account_id: null = da scegliere, '' = senza conto. */
export type EntryForm = {
  type: TxType
  amount: string
  account_id: string | null
  to_account_id: string | null
  category_id: string | null
  description: string
  occurred_on: string
  person_debt_id: string | null
}
export const emptyEntry = (): EntryForm => ({ type: 'expense', amount: '', account_id: null, to_account_id: null, category_id: null, description: '', occurred_on: today(), person_debt_id: null })
export const isCashName = (name: string) => /contant|cash|portafogli/i.test(name)

export type Reclass = { tx: Tx; name: string; from: string | null; preset: boolean }

const CHECK_KEY = 'finanze-personali-cash-checked'
const DISMISSED_KEY = 'finanze-personali-dismissed'
const readList = (key: string) => {
  try {
    return JSON.parse(localStorage.getItem(key) ?? '[]') as string[]
  } catch {
    return []
  }
}

/** Azioni della 3.0: inserimento guidato, soldi con le persone, cestino, categorie organizzate, promemoria. */
export function useEntry({ session, messages, data }: ActionContext, setTab: (tab: Tab) => void, transactions: ReturnType<typeof useTransactionActions>) {
  const { setBusy, setError, setNotice } = messages
  const { accounts, loadAll } = data
  const [entry, setEntry] = useState<EntryForm | null>(null)
  const [cashChecked, setCashChecked] = useState(() => localStorage.getItem(CHECK_KEY))
  const [dismissed, setDismissed] = useState<string[]>(() => readList(DISMISSED_KEY))
  // Un salvataggio alla volta: un doppio clic non crea doppioni.
  const working = useRef(false)

  async function run(work: () => Promise<string | void>): Promise<boolean> {
    if (!supabase || !session || working.current) return false
    working.current = true
    setBusy(true)
    setError('')
    try {
      const message = await work()
      await loadAll()
      if (message) setNotice(message)
      return true
    } catch (e) {
      setError(errorMessage(e))
      return false
    } finally {
      working.current = false
      setBusy(false)
    }
  }
  const must = <T,>(result: { data: T; error: unknown }): T => {
    if (result.error) throw result.error
    return result.data
  }

  const newEntry = (draft: Partial<EntryForm> = {}) => {
    setError('')
    setEntry({ ...emptyEntry(), ...draft })
  }
  const saveEntry = (form: EntryForm, amount: number, currency: Currency) => {
    const id = crypto.randomUUID()
    return run(async () => {
      const category = data.categories.find(c => c.id === form.category_id)
      must(
        await supabase!.from('transactions').insert({
          id,
          user_id: session!.user.id,
          description: form.description.trim(),
          amount,
          currency,
          type: form.type,
          occurred_on: form.occurred_on,
          category_id: form.type === 'transfer' ? null : (category?.id ?? null),
          category: form.type === 'transfer' ? null : (category?.name ?? null),
          account_id: form.account_id || null,
          to_account_id: form.type === 'transfer' ? form.to_account_id : null,
          ...(form.person_debt_id ? { person_debt_id: form.person_debt_id } : {}),
        }),
      )
      return 'Movimento salvato.'
    })
  }
  /** Passa al modulo completo (note, scontrino, più categorie) con le risposte già date. */
  function openFullForm(form: EntryForm, amount: number) {
    transactions.newTransaction()
    transactions.setTxForm({
      ...emptyTx(),
      type: form.type,
      amount: String(amount),
      description: form.description,
      occurred_on: form.occurred_on,
      category: form.category_id ?? '',
      account_id: form.account_id ?? '',
      to_account_id: form.to_account_id ?? '',
      currency: accounts.find(a => a.id === form.account_id)?.currency === 'USD' ? 'USD' : 'EUR',
      person_debt_id: form.person_debt_id ?? '',
    })
    setTab('transactions')
  }
  /** Prelievo: da Revolut (o dal primo conto che non sono i contanti) ai contanti. */
  const cash = accounts.find(a => isCashName(a.name)) ?? null
  const bank = cash && (accounts.find(a => /revolut/i.test(a.name) && a.currency === cash.currency) ?? accounts.find(a => a.id !== cash.id && a.currency === cash.currency))

  const moveToAccount = (tx: Tx, accountId: string) =>
    run(async () => {
      must(await supabase!.from('transactions').update({ account_id: accountId }).eq('id', tx.id))
      return `${tx.description} spostato su ${accounts.find(a => a.id === accountId)?.name}.`
    })

  async function addCategoryNamed(name: string, kind: string, parentId: string | null): Promise<string | null> {
    let id: string | null = null
    await run(async () => {
      const row = must(await supabase!.from('categories').insert({ user_id: session!.user.id, name, kind, parent_id: parentId }).select('id').single())
      id = (row as { id: string } | null)?.id ?? null
    })
    return id
  }
  const saveCategory = (id: string | null, values: Pick<Category, 'name' | 'kind' | 'color'> & { parent_id: string | null; icon: string | null }) =>
    run(async () => {
      must(id ? await supabase!.from('categories').update(values).eq('id', id) : await supabase!.from('categories').insert({ ...values, user_id: session!.user.id }))
      return 'Categoria salvata.'
    })

  /** Crea le categorie proposte e sposta i movimenti scelti. Se si interrompe si può rifare: riparte da quello che manca. */
  const organize = (plan: CategoryPlan | null, chosen: Reclass[]) =>
    run(async () => {
      const key = (name: string) => name.toLocaleLowerCase('it')
      const ids = new Map(data.categories.map(c => [key(c.name), c.id]))
      for (const r of plan?.rename ?? []) {
        must(await supabase!.from('categories').update({ name: r.to }).eq('id', r.id))
        ids.set(key(r.to), r.id)
      }
      for (const c of plan?.create ?? []) {
        const row = must(
          await supabase!
            .from('categories')
            .insert({ user_id: session!.user.id, name: c.name, kind: c.kind, icon: c.icon, color: c.color, parent_id: c.parent ? (ids.get(key(c.parent)) ?? null) : null })
            .select('id')
            .single(),
        ) as { id: string } | null
        if (row) ids.set(key(c.name), row.id)
      }
      let moved = 0
      for (const { tx, name } of chosen) {
        const id = ids.get(key(name))
        if (!id) continue
        must(await supabase!.from('transactions').update({ category_id: id, category: name }).eq('id', tx.id))
        moved++
      }
      dismiss('organize')
      const created = plan?.create.length ?? 0
      return [created ? `${created} categorie aggiunte` : '', moved ? `${moved} moviment${moved === 1 ? 'o ordinato' : 'i ordinati'}` : ''].filter(Boolean).join(', ') + '.'
    })

  const saveDebt = (id: string | null, values: Pick<PersonDebt, 'person' | 'direction' | 'amount' | 'notes'>) =>
    run(async () => {
      must(id ? await supabase!.from('person_debts').update(values).eq('id', id) : await supabase!.from('person_debts').insert({ ...values, user_id: session!.user.id }))
      return 'Salvato.'
    })
  const deleteDebt = (debt: PersonDebt) =>
    window.confirm(`Eliminare “${debt.person}”? I movimenti già registrati restano.`)
      ? run(async () => {
          must(await supabase!.from('person_debts').delete().eq('id', debt.id))
          return 'Eliminato.'
        })
      : Promise.resolve(false)

  const restoreTransaction = (id: string) =>
    run(async () => {
      must(await supabase!.rpc('restore_transaction', { p_id: id }))
      return 'Movimento recuperato.'
    })
  // Dal cestino scaduto si cancella anche la foto dello scontrino.
  useEffect(() => {
    if (!supabase || data.expiredTrash.length === 0) return
    const rows = data.expiredTrash
    const photos = rows.map(r => r.payload.receipt_path).filter((p): p is string => !!p)
    void (async () => {
      if (photos.length) await supabase!.storage.from(RECEIPTS_BUCKET).remove(photos)
      await supabase!.from('deleted_transactions').delete().in('id', rows.map(r => r.id))
    })()
  }, [data.expiredTrash])

  function markCashChecked() {
    localStorage.setItem(CHECK_KEY, today())
    setCashChecked(today())
  }
  function dismiss(key: string) {
    setDismissed(list => {
      const next = [...new Set([...list, key])]
      localStorage.setItem(DISMISSED_KEY, JSON.stringify(next))
      return next
    })
  }

  return {
    entry,
    setEntry,
    newEntry,
    saveEntry,
    openFullForm,
    cashAccount: cash,
    withdraw: cash && bank ? () => newEntry({ type: 'transfer', account_id: bank.id, to_account_id: cash.id, description: 'Prelievo' }) : null,
    moveToAccount,
    addCategoryNamed,
    saveCategory,
    organize,
    saveDebt,
    deleteDebt,
    restoreTransaction,
    cashCheckDue: isCashCheckDue(cashChecked, today()),
    markCashChecked,
    dismissed,
    dismiss,
  }
}

export const trashLimit = () => addDays(today(), -TRASH_DAYS)
