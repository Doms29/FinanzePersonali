import type { Tab } from './types'
import { AccentColorPicker } from './components/AccentColorPicker'
import { AccountsPage } from './pages/AccountsPage'
import { BudgetsPage } from './pages/BudgetsPage'
import { CalendarPage } from './pages/CalendarPage'
import { CategoriesPage } from './pages/CategoriesPage'
import { CheckCircle2, Eye, EyeOff, Plus, RefreshCw, Settings, Wallet, X } from 'lucide-react'
import { EntryWizard } from './components/EntryWizard'
import { FinanceContext, useFinance } from './state/FinanceContext'
import { GoalsPage } from './pages/GoalsPage'
import { ImportPage } from './pages/ImportPage'
import { InstallCard } from './InstallCard'
import { OverviewPage } from './pages/OverviewPage'
import { PeoplePage } from './pages/PeoplePage'
import { RecurringPage } from './pages/RecurringPage'
import { ReportsPage } from './pages/ReportsPage'
import { SettingsPage } from './pages/SettingsPage'
import { TransactionsPage } from './pages/TransactionsPage'
import { isConfigured } from './lib/supabase'
import { SECTIONS, useFinanceApp } from './state/useFinanceApp'

export default function App() {
  const app = useFinanceApp()
  return (
    <FinanceContext.Provider value={app}>
      <AppRoot />
    </FinanceContext.Provider>
  )
}

