import initSqlJs from 'sql.js'
import type { Database } from 'sql.js'
import wasmUrl from 'sql.js/dist/sql-wasm.wasm?url'
import { supabase } from './supabase'

export type LegacyPayload = {
  source_name: string
  sha256: string
  accounts: Array<{id:number;name:string;opening:number;notes:string}>
  transactions: Array<{id:number;tx_date:string;kind:string;amount:number;category:string;description:string;account_id:number|null;to_account_id:number|null;recurring_id:number|null;created_at:string|null}>
  recurring: Array<{id:number;active:boolean;kind:string;amount:number;category:string;description:string;account_id:number|null;day:number;start_month:string;end_month:string;last_generated:string}>
  goals: Array<{id:number;name:string;target:number;saved:number;deadline:string;notes:string}>
}
export type ImportPreview = {
  payload: LegacyPayload
  counts: {accounts:number;transactions:number;recurring:number;goals:number}
  accountNames: string[]
  categories: string[]
  totalIncome: number
  totalExpense: number
  transferCount: number
  dateRange: {from:string|null;to:string|null}
  fingerprint: string
}
const TABLES = ['accounts','transactions','recurring','goals'] as const
const asNum = (v: unknown, fallback=0) => {
  const n = Number(v)
  return Number.isFinite(n) ? n : fallback
}
const asText = (v: unknown, fallback='') => v == null ? fallback : String(v)
const asNullableId = (v: unknown) => v == null || v === '' ? null : asNum(v)
function rows(db: Database, table: string): Array<Record<string, unknown>> {
  const result = db.exec(`SELECT * FROM "${table}"`)
  if (!result.length) return []
  const { columns, values } = result[0]
  return values.map(row => Object.fromEntries(columns.map((c, i) => [c, row[i]])))
}
function requiredColumns(db: Database, table: string, required: string[]) {
  const result = db.exec(`PRAGMA table_info("${table}")`)
  const present = new Set((result[0]?.values ?? []).map(r => String(r[1])))
  const missing = required.filter(c => !present.has(c))
  if (missing.length) throw new Error(`La tabella "${table}" non contiene le colonne richieste: ${missing.join(', ')}`)
}
function kindOf(value: unknown): 'income'|'expense'|'transfer' {
  const k = asText(value).trim().toLocaleLowerCase('it-IT')
  if (['entrata','income','incasso'].includes(k)) return 'income'
  if (['uscita','expense','spesa','pagamento'].includes(k)) return 'expense'
  if (['giroconto','trasferimento','transfer'].includes(k)) return 'transfer'
  throw new Error(`Tipo di movimento non riconosciuto: "${asText(value)}". Non verrà importato per evitare alterazioni.`)
}
function validMonth(value: string) {
  return /^\d{4}-(0[1-9]|1[0-2])$/.test(value)
}
export async function inspectSQLiteFile(file: File): Promise<ImportPreview> {
  const bytes = new Uint8Array(await file.arrayBuffer())
  const digest = await crypto.subtle.digest('SHA-256', bytes)
  const fingerprint = [...new Uint8Array(digest)].map(x => x.toString(16).padStart(2,'0')).join('')
  const SQL = await initSqlJs({ locateFile: () => wasmUrl })
  const db = new SQL.Database(bytes)
  try {
    const integrity=db.exec('PRAGMA integrity_check')[0]?.values?.[0]?.[0]
    if(integrity!=='ok')throw new Error('Il database SQLite non supera il controllo di integrità: '+String(integrity??'nessun risultato'))
    const tableResult = db.exec("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'")
    const present = new Set((tableResult[0]?.values ?? []).map(r => String(r[0])))
    const missingTables = TABLES.filter(t => !present.has(t))
    if (missingTables.length) throw new Error(`Database non riconosciuto. Tabelle mancanti: ${missingTables.join(', ')}`)
    requiredColumns(db,'accounts',['id','name','opening'])
    requiredColumns(db,'transactions',['id','tx_date','kind','amount','category','account_id','to_account_id','recurring_id'])
    requiredColumns(db,'recurring',['id','active','kind','amount','category','account_id','day','start_month','end_month','last_generated'])
    requiredColumns(db,'goals',['id','name','target','saved','deadline','notes'])
    const fkViolations=db.exec('PRAGMA foreign_key_check')
    if(fkViolations.length && fkViolations[0].values.length) {
      const first=fkViolations[0].values[0]
      throw new Error(`Il database contiene un collegamento non valido nella tabella ${String(first[0])}, riga ${String(first[1])}. Correggi il database desktop prima dell'importazione.`)
    }

    const accountRows = rows(db,'accounts')
    const transactionRows = rows(db,'transactions')
    const recurringRows = rows(db,'recurring')
    const goalRows = rows(db,'goals')
    const accountIds = new Set(accountRows.map(r => String(r.id)))
    const recurringIds = new Set(recurringRows.map(r => String(r.id)))
    for (const r of transactionRows) {
      const kind = kindOf(r.kind)
      if (r.account_id != null && !accountIds.has(String(r.account_id))) throw new Error(`Il movimento ${r.id} fa riferimento a un conto inesistente (${r.account_id}).`)
      if (r.to_account_id != null && !accountIds.has(String(r.to_account_id))) throw new Error(`Il trasferimento ${r.id} fa riferimento a un conto di destinazione inesistente.`)
      if (r.recurring_id != null && !recurringIds.has(String(r.recurring_id))) throw new Error(`Il movimento ${r.id} fa riferimento a una regola ricorrente inesistente (${r.recurring_id}).`)
      if (kind === 'transfer' && (r.account_id == null || r.to_account_id == null || String(r.account_id) === String(r.to_account_id))) {
        throw new Error(`Il giroconto ${r.id} non ha due conti distinti: correggi il database desktop prima dell'importazione.`)
      }
    }
    for (const r of recurringRows) {
      if (r.account_id != null && !accountIds.has(String(r.account_id))) throw new Error(`La ricorrenza ${r.id} fa riferimento a un conto inesistente.`)
      if (!validMonth(asText(r.start_month))) throw new Error(`La ricorrenza ${r.id} contiene un mese iniziale non valido.`)
      if (asNum(r.amount)<=0) throw new Error(`Importo non valido nella ricorrenza ${r.id}.`)
      if (asNum(r.day,1)<1 || asNum(r.day,1)>31) throw new Error(`Giorno del mese non valido nella ricorrenza ${r.id}.`)
      if (kindOf(r.kind) === 'transfer') throw new Error(`La ricorrenza ${r.id} è un giroconto, ma il database desktop non contiene un conto di destinazione per le regole ricorrenti. Modificala nel desktop oppure escludila prima dell'importazione.`)
      if (asText(r.end_month) && !validMonth(asText(r.end_month))) throw new Error(`La ricorrenza ${r.id} contiene un mese finale non valido.`)
      if (asText(r.end_month) && asText(r.end_month)<asText(r.start_month)) throw new Error(`La ricorrenza ${r.id} termina prima del mese iniziale.`)
      if (asText(r.last_generated) && !validMonth(asText(r.last_generated))) throw new Error(`La ricorrenza ${r.id} contiene un ultimo mese generato non valido.`)
    }
    const dates = transactionRows.map(r=>asText(r.tx_date)).filter(x=>/^\d{4}-\d{2}-\d{2}$/.test(x)).sort()
    const categories = [...new Set([...transactionRows,...recurringRows].map(r=>asText(r.category).trim()).filter(Boolean))].sort((a,b)=>a.localeCompare(b,'it'))
    const payload: LegacyPayload = {
      source_name: file.name,
      sha256: fingerprint,
      accounts: accountRows.map(r=>({id:asNum(r.id),name:asText(r.name),opening:asNum(r.opening),notes:asText(r.notes)})),
      transactions: transactionRows.map(r=>({id:asNum(r.id),tx_date:asText(r.tx_date),kind:asText(r.kind),amount:asNum(r.amount),category:asText(r.category,'Altro'),description:asText(r.description),account_id:asNullableId(r.account_id),to_account_id:asNullableId(r.to_account_id),recurring_id:asNullableId(r.recurring_id),created_at:r.created_at == null ? null : asText(r.created_at)})),
      recurring: recurringRows.map(r=>({id:asNum(r.id),active:Boolean(asNum(r.active)),kind:asText(r.kind),amount:asNum(r.amount),category:asText(r.category,'Altro'),description:asText(r.description),account_id:asNullableId(r.account_id),day:asNum(r.day,1),start_month:asText(r.start_month),end_month:asText(r.end_month),last_generated:asText(r.last_generated)})),
      goals: goalRows.map(r=>({id:asNum(r.id),name:asText(r.name),target:asNum(r.target),saved:asNum(r.saved),deadline:asText(r.deadline),notes:asText(r.notes)}))
    }
    for (const t of payload.transactions) {
      if (!t.tx_date || !/^\d{4}-\d{2}-\d{2}$/.test(t.tx_date)) throw new Error(`Data non valida nel movimento ${t.id}: ${t.tx_date}`)
      if (t.amount <= 0) throw new Error(`Importo non valido nel movimento ${t.id}`)
    }
    for (const g of payload.goals) {
      if (!g.name.trim() || g.target <= 0 || g.saved < 0) throw new Error(`Obiettivo ${g.id} con dati non validi.`)
    }
    return {
      payload,
      counts:{accounts:payload.accounts.length,transactions:payload.transactions.length,recurring:payload.recurring.length,goals:payload.goals.length},
      accountNames:payload.accounts.map(a=>a.name),
      categories,
      totalIncome:payload.transactions.filter(t=>kindOf(t.kind)==='income').reduce((s,t)=>s+t.amount,0),
      totalExpense:payload.transactions.filter(t=>kindOf(t.kind)==='expense').reduce((s,t)=>s+t.amount,0),
      transferCount:payload.transactions.filter(t=>kindOf(t.kind)==='transfer').length,
      dateRange:{from:dates[0]??null,to:dates[dates.length-1]??null},
      fingerprint
    }
  } finally { db.close() }
}
export async function importSQLitePreview(preview: ImportPreview) {
  if (!supabase) throw new Error('Supabase non è configurato.')
  const { data, error } = await supabase.rpc('import_legacy_sqlite',{p_payload:preview.payload})
  if (error) throw new Error(error.message)
  return data as {batch_id:string;accounts:number;transactions:number;recurring:number;goals:number;skipped:number;already_imported?:boolean}
}
