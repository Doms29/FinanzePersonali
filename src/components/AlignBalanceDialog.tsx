import type { Account, Recurring, Tx } from '../types'
import { Dialog } from './Dialog'
import { calculateAccountBalance } from '../lib/accountBalance'
import { dateLabel, euro, today } from '../lib/format'
import { errorMessage } from '../lib/errorMessage'
import { findDifference } from '../lib/moneyTools'
import { parseBalance } from '../lib/balanceAdjustment'
import { settleLabel, upcomingRules } from '../lib/recurringSettlement'
import { useFinance } from '../state/FinanceContext'
import { useState } from 'react'

/** Mostra la finestra per il conto scelto (Home e Conti). */
export function AlignBalance() {
  const { aligningAccount, setAligningAccount, recurring } = useFinance()
  if (!aligningAccount) return null
  return <AlignBalanceDialog key={aligningAccount.id} account={aligningAccount} upcoming={upcomingRules(recurring, aligningAccount.id, today())} onClose={() => setAligningAccount(null)} />
}

/**
 * "Allinea saldo" e "Trova la differenza": si scrive quanto c'è davvero, il sito mostra quali movimenti
 * possono spiegare la differenza e, se non si trova, la registra come rettifica.
 */
function AlignBalanceDialog({ account, upcoming, onClose }: { account: Account; upcoming: Recurring[]; onClose: () => void }) {
  const { accounts, transactions, busy, alignBalance, moveToAccount, deleteTransaction, cashAccount, markCashChecked } = useFinance()
  const [value, setValue] = useState('')
  const [error, setError] = useState('')
  const [all, setAll] = useState(false)
  const show = (n: number) => euro(n, account.currency)
  const balance = calculateAccountBalance(account.id, account.opening_balance, transactions, today())
  const actual = parseBalance(value)
  const report = actual === null ? null : findDifference(account.id, balance, actual, transactions, today())
  const others = accounts.filter(a => a.id !== account.id && a.currency === account.currency)
  const checked = () => { if (account.id === cashAccount?.id) markCashChecked() }

  async function align() {
    if (actual === null) return
    setError('')
    try {
      await alignBalance(account, actual)
      checked()
    } catch (e) {
      setError(errorMessage(e))
    }
  }
  const sign = (t: Tx) => (t.type === 'income' ? '+' : t.type === 'expense' ? '−' : '')
  return (
    <Dialog title={account.name} busy={busy} onClose={onClose}>
      <p className="muted">Per l’app hai {show(balance)}. Quanto hai davvero?</p>
      <label htmlFor="align-balance">Saldo reale di oggi ({account.currency})</label>
      <input id="align-balance" data-autofocus autoComplete="off" placeholder="Es. 1.240,50" value={value} onChange={e => { setValue(e.target.value); setError('') }} aria-describedby="align-difference" />
      <p id="align-difference" className="align-result" aria-live="polite">
        {!report ? (value ? 'Scrivi un importo, per esempio 1.240,50.' : '') : report.difference === 0 ? 'Tutto torna.' : report.difference > 0 ? `Hai ${show(report.difference)} in più di quanto dice l’app.` : `Ti mancano ${show(-report.difference)} rispetto all’app.`}
      </p>
      {report && report.difference === 0 && (
        <button className="primary full-width" onClick={() => { checked(); onClose() }}>
          Fatto
        </button>
      )}
      {report && report.difference !== 0 && (
        <>
          {report.suspects.length > 0 && <p className="muted">Potrebbe essere uno di questi:</p>}
          {report.suspects.slice(0, 4).map(({ tx, reason, left }) => {
            const from = accounts.find(a => a.id === tx.account_id)
            return (
              <div className="suspect" key={tx.id + reason}>
                <div className="grow">
                  <b>{tx.description}</b>
                  <small>
                    {dateLabel(tx.occurred_on)} ·{' '}
                    {reason === 'other_account' ? `segnato ${from ? `su ${from.name}` : 'senza conto'}: era qui?` : reason === 'wrong_account' ? 'segnato qui: era su un altro conto?' : 'sembra scritto due volte'}
                    {left !== 0 && ` Resterebbero ${show(Math.abs(left))} da spiegare.`}
                  </small>
                </div>
                <strong>{sign(tx)}{show(Number(tx.amount))}</strong>
                {reason === 'duplicate' ? (
                  <button className="secondary" disabled={busy} onClick={() => void deleteTransaction(tx.id)}>Elimina il doppione</button>
                ) : reason === 'other_account' ? (
                  (!from || from.currency === account.currency) && <button className="secondary" disabled={busy} onClick={() => void moveToAccount(tx, account.id)}>Sì, sposta su {account.name}</button>
                ) : (
                  others.slice(0, 2).map(o => <button key={o.id} className="secondary" disabled={busy} onClick={() => void moveToAccount(tx, o.id)}>Era su {o.name}</button>)
                )}
              </div>
            )
          })}
          {report.rows.length > 0 && (
            <button className="text-button" onClick={() => setAll(!all)}>
              {all ? 'Nascondi i movimenti' : `Vedi i ${report.rows.length} movimenti dal ${dateLabel(report.since)}`}
            </button>
          )}
          {all && report.rows.slice(0, 40).map(t => (
            <div className="compact-row" key={t.id}>
              <div className="grow"><b>{t.description}</b><small>{dateLabel(t.occurred_on)}</small></div>
              <strong>{sign(t)}{show(Number(t.amount))}</strong>
            </div>
          ))}
          {upcoming.map(r => (
            <p className="notice-card" key={r.id}>
              In arrivo: {r.description}, {show(Number(r.amount))}, il {dateLabel(r.next_due)}. Se è già in questi soldi, prima tocca “{settleLabel(r.type)}” in Piano, così non conta due volte.
            </p>
          ))}
          {error && <p className="error" role="alert">{error}</p>}
          <p className="muted">Se non lo trovi, puoi registrare la differenza: corregge il saldo ma non conta in entrate, uscite e budget.</p>
          <button className="primary full-width" disabled={busy} onClick={() => void align()}>
            {busy ? 'Salvataggio…' : `Registra ${report.difference > 0 ? '+' : '−'}${show(Math.abs(report.difference))}`}
          </button>
        </>
      )}
    </Dialog>
  )
}