function AppRoot() {
  const {
    session,
    authReady,
    email,
    setEmail,
    password,
    setPassword,
    authMode,
    setAuthMode,
    authMessage,
    setAuthMessage,
    resetPasswordMode,
    tab,
    setTab,
    accentColor,
    setAccentColor,
    showAccentPicker,
    setShowAccentPicker,
    loading,
    amountsHidden,
    hideAmounts,
    entry,
    setEntry,
    newEntry,
    busy,
    error,
    notice,
    setNotice,
    deletedTx,
    undoDeleteTransaction,
    dismissDeletedTx,
    receiptView,
    setReceiptView,
    setError,
    goalSaving,
    setGoalSaving,
    goalSavingAmount,
    setGoalSavingAmount,
    goalSavingError,
    setGoalSavingError,
    goalSavingInput,
    goalSavingDialog,
    bioLabel,
    BioIcon,
    passkeySupported,
    loadAll,
    login,
    resetPassword,
    saveNewPassword,
    loginWithPasskey,
    saveGoalSaving,
  } = useFinance()
  if (!isConfigured)
    return (
      <main className="setup">
        <div className="setup-card">
          <div className="logo">
            <Wallet />
          </div>
          <p className="eyebrow">FINANZE PERSONALI · CLOUD</p>
          <h1>
            Configurazione
            <br />
            necessaria.
          </h1>
          <p>
            Imposta le variabili VITE_SUPABASE_URL e VITE_SUPABASE_ANON_KEY nell'ambiente Vercel. Non usare mai la
            service role key nel frontend.
          </p>
        </div>
      </main>
    )
  if (!authReady)
    return (
      <main className="setup">
        <div className="setup-card">Caricamento sessione…</div>
      </main>
    )
  if (resetPasswordMode)
    return (
      <main className="setup">
        <form className="setup-card" onSubmit={saveNewPassword}>
          <div className="logo">
            <Wallet />
          </div>
          <p className="eyebrow">FINANZE PERSONALI · CLOUD</p>
          <h1>Nuova password.</h1>
          <p>Inserisci la nuova password per il tuo account.</p>
          <label>Nuova password</label>
          <input
            type="password"
            required
            minLength={8}
            autoComplete="new-password"
            value={password}
            onChange={e => setPassword(e.target.value)}
            placeholder="Almeno 8 caratteri"
          />
          <button className="primary full" disabled={busy}>
            {busy ? 'Salvataggio…' : 'Salva nuova password'}
          </button>
          {error && <p className="error">{error}</p>}
        </form>
      </main>
    )
  if (!session)
    return (
      <main className="setup">
        <form className="setup-card" onSubmit={login}>
          <div className="logo">
            <Wallet />
          </div>
          <p className="eyebrow">FINANZE PERSONALI · CLOUD</p>
          <h1>
            {authMode === 'login' ? (
              <>
                Bentornato
                <br />
                nel tuo spazio.
              </>
            ) : (
              <>
                Crea il tuo
                <br />
                account.
              </>
            )}
          </h1>
          <p>
            {authMode === 'login'
              ? 'Accedi con la tua email e la tua password.'
              : 'Registrati con email e password. Ti chiederemo di confermare il tuo indirizzo email.'}
          </p>
          <div className="auth-switch">
            <button
              type="button"
              className={authMode === 'login' ? 'active' : ''}
              onClick={() => {
                setAuthMode('login')
                setError('')
                setAuthMessage('')
              }}
            >
              Accedi
            </button>
            <button
              type="button"
              className={authMode === 'signup' ? 'active' : ''}
              onClick={() => {
                setAuthMode('signup')
                setError('')
                setAuthMessage('')
              }}
            >
              Crea account
            </button>
          </div>
          <label>Email</label>
          <input
            type="email"
            required
            autoComplete="email"
            value={email}
            onChange={e => setEmail(e.target.value)}
            placeholder="nome@email.com"
          />
          <label>Password</label>
          <input
            type="password"
            required
            minLength={8}
            autoComplete={authMode === 'login' ? 'current-password' : 'new-password'}
            value={password}
            onChange={e => setPassword(e.target.value)}
            placeholder="Almeno 8 caratteri"
          />
          {authMode === 'login' && (
            <button type="button" className="auth-link" onClick={() => void resetPassword()} disabled={busy}>
              Password dimenticata?
            </button>
          )}
          <button className="primary full" disabled={busy}>
            {busy
              ? authMode === 'login'
                ? 'Accesso…'
                : 'Creazione account…'
              : authMode === 'login'
                ? 'Accedi'
                : 'Crea account'}
          </button>
          {authMode === 'login' && passkeySupported && (
            <>
              <div className="auth-divider">
                <span>oppure</span>
              </div>
              <button
                type="button"
                className="secondary full passkey-login"
                onClick={() => void loginWithPasskey()}
                disabled={busy}
              >
                <BioIcon size={18} /> Accedi con {bioLabel}
              </button>
            </>
          )}
          {authMessage && <p className="success">{authMessage}</p>}
          {error && <p className="error">{error}</p>}
          <p className="muted auth-footnote">
            La password viene gestita in modo sicuro da Supabase. Non viene salvata in chiaro.
          </p>
          <InstallCard />
        </form>
      </main>
    )

  const section = SECTIONS.find(item => item.id === tab || item.tabs.some(([id]) => id === tab))
  const tabs = section?.tabs ?? []
  const open = (id: Tab) => {
    setTab(id)
    setError('')
    setNotice('')
  }

  return (
    <main className="app">
      <header className="app-header">
        <div className="brand">
          <div className="logo small">
            <Wallet />
          </div>
          <div>
            <b>Finanze Personali</b>
            <span>Il tuo quadro finanziario</span>
          </div>
        </div>
        <nav className="main-nav" aria-label="Pagine">
          {SECTIONS.slice(0, 2).map(item => (
            <NavButton key={item.id} {...item} current={section} onOpen={open} />
          ))}
          <button className="nav-plus" onClick={() => newEntry()} aria-label="Registra un movimento">
            <Plus size={24} />
            <span>Nuovo</span>
          </button>
          {SECTIONS.slice(2).map(item => (
            <NavButton key={item.id} {...item} current={section} onOpen={open} />
          ))}
        </nav>
        <div className="header-actions">
          <button className="icon-btn" onClick={() => hideAmounts(!amountsHidden)} aria-label={amountsHidden ? 'Mostra gli importi' : 'Nascondi gli importi'}>
            {amountsHidden ? <EyeOff size={17} /> : <Eye size={17} />}
          </button>
          <button className="icon-btn" onClick={() => void loadAll()} disabled={loading} title="Aggiorna" aria-label="Aggiorna dati">
            <RefreshCw size={17} className={loading ? 'spin' : ''} />
          </button>
          <button className={`icon-btn ${tab === 'settings' ? 'active' : ''}`} onClick={() => open('settings')} title="Impostazioni" aria-label="Impostazioni">
            <Settings size={17} />
          </button>
        </div>
      </header>
      <InstallCard />
      {tabs.length > 0 && (
        <div className="segments sub-nav" role="group" aria-label={section?.label}>
          {tabs.map(([id, label]) => (
            <button key={id} aria-pressed={tab === id} onClick={() => open(id)}>
              {label}
            </button>
          ))}
        </div>
      )}
      {error && (
        <div className="error-banner" role="alert">
          {error}
        </div>
      )}
      {notice && (
        <div className="notice-banner">
          <CheckCircle2 size={16} />
          {notice}
          <button onClick={() => setNotice('')} aria-label="Chiudi">
            <X size={15} />
          </button>
        </div>
      )}

      {deletedTx && (
        <div className="undo-toast" role="status">
          <span>
            Movimento eliminato
            <small>{deletedTx.description}</small>
          </span>
          <button className="undo-action" onClick={undoDeleteTransaction}>
            Annulla
          </button>
          <button className="undo-close" onClick={dismissDeletedTx} aria-label="Chiudi">
            <X size={15} />
          </button>
        </div>
      )}

      {receiptView && (
        <div className="dialog-backdrop" onClick={() => setReceiptView(null)}>
          <section
            className="dialog-card receipt-dialog"
            role="dialog"
            aria-modal="true"
            aria-labelledby="receipt-title"
            onClick={e => e.stopPropagation()}
          >
            <div className="panel-head">
              <div>
                <p className="eyebrow">SCONTRINO</p>
                <h2 id="receipt-title">{receiptView.title}</h2>
              </div>
              <button className="icon-btn" onClick={() => setReceiptView(null)} aria-label="Chiudi" autoFocus>
                <X size={16} />
              </button>
            </div>
            <a href={receiptView.url} target="_blank" rel="noreferrer">
              <img src={receiptView.url} alt={`Scontrino: ${receiptView.title}`} />
            </a>
          </section>
        </div>
      )}

      {tab === 'overview' && <OverviewPage />}
      {tab === 'transactions' && <TransactionsPage />}
      {tab === 'accounts' && <AccountsPage />}
      {tab === 'recurring' && <RecurringPage />}
      {tab === 'budgets' && <BudgetsPage />}
      {tab === 'goals' && <GoalsPage />}
      {tab === 'people' && <PeoplePage />}
      {tab === 'calendar' && <CalendarPage />}
      {tab === 'reports' && <ReportsPage />}
      {tab === 'categories' && <CategoriesPage />}
      {tab === 'import' && <ImportPage />}
      {tab === 'settings' && <SettingsPage />}
      {goalSaving && (
        <div className="dialog-backdrop">
          <section
            ref={goalSavingDialog}
            className="dialog-card"
            role="dialog"
            aria-modal="true"
            aria-labelledby="goal-saving-title"
          >
            <div className="panel-head">
              <div>
                <p className="eyebrow">OBIETTIVO</p>
                <h2 id="goal-saving-title">Aggiungi una quota</h2>
              </div>
              <button
                type="button"
                className="icon-btn"
                aria-label="Chiudi finestra aggiunta quota"
                onClick={() => {
                  if (!busy) {
                    setGoalSaving(null)
                    setGoalSavingError('')
                  }
                }}
              >
                <X size={17} />
              </button>
            </div>
            <p className="muted">
              Segna quanto hai messo da parte per “{goalSaving.name}”. Non sposta soldi dai conti e non cambia il saldo.
            </p>
            <form className="stack-form" onSubmit={saveGoalSaving}>
              <label htmlFor="goal-saving-amount">Importo ({goalSaving.currency ?? 'EUR'})</label>
              <input
                id="goal-saving-amount"
                ref={goalSavingInput}
                type="text"
                inputMode="decimal"
                autoComplete="off"
                placeholder="Es. 25,00"
                value={goalSavingAmount}
                onChange={event => setGoalSavingAmount(event.target.value)}
                aria-describedby={goalSavingError ? 'goal-saving-error' : undefined}
              />
              {goalSavingError && (
                <p id="goal-saving-error" className="error" role="alert">
                  {goalSavingError}
                </p>
              )}
              <div className="form-actions">
                <button
                  type="button"
                  className="secondary"
                  disabled={busy}
                  onClick={() => {
                    setGoalSaving(null)
                    setGoalSavingError('')
                  }}
                >
                  Annulla
                </button>
                <button type="submit" className="primary" disabled={busy}>
                  {busy ? 'Salvataggio…' : 'Aggiungi quota'}
                </button>
              </div>
            </form>
          </section>
        </div>
      )}
      {entry && <EntryWizard start={entry} onClose={() => setEntry(null)} />}
      {showAccentPicker && (
        <AccentColorPicker value={accentColor} onClose={() => setShowAccentPicker(false)} onApply={setAccentColor} />
      )}
      <footer>Finanze Personali Cloud · I tuoi dati sono privati e accessibili solo dal tuo account.</footer>
    </main>
  )
}

function NavButton({ id, label, Icon, current, onOpen }: (typeof SECTIONS)[number] & { current?: (typeof SECTIONS)[number]; onOpen: (id: Tab) => void }) {
  const active = current?.id === id
  return (
    <button className={active ? 'active' : ''} aria-current={active ? 'page' : undefined} onClick={() => onOpen(id)}>
      <Icon size={20} />
      <span>{label}</span>
    </button>
  )
}
