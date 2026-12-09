import type { Currency } from '../lib/currency'
import { Camera, Download, Plus, ReceiptText, Search, X } from 'lucide-react'
import { TransactionList } from '../components/TransactionList'
import { emptyTx } from '../lib/format'
import { useFinance } from '../state/FinanceContext'

export function TransactionsPage() {
  const {
    accounts,
    transactions,
    categories,
    busy,
    txForm,
    setTxForm,
    editingTx,
    setEditingTx,
    showTxForm,
    setShowTxForm,
    filters,
    setFilters,
    formatAmount,
    accountCurrency,
    newTransaction,
    editTransaction,
    saveTransaction,
    deleteTransaction,
    txCsv,
    filtered,
    receiptFile,
    setReceiptFile,
    editingReceiptPath,
    receiptRemoved,
    setReceiptRemoved,
    openReceipt,
  } = useFinance()
  const hasSavedReceipt = Boolean(editingReceiptPath) && !receiptRemoved && !receiptFile
  return (
    <>
      <section className="page-section">
        <div className="page-heading">
          <div>
            <p className="eyebrow">REGISTRO FINANZIARIO</p>
            <h1>Movimenti</h1>
            <p className="muted">Registra entrate, uscite e trasferimenti tra conti.</p>
          </div>
          <div className="heading-actions">
            <button className="secondary" onClick={txCsv}>
              <Download size={16} /> Esporta CSV
            </button>
            <button className="primary" onClick={newTransaction}>
              <Plus size={17} /> Nuovo
            </button>
          </div>
        </div>
        <div className="filter-bar">
          <div className="search-field">
            <Search size={16} />
            <input
              placeholder="Cerca descrizione o categoria"
              value={filters.search}
              onChange={e => setFilters({ ...filters, search: e.target.value })}
            />
          </div>
          <select value={filters.type} onChange={e => setFilters({ ...filters, type: e.target.value })}>
            <option value="all">Tutti i tipi</option>
            <option value="income">Entrate</option>
            <option value="expense">Uscite</option>
            <option value="transfer">Giroconti</option>
          </select>
          <select value={filters.account} onChange={e => setFilters({ ...filters, account: e.target.value })}>
            <option value="all">Tutti i conti</option>
            {accounts.map(a => (
              <option key={a.id} value={a.id}>
                {a.name}
              </option>
            ))}
          </select>
          <input
            type="month"
            value={filters.month === 'all' ? '' : filters.month}
            onChange={e => setFilters({ ...filters, month: e.target.value || 'all' })}
          />
          <select value={filters.category} onChange={e => setFilters({ ...filters, category: e.target.value })}>
            <option value="all">Tutte le categorie</option>
            {categories.map(c => (
              <option key={c.id} value={c.id}>
                {c.name}
              </option>
            ))}
            {[...new Set(transactions.filter(t => !t.category_id && t.category).map(t => t.category as string))]
              .sort()
              .map(name => (
                <option key={`legacy:${name}`} value={`legacy:${name}`}>
                  {name} (storica)
                </option>
              ))}
          </select>
        </div>
        <div className="panel list-panel">
          <div className="panel-head">
            <h2>{filtered.length} movimenti</h2>
            <span className="muted">Filtri applicati in tempo reale</span>
          </div>
          {filtered.length === 0 ? (
            <div className="empty">Nessun movimento corrisponde ai filtri selezionati.</div>
          ) : (
            <TransactionList
              rows={filtered}
              accounts={accounts}
              categories={categories}
              onEdit={editTransaction}
              onDelete={deleteTransaction}
              formatAmount={formatAmount}
            />
          )}
        </div>
        {showTxForm && (
          <div className="panel form-panel">
            <div className="panel-head">
              <div>
                <p className="eyebrow">{editingTx ? 'MODIFICA' : 'NUOVA REGISTRAZIONE'}</p>
                <h2>{editingTx ? 'Modifica movimento' : 'Nuovo movimento'}</h2>
              </div>
              <button
                className="icon-btn"
                onClick={() => {
                  setEditingTx(null)
                  setShowTxForm(false)
                  setTxForm(emptyTx())
                }}
                aria-label="Chiudi modulo movimento"
              >
                <X size={17} />
              </button>
            </div>
            <form onSubmit={saveTransaction} className="form-grid finance-form">
              <div className="field span-2">
                <label>Tipologia</label>
                <div className="type-switch">
                  <button
                    type="button"
                    className={txForm.type === 'expense' ? 'selected' : ''}
                    onClick={() => setTxForm({ ...txForm, type: 'expense' })}
                  >
                    Uscita
                  </button>
                  <button
                    type="button"
                    className={txForm.type === 'income' ? 'selected' : ''}
                    onClick={() => setTxForm({ ...txForm, type: 'income' })}
                  >
                    Entrata
                  </button>
                  <button
                    type="button"
                    className={txForm.type === 'transfer' ? 'selected' : ''}
                    onClick={() => setTxForm({ ...txForm, type: 'transfer' })}
                  >
                    Giroconto
                  </button>
                </div>
              </div>
              <div className="field span-2">
                <label>Descrizione</label>
                <input
                  required
                  value={txForm.description}
                  onChange={e => setTxForm({ ...txForm, description: e.target.value })}
                  placeholder="Descrizione del movimento"
                />
              </div>
              <div className="field">
                <label>Importo ({txForm.account_id ? accountCurrency(txForm.account_id) : txForm.currency})</label>
                <input
                  required
                  type="number"
                  min="0.01"
                  step="0.01"
                  value={txForm.amount}
                  onChange={e => setTxForm({ ...txForm, amount: e.target.value })}
                />
              </div>
              <div className="field">
                <label>Data</label>
                <input
                  required
                  type="date"
                  value={txForm.occurred_on}
                  onChange={e => setTxForm({ ...txForm, occurred_on: e.target.value })}
                />
              </div>
              <div className="field">
                <label>Conto {txForm.type === 'transfer' ? 'di origine' : ''}</label>
                <select
                  value={txForm.account_id}
                  onChange={e => {
                    const account = accounts.find(a => a.id === e.target.value)
                    setTxForm({
                      ...txForm,
                      account_id: e.target.value,
                      currency: account?.currency === 'USD' ? 'USD' : 'EUR',
                    })
                  }}
                >
                  <option value="">Nessun conto</option>
                  {accounts.map(a => (
                    <option key={a.id} value={a.id}>
                      {a.name} · {a.currency}
                    </option>
                  ))}
                </select>
              </div>
              {!txForm.account_id && (
                <div className="field">
                  <label>Valuta del movimento</label>
                  <select
                    value={txForm.currency}
                    onChange={e => setTxForm({ ...txForm, currency: e.target.value as Currency })}
                  >
                    <option value="EUR">EUR · Euro</option>
                    <option value="USD">USD · Dollaro USA</option>
                  </select>
                </div>
              )}
              {txForm.type === 'transfer' && (
                <div className="field">
                  <label>Conto di destinazione</label>
                  <select
                    value={txForm.to_account_id}
                    onChange={e => setTxForm({ ...txForm, to_account_id: e.target.value })}
                  >
                    <option value="">Seleziona conto</option>
                    {accounts
                      .filter(a => a.id !== txForm.account_id)
                      .map(a => (
                        <option key={a.id} value={a.id}>
                          {a.name}
                        </option>
                      ))}
                  </select>
                </div>
              )}
              <div className="field">
                <label>Categoria</label>
                <select value={txForm.category} onChange={e => setTxForm({ ...txForm, category: e.target.value })}>
                  <option value="">Senza categoria</option>
                  {txForm.category === '__legacy__' && (
                    <option value="__legacy__">Valore storico: {txForm.categoryLegacy}</option>
                  )}
                  {categories
                    .filter(c => c.kind === 'both' || c.kind === txForm.type)
                    .map(c => (
                      <option key={c.id} value={c.id}>
                        {c.name}
                      </option>
                    ))}
                </select>
              </div>
              <div className="field span-2">
                <label>Note</label>
                <textarea
                  rows={2}
                  value={txForm.notes}
                  onChange={e => setTxForm({ ...txForm, notes: e.target.value })}
                  placeholder="Note facoltative"
                />
              </div>
              <div className="field span-2">
                <label htmlFor="tx-receipt">Scontrino (foto, facoltativa)</label>
                <div className="receipt-field">
                  {hasSavedReceipt ? (
                    <>
                      <span className="receipt-status">
                        <ReceiptText size={15} /> Scontrino allegato
                      </span>
                      <button
                        type="button"
                        className="secondary"
                        onClick={() => editingReceiptPath && openReceipt(editingReceiptPath, txForm.description)}
                      >
                        Vedi
                      </button>
                      <button type="button" className="secondary" onClick={() => setReceiptRemoved(true)}>
                        Rimuovi
                      </button>
                    </>
                  ) : (
                    <>
                      <label className="file-button receipt-pick" htmlFor="tx-receipt">
                        <Camera size={15} /> {receiptFile ? 'Cambia foto' : 'Scatta o scegli foto'}
                      </label>
                      {receiptFile && <span className="receipt-status">{receiptFile.name}</span>}
                      {(receiptFile || receiptRemoved) && (
                        <button
                          type="button"
                          className="text-button"
                          onClick={() => {
                            setReceiptFile(null)
                            setReceiptRemoved(false)
                          }}
                        >
                          {receiptFile ? 'Togli foto' : 'Ripristina scontrino'}
                        </button>
                      )}
                    </>
                  )}
                  <input
                    id="tx-receipt"
                    className="sr-only"
                    type="file"
                    accept="image/*"
                    onChange={e => {
                      const file = e.target.files?.[0] ?? null
                      e.target.value = ''
                      if (file) setReceiptFile(file)
                    }}
                  />
                </div>
              </div>
              <div className="field span-2 form-actions">
                <button className="primary" disabled={busy}>
                  {busy ? 'Salvataggio…' : editingTx ? 'Salva modifiche' : 'Salva movimento'}
                </button>
                <button
                  type="button"
                  className="secondary"
                  onClick={() => {
                    setEditingTx(null)
                    setShowTxForm(false)
                    setTxForm(emptyTx())
                  }}
                >
                  Annulla
                </button>
              </div>
            </form>
          </div>
        )}
      </section>
    </>
  )
}
