import type { ThemeMode } from '../lib/look'
import { ArchiveRestore, Download, FileUp, LogOut, Palette, RefreshCw, ShieldCheck, Trash2, WalletCards } from 'lucide-react'
import { Segments } from '../components/EntryWizard'
import { dateLabel, euro, today } from '../lib/format'
import { trashDaysLeft } from '../lib/moneyTools'
import { formatPasskeyDate } from '../lib/passkeys'
import { useFinance } from '../state/FinanceContext'

export function SettingsPage() {
  const {
    session,
    bioLabel,
    BioIcon,
    passkeySupported,
    platformAuthenticator,
    passkeys,
    passkeysLoading,
    passkeyBusy,
    loadPasskeys,
    enablePasskey,
    removePasskey,
    look,
    setLook,
    amountsHidden,
    hideAmounts,
    displayCurrency,
    setDisplayCurrency,
    currencyRate,
    setShowAccentPicker,
    trash,
    restoreTransaction,
    busy,
    backupJson,
    logout,
    setTab,
  } = useFinance()
  return (
    <>
      <section className="page-section">
        <div className="page-heading">
          <div>
            <h1>Impostazioni</h1>
            <p className="muted">
              Account collegato: <b>{session!.user.email}</b>
            </p>
          </div>
        </div>
        <div className="two-column">
          <div className="panel stack-form">
            <h2>Aspetto</h2>
            <Segments<ThemeMode> options={[['dark', 'Scuro'], ['light', 'Chiaro'], ['system', 'Automatico']]} value={look.mode} onChange={mode => setLook({ ...look, mode })} label="Tema" />
            <label className="check-label">
              <input type="checkbox" checked={look.oled} disabled={look.mode === 'light'} onChange={e => setLook({ ...look, oled: e.target.checked })} /> Nero OLED: sfondo nero puro con il tema scuro
            </label>
            <label className="check-label">
              <input type="checkbox" checked={amountsHidden} onChange={e => hideAmounts(e.target.checked)} /> Nascondi gli importi
            </label>
            <label htmlFor="show-in">Valuta dei totali</label>
            <select id="show-in" value={displayCurrency} onChange={e => setDisplayCurrency(e.target.value === 'USD' ? 'USD' : 'EUR')}>
              <option value="EUR">Euro</option>
              <option value="USD">Dollari</option>
            </select>
            {currencyRate && <small className="muted">1 € = {currencyRate.eurToUsd.toFixed(4)} USD, cambio del {dateLabel(currencyRate.date)}</small>}
            <button className="secondary" onClick={() => setShowAccentPicker(true)}>
              <Palette size={16} /> Colore d’accento
            </button>
          </div>
          <div className="panel">
            <h2>Cestino</h2>
            {trash.length === 0 && <p className="muted">I movimenti eliminati restano qui per 30 giorni.</p>}
            {trash.slice(0, 50).map(({ id, payload: t, deleted_at }) => (
              <div className="compact-row" key={id}>
                <div className="grow">
                  <b>{t.description}</b>
                  <small>
                    {dateLabel(t.occurred_on)} · {euro(Number(t.amount), t.currency ?? 'EUR')} · ancora {trashDaysLeft(deleted_at.slice(0, 10), today())} giorni
                  </small>
                </div>
                <button className="secondary" disabled={busy} onClick={() => void restoreTransaction(id)}>
                  <ArchiveRestore size={15} /> Recupera
                </button>
              </div>
            ))}
            <h2 className="spaced">Dati e account</h2>
            <div className="stack-form">
              <button className="secondary" onClick={() => setTab('accounts')}><WalletCards size={16} /> Conti</button>
              <button className="secondary" onClick={() => setTab('import')}><FileUp size={16} /> Importa un estratto conto o il vecchio database</button>
              <button className="secondary" onClick={backupJson}><Download size={16} /> Scarica un backup</button>
              <button className="secondary" onClick={() => void logout()}><LogOut size={16} /> Esci dall’account</button>
            </div>
          </div>
        </div>
        <div className="two-column">
          <div className="panel">
            <div className="panel-head">
              <div>
                <p className="eyebrow">ACCESSO RAPIDO</p>
                <h2>Accesso biometrico</h2>
              </div>
              <span className="settings-icon">
                <BioIcon size={22} />
              </span>
            </div>
            <p className="muted">
              Accedi senza password usando {bioLabel}. Il riconoscimento avviene sul dispositivo: impronte e dati del
              volto non vengono mai inviati all’app o al server. Email e password restano sempre utilizzabili.
            </p>
            {!passkeySupported ? (
              <div className="notice-card">
                <b>Non disponibile</b>
                <p>
                  Questo browser non supporta l’accesso biometrico. Su iPhone usa Safari, su Android Chrome, aggiornati
                  all’ultima versione.
                </p>
              </div>
            ) : (
              <>
                {platformAuthenticator === false && (
                  <div className="notice-card">
                    <b>Nessun sensore rilevato</b>
                    <p>
                      Questo dispositivo non sembra avere Face ID, impronta o Windows Hello attivi. Puoi comunque
                      provare: il browser potrebbe proporti di usare il telefono o una chiave di sicurezza.
                    </p>
                  </div>
                )}
                <button className="primary full-width" onClick={() => void enablePasskey()} disabled={passkeyBusy}>
                  <BioIcon size={17} /> {passkeyBusy ? 'Attivazione…' : `Attiva ${bioLabel} su questo dispositivo`}
                </button>
              </>
            )}
          </div>
          <div className="panel">
            <div className="panel-head">
              <div>
                <p className="eyebrow">DISPOSITIVI</p>
                <h2>Dispositivi abilitati ({passkeys.length})</h2>
              </div>
              <button
                className="icon-btn"
                onClick={() => void loadPasskeys()}
                disabled={passkeysLoading}
                title="Aggiorna elenco"
                aria-label="Aggiorna elenco dispositivi"
              >
                <RefreshCw size={15} />
              </button>
            </div>
            {passkeysLoading && passkeys.length === 0 ? (
              <div className="empty small-empty">Caricamento…</div>
            ) : passkeys.length === 0 ? (
              <div className="empty small-empty">
                Nessun dispositivo abilitato. Attiva l’accesso biometrico su questo dispositivo per iniziare.
              </div>
            ) : (
              passkeys.map(p => (
                <div className="management-row" key={p.id}>
                  <div className="account-icon">
                    <ShieldCheck size={18} />
                  </div>
                  <div className="grow">
                    <b>{p.friendly_name || 'Passkey'}</b>
                    <small>Attivato il {formatPasskeyDate(p.created_at)}</small>
                    <small>Ultimo accesso: {formatPasskeyDate(p.last_used_at)}</small>
                  </div>
                  <button
                    className="icon-btn danger-btn"
                    onClick={() => void removePasskey(p)}
                    disabled={passkeyBusy}
                    aria-label={`Rimuovi dispositivo ${p.friendly_name || 'passkey'}`}
                  >
                    <Trash2 size={15} />
                  </button>
                </div>
              ))
            )}
          </div>
        </div>
      </section>
    </>
  )
}
