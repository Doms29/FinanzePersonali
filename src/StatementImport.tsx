import { useMemo, useState } from 'react'
import type { ChangeEvent } from 'react'
import { CheckCircle2, FileSpreadsheet } from 'lucide-react'
import { supabase } from './lib/supabase'
import { errorMessage } from './lib/errorMessage'
import { formatCurrency } from './lib/currency'
import type { Currency } from './lib/currency'
import { SKIP_LABELS, defaultSourceLabel, findRecorded, parseRevolutStatement, suggestCategory } from './lib/revolutImport'
import type { ImportCandidate, ParsedStatement, RecordedTx, SkipReason } from './lib/revolutImport'

type Account = { id: string; name: string; currency: string }
type Category = { id: string; name: string; kind: string }
type ExistingTx = RecordedTx & { description: string; category_id: string | null; category: string | null; occurred_on: string; external_id?: string | null }
type Row = ImportCandidate & { include: boolean; duplicate: boolean; maybe: boolean; categoryId: string }

const LABELS_KEY = 'finanze-personali-source-labels'
const readLabels = (): Record<string, string> => { try { return JSON.parse(localStorage.getItem(LABELS_KEY) ?? '{}') } catch { return {} } }
const dateIt = (s: string) => new Date(`${s}T12:00:00`).toLocaleDateString('it-IT')

