import { RefreshCw, ShieldCheck, Trash2 } from 'lucide-react'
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
  } = useFinance()
  return (
    <>
      <section className="page-section">
        <div className="page-heading">
          <div>
            <p className="eyebrow">ACCOUNT E SICUREZZA</p>
            <h1>Impostazioni</h1>
            <p className="muted">
              Account collegato: <b>{session!.user.email}</b>
            </p>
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
