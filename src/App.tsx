import { useEffect, useMemo, useState } from 'react'
import type { FormEvent } from 'react'
import { ArrowDownLeft, ArrowUpRight, Wallet, Plus, LogOut, RefreshCw, Smartphone, X } from 'lucide-react'
import { isConfigured, supabase } from './lib/supabase'

type Tx = { id: string; description: string; amount: number; type: 'income' | 'expense'; occurred_on: string; category: string | null }
const euro = (n: number) => new Intl.NumberFormat('it-IT', { style: 'currency', currency: 'EUR' }).format(n)
export default function App() {
  const [session, setSession] = useState<any>(null)
  const [email, setEmail] = useState('')
  const [sent, setSent] = useState(false)
  const [rows, setRows] = useState<Tx[]>([])
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [showForm, setShowForm] = useState(false)
  const [description, setDescription] = useState('')
  const [amount, setAmount] = useState('')
  const [type, setType] = useState<'income' | 'expense'>('expense')
  const [date, setDate] = useState(new Date().toISOString().slice(0,10))
  useEffect(() => {
    if (!supabase) return
    supabase.auth.getSession().then(({ data }) => setSession(data.session))
    const { data } = supabase.auth.onAuthStateChange((_event, next) => setSession(next))
    return () => data.subscription.unsubscribe()
  }, [])
  async function load() {
    if (!supabase || !session) return
    setLoading(true); setError('')
    const { data, error } = await supabase.from('transactions').select('id,description,amount,type,occurred_on,category').order('occurred_on', { ascending: false }).limit(100)
    if (error) setError(error.message); else setRows((data || []) as Tx[])
    setLoading(false)
  }
  useEffect(() => { void load() }, [session])
  const totals = useMemo(() => rows.reduce((a, r) => { a[r.type] += Number(r.amount); return a }, { income: 0, expense: 0 }), [rows])
  async function login(e: FormEvent) {
    e.preventDefault(); if (!supabase) return
    const { error } = await supabase.auth.signInWithOtp({ email, options: { emailRedirectTo: window.location.origin } })
    if (error) setError(error.message); else setSent(true)
  }
  async function add(e: FormEvent) {
    e.preventDefault(); if (!supabase || !session?.user?.id || !description.trim() || Number(amount) <= 0) return
    const { error } = await supabase.from('transactions').insert({ user_id: session.user.id, description: description.trim(), amount: Number(amount), type, occurred_on: date })
    if (error) setError(error.message); else { setDescription(''); setAmount(''); setShowForm(false); await load() }
  }
  async function remove(id: string) {
    if (!supabase || !window.confirm('Eliminare questo movimento?')) return
    const { error } = await supabase.from('transactions').delete().eq('id', id)
    if (error) setError(error.message); else await load()
  }
  if (!isConfigured) return <main className="setup"><div className="setup-card"><div className="logo"><Wallet /></div><p className="eyebrow">FINANZE PERSONALI · CLOUD</p><h1>Il tuo denaro,<br/>sempre con te.</h1><p>La nuova applicazione è stata inizializzata. Per collegarla al database personale serve configurare il progetto Supabase e le variabili d'ambiente.</p><div className="notice">Configurazione richiesta: <code>VITE_SUPABASE_URL</code> e <code>VITE_SUPABASE_ANON_KEY</code>. Non inserire mai la service role key nell'app.</div><span className="muted">Windows · macOS · iPhone · Android</span></div></main>
  if (!session) return <main className="setup"><form className="setup-card" onSubmit={login}><div className="logo"><Wallet /></div><p className="eyebrow">FINANZE PERSONALI · CLOUD</p><h1>Accedi al<br/>tuo spazio.</h1><p>Inserisci la tua email: riceverai un link sicuro per accedere.</p><label>Email</label><input type="email" required value={email} onChange={e=>setEmail(e.target.value)} placeholder="nome@email.com"/><button className="primary full">Invia link di accesso</button>{sent && <p className="success">Controlla la tua casella email per il link di accesso.</p>}{error && <p className="error">{error}</p>}</form></main>
  return <main className="app"><header><div className="brand"><div className="logo small"><Wallet/></div><div><b>Finanze Personali</b><span>Il tuo quadro finanziario</span></div></div><div className="header-actions"><button className="icon-btn" onClick={()=>void load()} aria-label="Aggiorna"><RefreshCw size={18}/></button><button className="icon-btn" onClick={()=>supabase?.auth.signOut()} aria-label="Esci"><LogOut size={18}/></button></div></header>
    <section className="welcome"><div><p className="eyebrow">PANORAMICA</p><h1>Buonasera.</h1><p className="muted">Ecco la situazione dei tuoi movimenti.</p></div><div className="device"><Smartphone size={17}/> Sincronizzato sul cloud</div></section>
    {error && <div className="error-banner">{error}</div>}
    <section className="stats"><article className="stat balance"><div className="stat-head"><span>Saldo netto dei movimenti</span><Wallet size={19}/></div><strong>{euro(totals.income-totals.expense)}</strong><small>Totale dei movimenti caricati</small></article><article className="stat"><div className="stat-head"><span>Entrate</span><ArrowDownLeft className="green"/></div><strong>{euro(totals.income)}</strong><small>Movimenti registrati</small></article><article className="stat"><div className="stat-head"><span>Uscite</span><ArrowUpRight className="red"/></div><strong>{euro(totals.expense)}</strong><small>Movimenti registrati</small></article></section>
    <section className="transactions"><div className="section-head"><div><p className="eyebrow">ATTIVITÀ RECENTE</p><h2>Movimenti</h2></div><button className="primary" onClick={()=>setShowForm(true)}><Plus size={18}/> Nuovo movimento</button></div>
    {showForm && <form className="entry-form" onSubmit={add}><div className="form-top"><b>Nuovo movimento</b><button type="button" className="icon-btn" onClick={()=>setShowForm(false)}><X size={18}/></button></div><div className="type-switch"><button type="button" className={type==='expense'?'selected':''} onClick={()=>setType('expense')}>Uscita</button><button type="button" className={type==='income'?'selected':''} onClick={()=>setType('income')}>Entrata</button></div><label>Descrizione</label><input required value={description} onChange={e=>setDescription(e.target.value)} placeholder="Es. Spesa supermercato"/><div className="form-grid"><div><label>Importo (€)</label><input required type="number" min="0.01" step="0.01" value={amount} onChange={e=>setAmount(e.target.value)} placeholder="0,00"/></div><div><label>Data</label><input required type="date" value={date} onChange={e=>setDate(e.target.value)}/></div></div><button className="primary full">Salva movimento</button></form>}
    {loading ? <div className="empty">Caricamento…</div> : rows.length===0 ? <div className="empty">Non ci sono ancora movimenti. Aggiungi la prima entrata o uscita.</div> : <div className="list">{rows.map(r=><article className="tx" key={r.id}><div className={'tx-icon '+r.type}>{r.type==='income'?<ArrowDownLeft/>:<ArrowUpRight/>}</div><div className="tx-main"><b>{r.description}</b><span>{r.category || (r.type==='income'?'Entrata':'Uscita')} · {new Date(r.occurred_on+'T12:00:00').toLocaleDateString('it-IT')}</span></div><strong className={r.type==='income'?'green':'red'}>{r.type==='income'?'+':'−'}{euro(Number(r.amount))}</strong><button className="delete" onClick={()=>void remove(r.id)} aria-label="Elimina">×</button></article>)}</div>}</section>
    <footer>Finanze Personali · I tuoi dati sono privati e accessibili solo dal tuo account.</footer>
  </main>
}
