import type { FormEvent } from 'react'
import type { Recurring } from '../types'
import { X } from 'lucide-react'
import { dateLabel, euro, today } from '../lib/format'
import { addInterval } from '../lib/recurringDates'
import { errorMessage } from '../lib/errorMessage'
import { parseBalance } from '../lib/balanceAdjustment'
import { settleLabel } from '../lib/recurringSettlement'
import { useEffect, useRef, useState } from 'react'

export type SettleChoice = { record: true; date: string; amount: number } | { record: false }

/** Finestra "Già ricevuto / Già pagato": aggiunge ora il movimento oppure salta solo questa volta. */
export function SettleRecurringDialog({
  rule,
  busy,
  onClose,
  onSave,
}: {
  rule: Recurring
  busy: boolean
  onClose: () => void
  onSave: (rule: Recurring, choice: SettleChoice) => Promise<void>
}) {
  const [record, setRecord] = useState<boolean | null>(null)
  const [date, setDate] = useState(today())
  const [amount, setAmount] = useState(Number(rule.amount).toFixed(2).replace('.', ','))
  const [error, setError] = useState('')
  const dialog = useRef<HTMLElement | null>(null)
  const currency = rule.currency ?? 'EUR'
  const next = addInterval(rule.next_due, rule.frequency, rule.day_of_month, rule.interval_count)
  const finished = Boolean(rule.end_date && next > rule.end_date)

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
    if (record === null) return setError('Scegli una delle due possibilità.')
    const value = parseBalance(amount)
    if (record && (value === null || value <= 0)) return setError('Scrivi un importo valido, per esempio 1.240,50.')
    if (record && (!date || date > today())) return setError('La data non può essere futura.')
    setError('')
    try {
      await onSave(rule, record ? { record: true, date, amount: value as number } : { record: false })
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <div className="dialog-backdrop">
      <section ref={dialog} className="dialog-card" role="dialog" aria-modal="true" aria-labelledby="settle-title">
        <div className="panel-head">
          <div>
            <p className="eyebrow">{settleLabel(rule.type).toLocaleUpperCase('it')}</p>
            <h2 id="settle-title">{rule.description}</h2>
          </div>
          <button type="button" className="icon-btn" aria-label="Chiudi" disabled={busy} onClick={onClose}>
            <X size={17} />
          </button>
        </div>
        <p className="muted">
          Previsto il {dateLabel(rule.next_due)}: {euro(Number(rule.amount), currency)}. È già nel saldo che vedi
          nell’app?
        </p>
        <form className="stack-form" onSubmit={submit}>
          <label className="check-label settle-choice">
            <input
              type="radio"
              name="settle"
              checked={record === true}
              onChange={() => {
                setRecord(true)
                setError('')
              }}
            />
            <span>
              <b>No, aggiungilo adesso</b>
              <small>Crea il movimento e aggiorna il saldo.</small>
            </span>
          </label>
          {record && (
            <div className="form-grid">
              <div className="field">
                <label htmlFor="settle-date">Data reale</label>
                <input
                  id="settle-date"
                  type="date"
                  required
                  max={today()}
                  value={date}
                  onChange={e => setDate(e.target.value)}
                />
              </div>
              <div className="field">
                <label htmlFor="settle-amount">Importo reale ({currency})</label>
                <input
                  id="settle-amount"
                  type="text"
                  inputMode="decimal"
                  autoComplete="off"
                  value={amount}
                  onChange={e => setAmount(e.target.value)}
                />
              </div>
            </div>
          )}
          <label className="check-label settle-choice">
            <input
              type="radio"
              name="settle"
              checked={record === false}
              onChange={() => {
                setRecord(false)
                setError('')
              }}
            />
            <span>
              <b>Sì, è già nel mio saldo</b>
              <small>Non aggiunge nulla: salta solo questa volta.</small>
            </span>
          </label>
          <p className="muted">
            {finished ? 'Era l’ultima volta prevista.' : `La prossima volta resta prevista il ${dateLabel(next)}.`}
          </p>
          {error && (
            <p className="error" role="alert">
              {error}
            </p>
          )}
          <div className="form-actions">
            <button type="button" className="secondary" disabled={busy} onClick={onClose}>
              Annulla
            </button>
            <button type="submit" className="primary" disabled={busy || record === null}>
              {busy ? 'Salvataggio…' : 'Conferma'}
            </button>
          </div>
        </form>
      </section>
    </div>
  )
}
