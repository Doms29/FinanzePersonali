import type { Currency } from '../lib/currency'
import { AlignBalanceDialog } from '../components/AlignBalanceDialog'
import { Pencil, Scale, Trash2, WalletCards } from 'lucide-react'
import { calculateAccountBalance } from '../lib/accountBalance'
import { euro, today } from '../lib/format'
import { upcomingRules } from '../lib/recurringSettlement'
import { useFinance } from '../state/FinanceContext'

export function AccountsPage() {
  const {
    accounts,
    transactions,
    recurring,
    busy,
    accountForm,
    setAccountForm,
    editingAccount,
    setEditingAccount,
    formatAmount,
    saveAccount,
    aligningAccount,
    setAligningAccount,
    alignBalance,
    deleteAccount,
  } = useFinance()
  return (
    <>
      <section className="page-section">
        <div className="page-heading">
          <div>
            <p className="eyebrow">GESTIONE LIQUIDITÀ</p>
            <h1>Conti e portafogli</h1>
            <p className="muted">Ogni conto mantiene un saldo iniziale e i propri movimenti.</p>
          </div>
        </div>
        <div className="two-column">
          <div className="panel">
            <div className="panel-head">
              <h2>{editingAccount ? 'Modifica conto' : 'Nuovo conto'}</h2>
            </div>
            <form onSubmit={saveAccount} className="stack-form">
              <label>Nome conto</label>
              <input
                required
                value={accountForm.name}
                onChange={e => setAccountForm({ ...accountForm, name: e.target.value })}
                placeholder="Es. Conto corrente"
              />
              <label>Valuta del conto</label>
              <select
                value={accountForm.currency}
                onChange={e => setAccountForm({ ...accountForm, currency: e.target.value as Currency })}
              >
                <option value="EUR">EUR · Euro</option>
                <option value="USD">USD · Dollaro USA</option>
              </select>
              <label>Saldo iniziale ({accountForm.currency})</label>
              <input
                type="number"
                step="0.01"
                value={accountForm.opening_balance}
                onChange={e => setAccountForm({ ...accountForm, opening_balance: e.target.value })}
              />
              <label>Note</label>
              <textarea
                rows={3}
                value={accountForm.notes}
                onChange={e => setAccountForm({ ...accountForm, notes: e.target.value })}
              />
              <div className="form-actions">
                <button className="primary" disabled={busy}>
                  {editingAccount ? 'Salva conto' : 'Crea conto'}
                </button>
                {editingAccount && (
                  <button
                    type="button"
                    className="secondary"
                    onClick={() => {
                      setEditingAccount(null)
                      setAccountForm({ name: '', opening_balance: '0', currency: 'EUR', notes: '' })
                    }}
                  >
                    Annulla
                  </button>
                )}
              </div>
            </form>
          </div>
          <div className="account-grid">
            {accounts.map(a => {
              const bal = calculateAccountBalance(a.id, a.opening_balance, transactions, today())
              return (
                <article className="panel account-card" key={a.id}>
                  <div className="account-card-top">
                    <div className="account-icon">
                      <WalletCards />
                    </div>
                    <div className="row-actions">
                      <button
                        className="icon-btn"
                        onClick={() => {
                          setEditingAccount(a.id)
                          setAccountForm({
                            name: a.name,
                            opening_balance: String(a.opening_balance),
                            currency: a.currency === 'USD' ? 'USD' : 'EUR',
                            notes: a.notes ?? '',
                          })
                        }}
                        aria-label={`Modifica conto ${a.name}`}
                      >
                        <Pencil size={15} />
                      </button>
                      <button
                        className="icon-btn danger-btn"
                        onClick={() => void deleteAccount(a.id)}
                        aria-label={`Elimina conto ${a.name}`}
                      >
                        <Trash2 size={15} />
                      </button>
                    </div>
                  </div>
                  <h3>
                    {a.name} · {a.currency}
                  </h3>
                  <strong>{formatAmount(bal, a.currency === 'USD' ? 'USD' : 'EUR')}</strong>
                  <small>Saldo iniziale {euro(Number(a.opening_balance), a.currency === 'USD' ? 'USD' : 'EUR')}</small>
                  {a.notes && <p>{a.notes}</p>}
                  <button className="secondary full-width" onClick={() => setAligningAccount(a)}>
                    <Scale size={15} /> Allinea saldo
                  </button>
                </article>
              )
            })}
            {accounts.length === 0 && <div className="empty">Non hai ancora creato conti.</div>}
          </div>
        </div>
      </section>
      {aligningAccount && (
        <AlignBalanceDialog
          account={aligningAccount}
          balance={calculateAccountBalance(aligningAccount.id, aligningAccount.opening_balance, transactions, today())}
          upcoming={upcomingRules(recurring, aligningAccount.id, today())}
          busy={busy}
          onClose={() => setAligningAccount(null)}
          onSave={alignBalance}
        />
      )}
    </>
  )
}
