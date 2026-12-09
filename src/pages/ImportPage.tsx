import type { ImportPreview } from '../lib/sqliteImport'
import { CheckCircle2, FileUp } from 'lucide-react'
import { StatementImport } from '../StatementImport'
import { dateLabel, euro } from '../lib/format'
import { useFinance } from '../state/FinanceContext'

export function ImportPage() {
  const {
    session,
    accounts,
    transactions,
    categories,
    setNotice,
    importPreview,
    importResult,
    importFileName,
    importBusy,
    loadAll,
    inspectFile,
    runImport,
  } = useFinance()
  return (
    <>
      <section className="page-section">
        <div className="page-heading">
          <div>
            <p className="eyebrow">IMPORTAZIONE</p>
            <h1>Importa dati</h1>
            <p className="muted">
              Movimenti dall’estratto conto della banca, oppure tutti i dati dal vecchio programma desktop.
            </p>
          </div>
        </div>
        <StatementImport
          key={accounts.map(a => a.id).join()}
          userId={session!.user.id}
          accounts={accounts}
          categories={categories}
          transactions={transactions}
          onImported={async message => {
            setNotice(message)
            await loadAll()
          }}
        />
        <h2 className="import-subtitle">Database del programma desktop</h2>
        <div className="import-layout">
          <div className="panel import-drop">
            <div className="import-icon">
              <FileUp size={26} />
            </div>
            <h2>Seleziona il database SQLite</h2>
            <p>
              File supportati: .db, .sqlite, .sqlite3. Il file viene letto localmente nel browser e non viene caricato
              su GitHub.
            </p>
            <label className="file-button">
              Scegli file
              <input type="file" accept=".db,.sqlite,.sqlite3,application/octet-stream" onChange={inspectFile} hidden />
            </label>
            {importBusy && <p className="muted">Analisi o importazione in corso…</p>}
            {importFileName && <p className="file-name">{importFileName}</p>}
          </div>
          {importPreview && (
            <div className="panel import-summary">
              <div className="panel-head">
                <div>
                  <p className="eyebrow">ANTEPRIMA LOCALE</p>
                  <h2>Dati riconosciuti</h2>
                </div>
                <span className="safe-pill">
                  <CheckCircle2 size={14} /> Pronto
                </span>
              </div>
              <div className="import-counts">
                {Object.entries(importPreview.counts).map(([k, v]) => (
                  <div key={k}>
                    <strong>{v}</strong>
                    <span>
                      {
                        { accounts: 'Conti', transactions: 'Movimenti', recurring: 'Ricorrenze', goals: 'Obiettivi' }[
                          k as keyof ImportPreview['counts']
                        ]
                      }
                    </span>
                  </div>
                ))}
              </div>
              <div className="summary-detail">
                <div>
                  <span>Conti</span>
                  <b>{importPreview.accountNames.join(', ') || 'Nessuno'}</b>
                </div>
                <div>
                  <span>Categorie</span>
                  <b>{importPreview.categories.join(', ') || 'Nessuna'}</b>
                </div>
                <div>
                  <span>Periodo movimenti</span>
                  <b>
                    {importPreview.dateRange.from
                      ? dateLabel(importPreview.dateRange.from) + ' – ' + dateLabel(importPreview.dateRange.to!)
                      : 'Nessuno'}
                  </b>
                </div>
                <div>
                  <span>Entrate riconosciute</span>
                  <b>{euro(importPreview.totalIncome)}</b>
                </div>
                <div>
                  <span>Uscite riconosciute</span>
                  <b>{euro(importPreview.totalExpense)}</b>
                </div>
                <div>
                  <span>Giroconti</span>
                  <b>{importPreview.transferCount}</b>
                </div>
              </div>
              <p className="fingerprint">SHA-256: {importPreview.fingerprint}</p>
              <button className="primary full-width" onClick={() => void runImport()} disabled={importBusy}>
                Importa nel mio account
              </button>
            </div>
          )}
          {importResult && (
            <div className="panel import-summary">
              <div className="panel-head">
                <h2>
                  <CheckCircle2 className="green" /> Importazione completata
                </h2>
              </div>
              <div className="import-counts">
                <div>
                  <strong>{importResult.accounts}</strong>
                  <span>Conti nuovi</span>
                </div>
                <div>
                  <strong>{importResult.transactions}</strong>
                  <span>Movimenti nuovi</span>
                </div>
                <div>
                  <strong>{importResult.recurring}</strong>
                  <span>Ricorrenze nuove</span>
                </div>
                <div>
                  <strong>{importResult.goals}</strong>
                  <span>Obiettivi nuovi</span>
                </div>
                <div>
                  <strong>{importResult.skipped}</strong>
                  <span>Già importati / riutilizzati</span>
                </div>
              </div>
              <p className="muted">
                L'importazione è associata al tuo account. Se ripeti lo stesso caricamento, gli elementi già mappati
                vengono saltati.
              </p>
            </div>
          )}
        </div>
        <div className="notice-card">
          <b>Come funziona la migrazione</b>
          <p>
            Il database viene analizzato nel browser tramite SQLite/WASM. Soltanto i record riconosciuti vengono inviati
            alla funzione SQL autenticata; l'importazione conserva gli ID originali in una mappa, rimonta i collegamenti
            ai conti e alle ricorrenze e può essere ripetuta senza duplicare i record. Il database originale sul
            computer non viene modificato.
          </p>
        </div>
      </section>
    </>
  )
}
