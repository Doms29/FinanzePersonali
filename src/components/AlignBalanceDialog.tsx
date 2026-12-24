import type { FormEvent } from 'react'
import type { Account, Recurring } from '../types'
import { X } from 'lucide-react'
import { balanceDifference, parseBalance } from '../lib/balanceAdjustment'
import { errorMessage } from '../lib/errorMessage'
import { dateLabel, euro } from '../lib/format'
import { settleLabel } from '../lib/recurringSettlement'
import { useEffect, useRef, useState } from 'react'

/** Finestra "Allinea saldo": si scrive il saldo reale e si vede la differenza prima di confermare. */
export function AlignBalanceDialog({
  account,
  balance,
  upcoming,
  busy,
  onClose,
  onSave,
}: {
  account: Account
  balance: number
  /** Ricorrenze del conto in arrivo: potrebbero essere già comprese nel saldo reale. */
  upcoming: Recurring[]
  busy: boolean
  onClose: () => void
  onSave: (account: Account, actual: number) => Promise<void>
}) {
  const [value, setValue] = useState('')
  const [error, setError] = useState('')
  const dialog = useRef<HTMLElement | null>(null)
  const actual = parseBalance(value)
  const difference = actual === null ? null : balanceDifference(balance, actual)

  // Alla chiusura il focus torna al pulsante che ha aperto la finestra.
  useEffect(() => {
    const trigger = document.activeElement as HTMLElement | null
    dialog.current?.querySelector('input')?.focus()
    return () => trigger?.focus()
  }, [])
  useEffect(() => {
    const handleKeys = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !busy) return onClose()
      if (event.key !== 'Tab') return
      const focusable = dialog.current?.querySelectorAll<HTMLElement>('button:not(:disabled), input:not(:disabled)')
      if (!focusable?.length) return
      const first = focusable[0]
      const last = focusable[focusable.length - 1]
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault()
        last.focus()
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault()
        first.focus()
      }
    }
    window.addEventListener('keydown', handleKeys)
    return () => window.removeEventListener('keydown', handleKeys)
  }, [busy, onClose])

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (actual === null) return setError('Scrivi il saldo reale, per esempio 1.240,50.')
    setError('')
    try {
      await onSave(account, actual)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <div className="dialog-backdrop">
      <section ref={dialog} className="dialog-card" role="dialog" aria-modal="true" aria-labelledby="align-title">
        <div className="panel-head">
          <div>
            <p className="eyebrow">ALLINEA SALDO</p>
            <h2 id="align-title">{account.name}</h2>
          </div>
          <button type="button" className="icon-btn" aria-label="Chiudi" disabled={busy} onClick={onClose}>
            <X size={17} />
          </button>
        </div>
        <p className="muted">
          Per l’app hai {euro(balance, account.currency)}. Scrivi quanto hai davvero: la differenza viene registrata
          come rettifica e non conta in entrate, uscite e budget.
        </p>
        <form className="stack-form" onSubmit={submit}>
          <label htmlFor="align-balance">Saldo reale di oggi ({account.currency})</label>
          <input
            id="align-balance"
            type="text"
            inputMode="text"
            autoComplete="off"
            placeholder="Es. 1.240,50"
            value={value}
            onChange={event => {
              setValue(event.target.value)
              setError('')
            }}
            aria-describedby="align-difference"
          />
          <p id="align-difference" className="muted" aria-live="polite">
            {difference === null
              ? 'Differenza: —'
              : difference === 0
                ? 'Il saldo è già corretto.'
                : `Differenza: ${difference > 0 ? '+' : '−'}${euro(Math.abs(difference), account.currency)}`}
          </p>
          {upcoming.length > 0 && (
            <div className="notice-card align-upcoming">
              <b>In arrivo su questo conto</b>
              {upcoming.map(r => (
                <p key={r.id}>
                  {r.description}, {euro(Number(r.amount), account.currency)}, il {dateLabel(r.next_due)}. Se è già nel
                  saldo che scrivi, poi vai in Ricorrenze e tocca “{settleLabel(r.type)}” → “Sì, è già nel mio saldo”:
                  così non verrà contato due volte.
                </p>
              ))}
            </div>
          )}
          {error && (
            <p className="error" role="alert">
              {error}
            </p>
          )}
          <div className="form-actions">
            <button type="button" className="secondary" disabled={busy} onClick={onClose}>
              Annulla
            </button>
            <button type="submit" className="primary" disabled={busy || difference === 0}>
              {busy ? 'Salvataggio…' : 'Allinea saldo'}
            </button>
          </div>
        </form>
      </section>
    </div>
  )
}