/** Importazione dell'estratto conto Revolut: anteprima modificabile, poi inserimento senza doppioni. */
export function StatementImport({ userId, accounts, categories, transactions, onImported }: {
  userId: string
  accounts: Account[]
  categories: Category[]
  transactions: ExistingTx[]
  onImported: (message: string) => Promise<void>
}) {
  const [accountId, setAccountId] = useState(() => accounts.find(a => /revolut/i.test(a.name))?.id ?? accounts[0]?.id ?? '')
  const [fileName, setFileName] = useState('')
  const [fileText, setFileText] = useState('')
  const [parsed, setParsed] = useState<ParsedStatement | null>(null)
  const [rows, setRows] = useState<Row[]>([])
  const [labels, setLabels] = useState<Record<string, string>>(readLabels)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const account = accounts.find(a => a.id === accountId)
  const currency: Currency = account?.currency === 'USD' ? 'USD' : 'EUR'
  const existingIds = useMemo(() => new Set(transactions.map(t => t.external_id).filter(Boolean) as string[]), [transactions])

  async function analyse(text: string, cur: Currency, targetId = accountId) {
    setError(''); setParsed(null); setRows([])
    if (!text) return
    try {
      const result = await parseRevolutStatement(text, cur)
      setParsed(result)
      const recorded = findRecorded(result.candidates.filter(c => !existingIds.has(c.externalId)), transactions, targetId)
      setRows(result.candidates.map(c => {
        const duplicate = existingIds.has(c.externalId)
        const maybe = recorded.has(c.externalId)
        const suggestion = c.isFee ? null : suggestCategory(c.description, transactions)
        const categoryId = suggestion?.category_id && categories.some(k => k.id === suggestion.category_id && (k.kind === c.type || k.kind === 'both')) ? suggestion.category_id : ''
        return { ...c, duplicate, maybe, include: !duplicate && !maybe, categoryId }
      }))
    } catch (e) { setError(errorMessage(e)) }
  }

  async function chooseFile(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0]
    event.target.value = ''
    if (!file) return
    if (file.size > 5 * 1024 * 1024) { setError('Il file è troppo grande (massimo 5 MB).'); return }
    const text = await file.text()
    setFileName(file.name); setFileText(text)
    await analyse(text, currency)
  }

  async function changeAccount(id: string) {
    setAccountId(id)
    const next = accounts.find(a => a.id === id)
    if (fileText) await analyse(fileText, next?.currency === 'USD' ? 'USD' : 'EUR', id)
  }

  const label = (product: string) => (labels[product] ?? defaultSourceLabel(product)).trim().slice(0, 80) || defaultSourceLabel(product)
  const selected = rows.filter(r => r.include && !r.duplicate)
  const total = (type: 'income' | 'expense') => selected.filter(r => r.type === type).reduce((s, r) => s + r.amount, 0)
  const duplicates = rows.filter(r => r.duplicate).length
  const maybes = rows.filter(r => r.maybe).length
  const skippedEntries = parsed ? (Object.entries(parsed.skipped) as Array<[SkipReason, number]>).filter(([, n]) => n > 0) : []

  async function runImport() {
    if (!supabase || !account || selected.length === 0) return
    if (!window.confirm(`Importare ${selected.length} movimenti nel conto “${account.name}”? Potrai modificarli o eliminarli in seguito.`)) return
    setBusy(true); setError('')
    try {
      localStorage.setItem(LABELS_KEY, JSON.stringify(Object.fromEntries((parsed?.products ?? []).map(p => [p, label(p)]))))
      const payload = selected.map(r => {
        const category = categories.find(c => c.id === r.categoryId)
        return {
          user_id: userId, account_id: account.id, to_account_id: null, type: r.type, amount: r.amount, currency,
          description: r.description.slice(0, 500), occurred_on: r.date,
          category_id: category?.id ?? null, category: category?.name ?? null,
          external_id: r.externalId, source_label: label(r.product), notes: null,
        }
      })
      for (let i = 0; i < payload.length; i += 200) {
        const { error } = await supabase.from('transactions').upsert(payload.slice(i, i + 200), { onConflict: 'user_id,external_id', ignoreDuplicates: true })
        if (error) throw error
      }
      setParsed(null); setRows([]); setFileName(''); setFileText('')
      await onImported(`Importati ${payload.length} movimenti da ${fileName || 'estratto conto'}.`)
    } catch (e) { setError(errorMessage(e)) }
    finally { setBusy(false) }
  }

  const update = (externalId: string, patch: Partial<Row>) => setRows(list => list.map(r => r.externalId === externalId ? { ...r, ...patch } : r))

  return <div className="panel statement-import">
    <div className="panel-head"><div><p className="eyebrow">ESTRATTO CONTO</p><h2>Importa da Revolut</h2></div><FileSpreadsheet size={22} aria-hidden="true" /></div>
    <p className="muted">In Revolut: conto → … → Estratto conto → formato <b>Excel</b>, lingua <b>inglese</b>. Il file viene letto nel browser; sul server arrivano solo i movimenti che confermi.</p>
    {accounts.length === 0 ? <div className="empty small-empty">Crea prima un conto (es. “Revolut”) in cui importare i movimenti.</div> : <>
      <div className="form-grid statement-controls">
        <div className="field"><label htmlFor="statement-account">Conto di destinazione</label>
          <select id="statement-account" value={accountId} onChange={e => void changeAccount(e.target.value)}>{accounts.map(a => <option key={a.id} value={a.id}>{a.name} · {a.currency}</option>)}</select></div>
        <div className="field"><label>File CSV</label><label className="file-button">{fileName ? 'Cambia file' : 'Scegli file'}<input type="file" accept=".csv,text/csv" onChange={e => void chooseFile(e)} hidden /></label></div>
      </div>
      {fileName && <p className="file-name">{fileName}</p>}
    </>}
    {error && <p className="error" role="alert">{error}</p>}
    {parsed && <>
      <div className="statement-summary">
        <div><strong>{selected.length}</strong><span>da importare</span></div>
        <div><strong>{formatCurrency(total('income'), currency)}</strong><span>entrate</span></div>
        <div><strong>{formatCurrency(total('expense'), currency)}</strong><span>uscite</span></div>
        <div><strong>{parsed.period ? `${dateIt(parsed.period.from)} – ${dateIt(parsed.period.to)}` : '—'}</strong><span>periodo</span></div>
      </div>
      {(skippedEntries.length > 0 || duplicates > 0 || maybes > 0) && <ul className="statement-skipped">
        {duplicates > 0 && <li><b>{duplicates}</b> già importati in precedenza (saltati)</li>}
        {maybes > 0 && <li><b>{maybes}</b> forse già presenti, segnati a mano o dalle notifiche: selezionali solo se mancano davvero</li>}
        {skippedEntries.map(([reason, n]) => <li key={reason}><b>{n}</b> {SKIP_LABELS[reason]} (saltati)</li>)}
      </ul>}
      {parsed.products.length > 0 && <div className="statement-labels">
        <p className="muted">Nome della provenienza mostrato su ogni movimento. Se hai esportato un solo pocket, scrivi il suo nome (es. “Umazing”).</p>
        {parsed.products.map(p => <div className="field" key={p}><label htmlFor={`source-${p}`}>Revolut “{p}”</label>
          <input id={`source-${p}`} maxLength={80} value={labels[p] ?? defaultSourceLabel(p)} onChange={e => setLabels(l => ({ ...l, [p]: e.target.value }))} /></div>)}
      </div>}
      {rows.length === 0 ? <div className="empty small-empty">Nessun movimento da importare in questo file.</div> :
        <div className="statement-table-wrap"><table className="statement-table">
          <thead><tr><th scope="col"><span className="sr-only">Importa</span></th><th scope="col">Data</th><th scope="col">Descrizione</th><th scope="col">Categoria</th><th scope="col" className="num">Importo</th></tr></thead>
          <tbody>{rows.map(r => <tr key={r.externalId} className={r.duplicate ? 'is-duplicate' : !r.include ? 'is-excluded' : ''}>
            <td><input type="checkbox" checked={r.include && !r.duplicate} disabled={r.duplicate} onChange={e => update(r.externalId, { include: e.target.checked })} aria-label={`Importa ${r.description} del ${dateIt(r.date)}`} /></td>
            <td>{dateIt(r.date)}</td>
            <td><b>{r.description}</b><small>{label(r.product)}{r.duplicate ? ' · già importato' : r.maybe ? ' · forse già presente' : ''}</small></td>
            <td><select value={r.categoryId} disabled={r.duplicate} onChange={e => update(r.externalId, { categoryId: e.target.value })} aria-label={`Categoria di ${r.description}`}>
              <option value="">Senza categoria</option>
              {categories.filter(c => c.kind === r.type || c.kind === 'both').map(c => <option key={c.id} value={c.id}>{c.name}</option>)}
            </select></td>
            <td className={`num ${r.type === 'income' ? 'green' : 'red'}`}>{r.type === 'income' ? '+' : '−'}{formatCurrency(r.amount, currency)}</td>
          </tr>)}</tbody>
        </table></div>}
      <button className="primary full-width" disabled={busy || selected.length === 0} onClick={() => void runImport()}><CheckCircle2 size={16} /> {busy ? 'Importazione…' : `Importa ${selected.length} movimenti`}</button>
    </>}
  </div>
}
