import { useEffect, useMemo, useRef, useState } from 'react'
import type { FormEvent, ChangeEvent, PointerEvent as ReactPointerEvent, CSSProperties } from 'react'
import type { Session, PasskeyListItem } from '@supabase/supabase-js'
import {
  ArrowDownLeft, ArrowLeftRight, ArrowUpRight, BarChart3, CalendarClock, CalendarDays, CheckCircle2,
  Download, FileUp, Fingerprint, LayoutDashboard, LogOut, Palette, Pencil, Plus, Receipt,
  RefreshCw, Repeat, ScanFace, Search, Settings, ShieldCheck, Tags, Target, Trash2, Wallet, WalletCards, X
} from 'lucide-react'
import { biometricLabel, detectDevice, deviceName, formatPasskeyDate, hasPlatformAuthenticator, isPasskeySupported, passkeyErrorMessage } from './lib/passkeys'
import { isConfigured, supabase } from './lib/supabase'
import { errorMessage } from './lib/errorMessage'
import { recurringDatesInMonth } from './lib/recurringDates'
import { parseEuroAmount } from './lib/money'
import { calculateAccountBalance } from './lib/accountBalance'
import { calculateMonthlyForecast } from './lib/monthlyForecast'
import { calculateSpendingAllowance } from './lib/spendingAllowance'
import { calculateBudgetProgress } from './lib/budgets'
import type { Budget, BudgetProgress } from './lib/budgets'
import { BudgetBars } from './BudgetBars'
import { StatementImport } from './StatementImport'
import { BalanceTrendChart, CategoryComparisonChart, IncomeExpenseChart } from './TrendCharts'
import { categoryComparison, lastMonths, monthEndBalances, monthLabel, monthlyIncomeExpense, previousMonth } from './lib/trends'
import type { ImportPreview } from './lib/sqliteImport'
import { InstallCard } from './InstallCard'
import { convertCurrency, fetchLatestRate, formatCurrency, readCachedRate } from './lib/currency'
import type { Currency, CurrencyRate } from './lib/currency'

type TxType = 'income' | 'expense' | 'transfer'
type Tab = 'overview' | 'transactions' | 'accounts' | 'recurring' | 'goals' | 'reports' | 'categories' | 'calendar' | 'import' | 'settings'
type Account = { id:string; name:string; opening_balance:number; currency:Currency; notes:string }
type Tx = { id:string; description:string; amount:number; currency?:Currency; type:TxType; occurred_on:string; category:string|null; category_id:string|null; account_id:string|null; to_account_id:string|null; recurring_rule_id:string|null; notes:string|null; external_id?:string|null; source_label?:string|null }
type Recurring = { id:string; description:string; amount:number; currency?:Currency; type:TxType; category:string|null; account_id:string|null; to_account_id:string|null; frequency:'weekly'|'monthly'|'yearly'; interval_count?:number; next_due:string; active:boolean; day_of_month:number; start_date:string|null; end_date:string|null; notes:string|null }
type Goal = { id:string; name:string; target_amount:number; current_amount:number; currency?:Currency; target_date:string|null; notes:string }
type Category = { id:string; name:string; kind:string; color:string }
const AUTH_REDIRECT_URL = 'https://finanzepersonali-domss.vercel.app'
const euro = (n:number, currency:Currency='EUR') => formatCurrency(n,currency)
const today = () => { const d=new Date(); return [d.getFullYear(),String(d.getMonth()+1).padStart(2,'0'),String(d.getDate()).padStart(2,'0')].join('-') }
const monthNow = () => today().slice(0,7)
const dateLabel = (s:string) => s ? new Date(s+'T12:00:00').toLocaleDateString('it-IT') : '—'
const kindLabel = (t:TxType) => t==='income'?'Entrata':t==='expense'?'Uscita':'Giroconto'
const accentTextColor=(hex:string)=>{
  const channels=hex.slice(1).match(/.{2}/g)?.map(part=>parseInt(part,16)/255)??[.65,.94,.42]
  const luminance=channels.map(channel=>channel<=.04045?channel/12.92:((channel+.055)/1.055)**2.4).reduce((sum,channel,index)=>sum+channel*[.2126,.7152,.0722][index],0)
  return luminance>.42?'#0b1220':'#f8fafc'
}
const emptyTx = () => ({description:'',amount:'',currency:'EUR' as Currency,type:'expense' as TxType,occurred_on:today(),category:'',categoryLegacy:'',account_id:'',to_account_id:'',notes:''})
const emptyGoal = () => ({name:'',target_amount:'',current_amount:'0',currency:'EUR' as Currency,target_date:'',notes:''})
const emptyRecurring = () => ({description:'',amount:'',currency:'EUR' as Currency,type:'expense' as TxType,category:'',account_id:'',to_account_id:'',frequency:'monthly' as 'weekly'|'monthly'|'yearly',interval_count:'1',next_due:today(),active:true,day_of_month:Number(today().slice(8,10)),start_date:today(),end_date:'',notes:''})
export default function App() {
  const [session,setSession]=useState<Session|null>(null)
  const [authReady,setAuthReady]=useState(false)
  const [email,setEmail]=useState('')
  const [password,setPassword]=useState('')
  const [authMode,setAuthMode]=useState<'login'|'signup'>('login')
  const [authMessage,setAuthMessage]=useState('')
  const [resetPasswordMode,setResetPasswordMode]=useState(false)
  const [tab,setTab]=useState<Tab>('overview')
  const [displayCurrency,setDisplayCurrency]=useState<Currency>(()=>localStorage.getItem('finanze-personali-display-currency')==='USD'?'USD':'EUR')
  const [accentColor,setAccentColor]=useState(()=>{const saved=localStorage.getItem('finanze-personali-accent-color');return saved&&/^#[0-9a-fA-F]{6}$/.test(saved)?saved:'#a6f06c'})
  const [showAccentPicker,setShowAccentPicker]=useState(false)
  const [currencyRate,setCurrencyRate]=useState<CurrencyRate|null>(()=>readCachedRate())
  const [rateMessage,setRateMessage]=useState('')
  const [dashboardMonth,setDashboardMonth]=useState(monthNow())
  const [calendarMonth,setCalendarMonth]=useState(monthNow())
  const autoGenerationDone=useRef(false)
  const [accounts,setAccounts]=useState<Account[]>([])
  const [transactions,setTransactions]=useState<Tx[]>([])
  const [recurring,setRecurring]=useState<Recurring[]>([])
  const [goals,setGoals]=useState<Goal[]>([])
  const [categories,setCategories]=useState<Category[]>([])
  const [loading,setLoading]=useState(false)
  const [busy,setBusy]=useState(false)
  const [error,setErrorState]=useState('')
  const [notice,setNotice]=useState('')
  const setError = (message:string) => {
    setErrorState(message)
    if(message) setNotice('')
  }
  const [txForm,setTxForm]=useState(emptyTx())
  const [editingTx,setEditingTx]=useState<string|null>(null)
  const [showTxForm,setShowTxForm]=useState(false)
  const [accountForm,setAccountForm]=useState({name:'',opening_balance:'0',currency:'EUR' as Currency,notes:''})
  const [editingAccount,setEditingAccount]=useState<string|null>(null)
  const [recForm,setRecForm]=useState(emptyRecurring())
  const [editingRec,setEditingRec]=useState<string|null>(null)
  const [goalForm,setGoalForm]=useState(emptyGoal())
  const [editingGoal,setEditingGoal]=useState<string|null>(null)
  const [goalSaving,setGoalSaving]=useState<Goal|null>(null)
  const [goalSavingAmount,setGoalSavingAmount]=useState('')
  const [goalSavingError,setGoalSavingError]=useState('')
  const goalSavingInput=useRef<HTMLInputElement|null>(null)
  const goalSavingDialog=useRef<HTMLElement|null>(null)
  const goalSavingTrigger=useRef<HTMLButtonElement|null>(null)
  const [categoryForm,setCategoryForm]=useState({name:'',kind:'both'})
  const [budgets,setBudgets]=useState<Budget[]>([])
  const emptyBudget=()=>({category_id:'',amount:'',currency:displayCurrency as Currency})
  const [budgetForm,setBudgetForm]=useState(emptyBudget)
  const [editingBudget,setEditingBudget]=useState<string|null>(null)
  const [filters,setFilters]=useState({search:'',type:'all',account:'all',month:'all',category:'all'})
  const [reportMonth,setReportMonth]=useState(monthNow())
  const [importPreview,setImportPreview]=useState<ImportPreview|null>(null)
  const [importResult,setImportResult]=useState<{accounts:number;transactions:number;recurring:number;goals:number;skipped:number}|null>(null)
  const [importFileName,setImportFileName]=useState('')
  const [importBusy,setImportBusy]=useState(false)
  const device=useMemo(()=>detectDevice(navigator.userAgent,navigator.maxTouchPoints),[])
  const bioLabel=biometricLabel(device)
  const BioIcon=device==='ios'?ScanFace:Fingerprint
  const [passkeySupported]=useState(()=>isPasskeySupported())
  const [platformAuthenticator,setPlatformAuthenticator]=useState<boolean|null>(null)
  const [passkeys,setPasskeys]=useState<PasskeyListItem[]>([])
  const [passkeysLoading,setPasskeysLoading]=useState(false)
  const [passkeyBusy,setPasskeyBusy]=useState(false)

  useEffect(()=>{void hasPlatformAuthenticator().then(setPlatformAuthenticator)},[])

  useEffect(()=>{
    document.documentElement.style.setProperty('--accent',accentColor)
    document.documentElement.style.setProperty('--accent-ink',accentTextColor(accentColor))
    localStorage.setItem('finanze-personali-accent-color',accentColor)
  },[accentColor])

  useEffect(()=>{
    if(!supabase){setAuthReady(true);return}
    let active=true
    supabase.auth.getSession().then(({data})=>{if(active){setSession(data.session);setAuthReady(true)}})
    const {data}=supabase.auth.onAuthStateChange((event,next)=>{if(event==='PASSWORD_RECOVERY')setResetPasswordMode(true);setSession(next);setAuthReady(true)})
    return ()=>{active=false;data.subscription.unsubscribe()}
  },[])

  async function loadAll() {
    if(!supabase||!session)return
    setLoading(true);setError('')
    try{
      const results=await Promise.all([
        supabase.from('accounts').select('*').order('created_at',{ascending:true}),
        supabase.from('recurring_rules').select('*').order('next_due',{ascending:true}),
        supabase.from('savings_goals').select('*').order('created_at',{ascending:false}),
        supabase.from('categories').select('*').order('name',{ascending:true}),
        supabase.from('budgets').select('id,category_id,amount,currency').order('created_at',{ascending:true})
      ])
      const failed=results.find(r=>r.error)
      if(failed?.error)throw failed.error
      const allTransactions:Tx[]=[]
      const pageSize=1000
      for(let offset=0;;offset+=pageSize){
        const page=await supabase.from('transactions').select('*')
          .order('occurred_on',{ascending:false}).order('id',{ascending:false})
          .range(offset,offset+pageSize-1)
        if(page.error)throw page.error
        const batch=(page.data??[]) as Tx[]
        allTransactions.push(...batch)
        if(batch.length<pageSize)break
      }
      setAccounts((results[0].data??[]) as Account[])
      setRecurring((results[1].data??[]) as Recurring[])
      setGoals((results[2].data??[]) as Goal[])
      setCategories((results[3].data??[]) as Category[])
      setBudgets(((results[4].data??[]) as Budget[]).map(b=>({...b,amount:Number(b.amount),currency:b.currency==='USD'?'USD':'EUR'})))
      setTransactions(allTransactions)
    }catch(e){setError(errorMessage(e))}
    finally{setLoading(false)}
  }
  useEffect(()=>{if(session)void loadAll()},[session])
  useEffect(()=>{
    localStorage.setItem('finanze-personali-display-currency',displayCurrency)
    let active=true
    fetchLatestRate().then(rate=>{if(active){setCurrencyRate(rate);setRateMessage('')}}).catch(()=>{if(active)setRateMessage('Cambio online non disponibile: se usi entrambe le valute, i riepiloghi saranno sospesi finché il tasso non sarà aggiornato.')})
    return ()=>{active=false}
  },[])

  function toDisplay(amount:number,from:Currency):number|null{return convertCurrency(amount,from,displayCurrency,currencyRate?.eurToUsd??null)}
  function formatAmount(amount:number,from:Currency):string{
    const converted=toDisplay(amount,from)
    return converted===null?euro(amount,from):euro(converted,displayCurrency)
  }
  function accountCurrency(accountId:string|null|undefined,fallback:Currency='EUR'):Currency{
    return accounts.find(account=>account.id===accountId)?.currency==='USD'?'USD':accounts.find(account=>account.id===accountId)?.currency==='EUR'?'EUR':fallback
  }
  const hasUnavailableFx=!currencyRate&&[
    ...accounts.map(account=>account.currency),
    ...transactions.map(tx=>accountCurrency(tx.account_id,tx.currency)),
    ...recurring.map(rule=>accountCurrency(rule.account_id,rule.currency)),
    ...goals.map(goal=>goal.currency??'EUR')
  ].some(currency=>currency!==displayCurrency)
  useEffect(()=>{
    if(!goalSaving){goalSavingTrigger.current?.focus();goalSavingTrigger.current=null;return}
    goalSavingInput.current?.focus()
    const handleDialogKeys=(event:KeyboardEvent)=>{
      if(event.key==='Escape'&&!busy){setGoalSaving(null);setGoalSavingError('');return}
      if(event.key!=='Tab')return
      const focusable=goalSavingDialog.current?.querySelectorAll<HTMLElement>('button:not(:disabled), input:not(:disabled)')
      if(!focusable?.length)return
      const first=focusable[0],last=focusable[focusable.length-1]
      if(event.shiftKey&&document.activeElement===first){event.preventDefault();last.focus()}
      else if(!event.shiftKey&&document.activeElement===last){event.preventDefault();first.focus()}
    }
    window.addEventListener('keydown',handleDialogKeys)
    return ()=>window.removeEventListener('keydown',handleDialogKeys)
  },[goalSaving,busy])

  const stats=useMemo(()=>{
    const inDisplay=(amount:number,currency:Currency)=>convertCurrency(amount,currency,displayCurrency,currencyRate?.eurToUsd??null)
    const monthRows=transactions.filter(t=>t.occurred_on.startsWith(dashboardMonth))
    const income=monthRows.filter(t=>t.type==='income').reduce((s,t)=>s+(inDisplay(Number(t.amount),accountCurrency(t.account_id,t.currency))??0),0)
    const expense=monthRows.filter(t=>t.type==='expense').reduce((s,t)=>s+(inDisplay(Number(t.amount),accountCurrency(t.account_id,t.currency))??0),0)
    const asOfDate=today()
    const asOfToday=transactions.filter(t=>t.occurred_on<=asOfDate)
    const balances=accounts.map(a=>inDisplay(calculateAccountBalance(a.id,a.opening_balance,transactions,asOfDate),a.currency==='USD'?'USD':'EUR')??0)
    const unassigned=asOfToday.filter(t=>!t.account_id&&t.type!=='transfer').reduce((s,t)=>s+(inDisplay(t.type==='income'?Number(t.amount):-Number(t.amount),t.currency??'EUR')??0),0)
    return {income,expense,balance:balances.reduce((s,n)=>s+n,0)+unassigned}
  },[accounts,transactions,dashboardMonth,displayCurrency,currencyRate])
  const convertedTransactions=useMemo(()=>transactions.map(t=>({...t,amount:toDisplay(Number(t.amount),accountCurrency(t.account_id,t.currency))??0})),[transactions,accounts,displayCurrency,currencyRate])
  const convertedRecurring=useMemo(()=>recurring.map(r=>({...r,amount:toDisplay(Number(r.amount),accountCurrency(r.account_id,r.currency))??0})),[recurring,accounts,displayCurrency,currencyRate])
  const forecast=useMemo(()=>hasUnavailableFx?null:calculateMonthlyForecast(stats.balance,monthNow(),today(),convertedTransactions,convertedRecurring),[hasUnavailableFx,stats.balance,convertedTransactions,convertedRecurring])
  const spendingAllowance=useMemo(()=>hasUnavailableFx?null:calculateSpendingAllowance(stats.balance,today(),convertedTransactions,convertedRecurring),[hasUnavailableFx,stats.balance,convertedTransactions,convertedRecurring])
  const budgetTransactions=useMemo(()=>transactions.map(t=>({type:t.type,amount:Number(t.amount),currency:accountCurrency(t.account_id,t.currency),occurred_on:t.occurred_on,category_id:t.category_id,category:t.category})),[transactions,accounts])
  const dashboardBudgets=useMemo(()=>calculateBudgetProgress(budgets,categories,budgetTransactions,dashboardMonth,currencyRate?.eurToUsd??null),[budgets,categories,budgetTransactions,dashboardMonth,currencyRate])
  const currentBudgets=useMemo(()=>calculateBudgetProgress(budgets,categories,budgetTransactions,monthNow(),currencyRate?.eurToUsd??null),[budgets,categories,budgetTransactions,currencyRate])
  const trendMonths=useMemo(()=>lastMonths(/^\d{4}-\d{2}$/.test(reportMonth)?reportMonth:monthNow(),12),[reportMonth])
  const trendOpening=useMemo(()=>accounts.reduce((s,a)=>s+(toDisplay(Number(a.opening_balance),a.currency==='USD'?'USD':'EUR')??0),0),[accounts,displayCurrency,currencyRate])
  const trendBalances=useMemo(()=>monthEndBalances(trendOpening,convertedTransactions,trendMonths),[trendOpening,convertedTransactions,trendMonths])
  const trendTotals=useMemo(()=>monthlyIncomeExpense(convertedTransactions,trendMonths),[convertedTransactions,trendMonths])
  const trendEnd=trendMonths[trendMonths.length-1]
  const trendCategories=useMemo(()=>categoryComparison(convertedTransactions,trendEnd,6),[convertedTransactions,trendEnd])
  const budgetCategories=categories.filter(c=>c.kind==='expense'||c.kind==='both')
  const dashboardCategories=useMemo(()=>Object.entries(
    hasUnavailableFx?{}:transactions.filter(t=>t.type==='expense'&&t.occurred_on.startsWith(dashboardMonth))
      .reduce<Record<string,number>>((acc,t)=>{const k=t.category||'Senza categoria';acc[k]=(acc[k]||0)+(toDisplay(Number(t.amount),accountCurrency(t.account_id,t.currency))??0);return acc}, {})
  ).sort((a,b)=>b[1]-a[1]),[transactions,dashboardMonth,accounts,displayCurrency,currencyRate,hasUnavailableFx])

  async function login(e:FormEvent) {
    e.preventDefault();if(!supabase)return
    setBusy(true);setError('');setAuthMessage('')
    try {
      if(authMode==='signup') {
        const {data,error}=await supabase.auth.signUp({email:email.trim(),password,options:{emailRedirectTo:AUTH_REDIRECT_URL}})
        if(error)throw error
        if(data.session) setAuthMessage('Account creato. Accesso effettuato.')
        else setAuthMessage('Account creato. Controlla la tua email e conferma l’indirizzo: dopo la conferma potrai accedere con email e password.')
      } else {
        const {error}=await supabase.auth.signInWithPassword({email:email.trim(),password})
        if(error)throw error
      }
    } catch(e) { setError(errorMessage(e)) }
    finally { setBusy(false) }
  }
  async function resetPassword() {
    if(!supabase||!email.trim()){setError('Inserisci prima il tuo indirizzo email.');return}
    setBusy(true);setError('');setAuthMessage('')
    const {error}=await supabase.auth.resetPasswordForEmail(email.trim(),{redirectTo:AUTH_REDIRECT_URL})
    if(error)setError(error.message)
    else setAuthMessage('Se l’indirizzo è registrato, riceverai un’email con il link per reimpostare la password.')
    setBusy(false)
  }
  async function saveNewPassword(e:FormEvent) {
    e.preventDefault();if(!supabase)return
    if(password.length<8){setError('La password deve contenere almeno 8 caratteri.');return}
    setBusy(true);setError('')
    const {error}=await supabase.auth.updateUser({password})
    if(error)setError(error.message)
    else {setResetPasswordMode(false);setPassword('');setAuthMessage('Password aggiornata correttamente.')}
    setBusy(false)
  }

  async function loginWithPasskey() {
    if(!supabase)return
    setBusy(true);setError('');setAuthMessage('')
    try {
      const {error}=await supabase.auth.signInWithPasskey()
      if(error)throw error
    } catch(e) { setError(passkeyErrorMessage(e)) }
    finally { setBusy(false) }
  }
  async function loadPasskeys() {
    if(!supabase||!session)return
    setPasskeysLoading(true)
    try {
      const {data,error}=await supabase.auth.passkey.list()
      if(error)throw error
      setPasskeys(data??[])
    } catch(e) { setError(passkeyErrorMessage(e)) }
    finally { setPasskeysLoading(false) }
  }
  useEffect(()=>{if(session&&tab==='settings')void loadPasskeys()},[session,tab])
  async function enablePasskey() {
    if(!supabase||!session)return
    setPasskeyBusy(true);setError('');setNotice('')
    try {
      const {data,error}=await supabase.auth.registerPasskey()
      if(error)throw error
      const name=deviceName(device,navigator.userAgent)
      const friendly=data.friendly_name?`${name} · ${data.friendly_name}`:name
      await supabase.auth.passkey.update({passkeyId:data.id,friendlyName:friendly.slice(0,120)})
      setNotice(`Accesso con ${bioLabel} attivato su questo dispositivo.`)
      await loadPasskeys()
    } catch(e) { setError(passkeyErrorMessage(e)) }
    finally { setPasskeyBusy(false) }
  }
  async function removePasskey(item:PasskeyListItem) {
    if(!supabase)return
    if(!window.confirm(`Rimuovere l’accesso biometrico per “${item.friendly_name||'questo dispositivo'}”? Su quel dispositivo dovrai di nuovo accedere con email e password.`))return
    setPasskeyBusy(true);setError('');setNotice('')
    try {
      const {error}=await supabase.auth.passkey.delete({passkeyId:item.id})
      if(error)throw error
      setNotice('Dispositivo rimosso. Ricorda di eliminare la passkey anche dalle impostazioni del dispositivo, se non ti serve più.')
      await loadPasskeys()
    } catch(e) { setError(passkeyErrorMessage(e)) }
    finally { setPasskeyBusy(false) }
  }

  async function logout(){await supabase?.auth.signOut();setTransactions([]);setAccounts([]);setPasskeys([]);setBudgets([])}

  async function ensureCategory(name:string,kind:TxType) {
    if(!supabase||!session||!name.trim())return
    const scope=kind==='transfer'?'transfer':kind
    const exists=categories.some(c=>c.name.toLocaleLowerCase('it')===name.trim().toLocaleLowerCase('it')&&(c.kind===scope||c.kind==='both'))
    if(!exists){
      const {error}=await supabase.from('categories').insert({user_id:session.user.id,name:name.trim(),kind:scope})
      if(error&&error.code!=='23505')throw error
    }
  }
  function newTransaction(){const account=accounts[0];setEditingTx(null);setShowTxForm(true);setTxForm({...emptyTx(),account_id:account?.id??'',currency:account?.currency==='USD'?'USD':'EUR'});setError('');setNotice('')}
  function editTransaction(t:Tx){setShowTxForm(true);setEditingTx(t.id);setTxForm({description:t.description,amount:String(t.amount),currency:accountCurrency(t.account_id,t.currency),type:t.type,occurred_on:t.occurred_on,category:t.category_id??(t.category?'__legacy__':''),categoryLegacy:t.category??'',account_id:t.account_id??'',to_account_id:t.to_account_id??'',notes:t.notes??''});setError('');setNotice('');setTab('transactions')}
  async function saveTransaction(e:FormEvent) {
    e.preventDefault();if(!supabase||!session)return
    if(Number(txForm.amount)<=0){setError('Inserisci un importo maggiore di zero.');return}
    if(txForm.type==='transfer'&&(!txForm.account_id||!txForm.to_account_id||txForm.account_id===txForm.to_account_id)){setError('Per un giroconto seleziona due conti diversi.');return}
    if(txForm.type==='transfer'&&accountCurrency(txForm.account_id)!==accountCurrency(txForm.to_account_id)){setError('I due conti usano valute diverse. Per ora registra un’uscita e un’entrata separate, così puoi inserire gli importi convertiti corretti.');return}
    setBusy(true);setError('')
    try{
      const selectedCategory=categories.find(c=>c.id===txForm.category)
      const currency=txForm.account_id?accountCurrency(txForm.account_id):txForm.currency
      const payload={description:txForm.description.trim(),amount:Number(txForm.amount),currency,type:txForm.type,occurred_on:txForm.occurred_on,category_id:selectedCategory?.id??null,category:selectedCategory?.name??(txForm.category==='__legacy__'?txForm.categoryLegacy.trim()||null:null),account_id:txForm.account_id||null,to_account_id:txForm.type==='transfer'?txForm.to_account_id||null:null,notes:txForm.notes.trim()||null}
      const result=editingTx
        ? await supabase.from('transactions').update(payload).eq('id',editingTx)
        : await supabase.from('transactions').insert({...payload,user_id:session.user.id})
      if(result.error)throw result.error
      setNotice(editingTx?'Movimento aggiornato.':'Movimento salvato correttamente.')
      setTxForm(emptyTx());setEditingTx(null);setShowTxForm(false);await loadAll()
    }catch(e){setError(errorMessage(e))}
    setBusy(false)
  }
  async function deleteTransaction(id:string){
    if(!supabase||!window.confirm('Eliminare definitivamente questo movimento?'))return
    const {error}=await supabase.from('transactions').delete().eq('id',id)
    if(error)setError(error.message);else{setNotice('Movimento eliminato.');await loadAll()}
  }
  function backupJson(){
    const backup={format:'finanze-personali-cloud-backup',version:1,exported_at:new Date().toISOString(),
      accounts,transactions,recurring_rules:recurring,savings_goals:goals,categories,budgets}
    const blob=new Blob([JSON.stringify(backup,null,2)],{type:'application/json;charset=utf-8'})
    const url=URL.createObjectURL(blob)
    const a=document.createElement('a')
    a.href=url
    a.download=`finanze-personali-backup-${today()}.json`
    a.click()
    window.setTimeout(()=>URL.revokeObjectURL(url),1000)
    setNotice('Backup JSON scaricato sul dispositivo.')
  }

  function txCsv(){
    const headers=['Data','Tipo','Descrizione','Categoria','Importo','Valuta','Conto','Conto destinazione','Note']
    const lines=transactions.map(t=>[t.occurred_on,kindLabel(t.type),t.description,t.category??'',String(t.amount),accountCurrency(t.account_id,t.currency),accounts.find(a=>a.id===t.account_id)?.name??'',accounts.find(a=>a.id===t.to_account_id)?.name??'',t.notes??''])
    const csv=[headers,...lines].map(row=>row.map(v=>'"'+String(v??'').replace(/"/g,'""')+'"').join(';')).join('\r\n')
    const blob=new Blob(['\ufeff'+csv],{type:'text/csv;charset=utf-8'})
    const url=URL.createObjectURL(blob);const a=document.createElement('a');a.href=url;a.download='finanze-personali-movimenti.csv';a.click();URL.revokeObjectURL(url)
  }

  async function saveAccount(e:FormEvent) {
    e.preventDefault();if(!supabase||!session||!accountForm.name.trim())return
    setBusy(true);setError('')
    const payload={name:accountForm.name.trim(),opening_balance:Number(accountForm.opening_balance)||0,currency:accountForm.currency,notes:accountForm.notes.trim()}
    const changedCurrency=editingAccount&&accountCurrency(editingAccount)!==accountForm.currency
    const hasActivity=editingAccount&&(transactions.some(t=>t.account_id===editingAccount||t.to_account_id===editingAccount)||recurring.some(r=>r.account_id===editingAccount||r.to_account_id===editingAccount))
    if(changedCurrency&&hasActivity){setError('Non puoi cambiare valuta a un conto che ha già movimenti o ricorrenze: i saldi esistenti restano nella valuta originale.');setBusy(false);return}
    const result=editingAccount?await supabase.from('accounts').update(payload).eq('id',editingAccount):await supabase.from('accounts').insert({...payload,user_id:session.user.id})
    if(result.error)setError(result.error.message);else{setAccountForm({name:'',opening_balance:'0',currency:'EUR',notes:''});setEditingAccount(null);setNotice('Conto salvato.');await loadAll()}
    setBusy(false)
  }
  async function deleteAccount(id:string){
    if(!supabase)return
    if(accounts.length<=1){setError('Deve rimanere almeno un conto.');return}
    const usedByTransactions=transactions.some(t=>t.account_id===id||t.to_account_id===id)
    const usedByRecurring=recurring.some(r=>r.account_id===id||r.to_account_id===id)
    if(usedByTransactions||usedByRecurring){setError('Non puoi eliminare un conto collegato a movimenti o ricorrenze. Modifica prima i collegamenti.');return}
    if(!window.confirm('Eliminare il conto selezionato?'))return
    const {error}=await supabase.from('accounts').delete().eq('id',id)
    if(error)setError(error.message);else{setNotice('Conto eliminato.');await loadAll()}
  }
  async function saveRecurring(e:FormEvent) {
    e.preventDefault();if(!supabase||!session)return
    if(Number(recForm.amount)<=0){setError('Inserisci un importo valido.');return}
    if(recForm.type==='transfer'&&(!recForm.account_id||!recForm.to_account_id||recForm.account_id===recForm.to_account_id)){setError('Seleziona due conti diversi per il giroconto.');return}
    if(recForm.type==='transfer'&&accountCurrency(recForm.account_id)!==accountCurrency(recForm.to_account_id)){setError('I due conti usano valute diverse. Per ora registra un’uscita e un’entrata separate, con gli importi convertiti corretti.');return}
    setBusy(true);setError('')
    try{
      await ensureCategory(recForm.category,recForm.type)
      const currency=recForm.account_id?accountCurrency(recForm.account_id):recForm.currency
      const payload={description:recForm.description.trim(),amount:Number(recForm.amount),currency,type:recForm.type,category:recForm.category.trim()||null,account_id:recForm.account_id||null,to_account_id:recForm.type==='transfer'?recForm.to_account_id||null:null,frequency:recForm.frequency,interval_count:Math.max(1,Math.min(999,Number(recForm.interval_count)||1)),next_due:recForm.next_due,active:recForm.active,day_of_month:Number(recForm.day_of_month),start_date:recForm.start_date||null,end_date:recForm.end_date||null,notes:recForm.notes.trim()}
      const result=editingRec?await supabase.from('recurring_rules').update(payload).eq('id',editingRec):await supabase.from('recurring_rules').insert({...payload,user_id:session.user.id})
      if(result.error)throw result.error
      if(editingRec&&recForm.frequency==='monthly'&&Number(recForm.interval_count)===1){
        const [year,month]=monthNow().split('-').map(Number)
        const lastDay=new Date(year,month,0).getDate()
        const txDate=`${monthNow()}-${String(Math.min(Number(recForm.day_of_month)||1,lastDay)).padStart(2,'0')}`
        const firstDay=`${monthNow()}-01`
        const nextMonthDate=new Date(year,month,1)
        const afterMonth=`${nextMonthDate.getFullYear()}-${String(nextMonthDate.getMonth()+1).padStart(2,'0')}-01`
        const sync=await supabase.from('transactions').update({
          description:payload.description,amount:payload.amount,currency:payload.currency,type:payload.type,category:payload.category,
          account_id:payload.account_id,to_account_id:payload.to_account_id,occurred_on:txDate
        }).eq('recurring_rule_id',editingRec).gte('occurred_on',firstDay).lt('occurred_on',afterMonth)
        if(sync.error)throw sync.error
      }
      setRecForm(emptyRecurring());setEditingRec(null);setNotice('Ricorrenza salvata.');await loadAll()
    }catch(e){setError(errorMessage(e))}
    setBusy(false)
  }
  function editRecurring(r:Recurring){
    setEditingRec(r.id);setRecForm({description:r.description,amount:String(r.amount),currency:accountCurrency(r.account_id,r.currency),type:r.type,category:r.category??'',account_id:r.account_id??'',to_account_id:r.to_account_id??'',frequency:r.frequency,interval_count:String(r.interval_count??1),next_due:r.next_due,active:r.active,day_of_month:r.day_of_month||1,start_date:r.start_date??r.next_due,end_date:r.end_date??'',notes:r.notes??''})
  }
  async function deleteRecurring(id:string){
    if(!supabase||!window.confirm('Eliminare questa regola ricorrente? I movimenti già generati non verranno cancellati.'))return
    const {error}=await supabase.from('recurring_rules').delete().eq('id',id)
    if(error)setError(error.message);else{setNotice('Ricorrenza eliminata.');await loadAll()}
  }
  async function generateDue(){
    if(!supabase||!session)return
    setBusy(true);setError('')
    let generated=0
    try{
      // La generazione avviene sul server (funzione SQL generate_due_recurring), la stessa usata
      // dall'app Android e dal job orario: qui la richiediamo subito, senza attendere il job.
      // La funzione crea al massimo 36 movimenti per regola a chiamata: si ripete finché serve.
      for(let round=0;round<10;round++){
        const {data,error}=await supabase.rpc('generate_due_recurring')
        if(error)throw error
        const created=Number(data)||0
        generated+=created
        if(created===0)break
      }
      setNotice(generated?(`Generati ${generated} movimenti ricorrenti.`):'Non ci sono movimenti ricorrenti da generare oggi.')
      await loadAll()
    }catch(e){setError(errorMessage(e))}
    setBusy(false)
  }

  useEffect(()=>{
    if(session&&!autoGenerationDone.current&&recurring.some(r=>r.active&&r.next_due<=today())){
      autoGenerationDone.current=true
      void generateDue()
    }
  },[session,recurring.length,recurring.map(r=>r.next_due+String(r.active)).join('|')])

  async function saveGoal(e:FormEvent) {
    e.preventDefault();if(!supabase||!session)return
    if(Number(goalForm.target_amount)<=0||Number(goalForm.current_amount)<0){setError('Controlla gli importi dell’obiettivo.');return}
    const savedGoal=goals.find(goal=>goal.id===editingGoal)
    if(savedGoal&&(savedGoal.currency??'EUR')!==goalForm.currency&&(Number(savedGoal.target_amount)>0||Number(savedGoal.current_amount)>0)){setError('Per cambiare valuta a un obiettivo esistente, crea un nuovo obiettivo nella valuta desiderata: così gli importi salvati non cambiano significato.');return}
    setBusy(true);setError('')
    const payload={name:goalForm.name.trim(),target_amount:Number(goalForm.target_amount),current_amount:Number(goalForm.current_amount),currency:goalForm.currency,target_date:goalForm.target_date||null,notes:goalForm.notes.trim()}
    const result=editingGoal?await supabase.from('savings_goals').update(payload).eq('id',editingGoal):await supabase.from('savings_goals').insert({...payload,user_id:session.user.id})
    if(result.error)setError(result.error.message);else{setGoalForm(emptyGoal());setEditingGoal(null);setNotice('Obiettivo salvato.');await loadAll()}
    setBusy(false)
  }
  function editGoal(g:Goal){setEditingGoal(g.id);setGoalForm({name:g.name,target_amount:String(g.target_amount),current_amount:String(g.current_amount),currency:g.currency??'EUR',target_date:g.target_date??'',notes:g.notes??''})}
  function addGoalSaving(goal:Goal,trigger:HTMLButtonElement){
    goalSavingTrigger.current=trigger
    setGoalSaving(goal);setGoalSavingAmount('');setGoalSavingError('');setError('');setNotice('')
  }
  async function saveGoalSaving(event:FormEvent){
    event.preventDefault()
    if(!supabase||!goalSaving)return
    const amount=parseEuroAmount(goalSavingAmount)
    if(amount===null||amount<=0){setGoalSavingError('Inserisci una quota maggiore di zero.');return}
    setBusy(true);setGoalSavingError('')
    try{
      const {error}=await supabase.from('savings_goals').update({current_amount:Number(goalSaving.current_amount)+amount}).eq('id',goalSaving.id)
      if(error)throw error
      setGoalSaving(null);setGoalSavingAmount('');setNotice(`Aggiunti ${euro(amount)} a “${goalSaving.name}”.`);await loadAll()
    }catch(error){setGoalSavingError(errorMessage(error))}
    finally{setBusy(false)}
  }
  async function deleteGoal(id:string){
    if(!supabase||!window.confirm('Eliminare questo obiettivo?'))return
    const {error}=await supabase.from('savings_goals').delete().eq('id',id)
    if(error)setError(error.message);else{setNotice('Obiettivo eliminato.');await loadAll()}
  }
  async function addCategory(e:FormEvent){
    e.preventDefault();if(!supabase||!session||!categoryForm.name.trim())return
    const {error}=await supabase.from('categories').insert({user_id:session.user.id,name:categoryForm.name.trim(),kind:categoryForm.kind})
    if(error)setError(error.message);else{setCategoryForm({name:'',kind:'both'});setNotice('Categoria aggiunta.');await loadAll()}
  }
  async function saveBudget(e:FormEvent){
    e.preventDefault();if(!supabase||!session)return
    const amount=parseEuroAmount(budgetForm.amount)
    if(!budgetForm.category_id){setError('Scegli la categoria del budget.');return}
    if(amount===null||amount<=0){setError('Inserisci un importo mensile maggiore di zero.');return}
    setBusy(true);setError('')
    const payload={category_id:budgetForm.category_id,amount,currency:budgetForm.currency}
    const result=editingBudget
      ?await supabase.from('budgets').update(payload).eq('id',editingBudget)
      :await supabase.from('budgets').insert({...payload,user_id:session.user.id})
    if(result.error)setError(result.error.code==='23505'?'Esiste già un budget per questa categoria: modificalo dall’elenco.':errorMessage(result.error))
    else{setBudgetForm(emptyBudget());setEditingBudget(null);setNotice(editingBudget?'Budget aggiornato.':'Budget creato.');await loadAll()}
    setBusy(false)
  }
  function editBudget(b:Budget){setEditingBudget(b.id);setBudgetForm({category_id:b.category_id,amount:String(b.amount).replace('.',','),currency:b.currency});setError('');setNotice('')}
  async function deleteBudget(b:BudgetProgress){
    if(!supabase||!window.confirm(`Eliminare il budget di “${b.categoryName}”? I movimenti non vengono modificati.`))return
    const {error}=await supabase.from('budgets').delete().eq('id',b.budget.id)
    if(error)setError(errorMessage(error));else{if(editingBudget===b.budget.id){setEditingBudget(null);setBudgetForm(emptyBudget())};setNotice('Budget eliminato.');await loadAll()}
  }
  async function deleteCategory(id:string){
    const hasBudget=budgets.some(b=>b.category_id===id)
    if(!supabase||!window.confirm(`Eliminare questa categoria?${hasBudget?' Verrà eliminato anche il suo budget mensile.':''} Lo storico dei movimenti manterrà il testo della categoria.`))return
    const {error}=await supabase.from('categories').delete().eq('id',id)
    if(error)setError(error.message);else{setNotice('Categoria eliminata.');await loadAll()}
  }

  async function inspectFile(e:ChangeEvent<HTMLInputElement>){
    const file=e.target.files?.[0];if(!file)return
    setImportBusy(true);setError('');setImportPreview(null);setImportResult(null);setImportFileName(file.name)
    try{const {inspectSQLiteFile}=await import('./lib/sqliteImport');const p=await inspectSQLiteFile(file);setImportPreview(p);setNotice('Analisi completata. Il database non è ancora stato importato.')}
    catch(err){setError(errorMessage(err))}
    setImportBusy(false);e.target.value=''
  }
  async function runImport(){
    if(!importPreview)return
    if(!window.confirm('Avviare l’importazione? I dati esistenti non saranno cancellati; i record già importati verranno saltati.'))return
    setImportBusy(true);setError('')
    try{const {importSQLitePreview}=await import('./lib/sqliteImport');const result=await importSQLitePreview(importPreview);setImportResult(result);setNotice('Importazione completata.');await loadAll()}
    catch(e){setError(errorMessage(e))}
    setImportBusy(false)
  }

  const filtered=useMemo(()=>transactions.filter(t=>{
    const term=filters.search.trim().toLocaleLowerCase('it')
    return (!term||[t.description,t.category??'',t.notes??''].some(v=>v.toLocaleLowerCase('it').includes(term)))
      &&(filters.type==='all'||t.type===filters.type)
      &&(filters.account==='all'||t.account_id===filters.account||t.to_account_id===filters.account)
      &&(filters.month==='all'||t.occurred_on.startsWith(filters.month))
      &&(filters.category==='all'||t.category_id===filters.category||(!t.category_id&&filters.category.startsWith('legacy:')&&t.category===filters.category.slice(7)))
  }),[transactions,filters])
  const reportRows=transactions.filter(t=>t.occurred_on.startsWith(reportMonth))
  const reportIncome=reportRows.filter(t=>t.type==='income').reduce((s,t)=>s+(toDisplay(Number(t.amount),accountCurrency(t.account_id,t.currency))??0),0)
  const reportExpense=reportRows.filter(t=>t.type==='expense').reduce((s,t)=>s+(toDisplay(Number(t.amount),accountCurrency(t.account_id,t.currency))??0),0)
  const categoryTotals=Object.entries(reportRows.filter(t=>t.type!=='transfer').reduce<Record<string,number>>((a,t)=>{const k=t.category||'Senza categoria';a[k]=(a[k]||0)+(t.type==='income'?1:-1)*(toDisplay(Number(t.amount),accountCurrency(t.account_id,t.currency))??0);return a},{})).sort((a,b)=>Math.abs(b[1])-Math.abs(a[1]))
  const calendarTransactions=transactions.filter(t=>t.occurred_on.startsWith(calendarMonth))
  const scheduledOccurrences=recurring.flatMap(rule=>recurringDatesInMonth(rule,calendarMonth).map(occurred_on=>({rule,occurred_on})))
    .filter(({rule,occurred_on})=>!transactions.some(t=>t.recurring_rule_id===rule.id&&t.occurred_on===occurred_on))
  const nav:[Tab,string,typeof LayoutDashboard][]=[
    ['overview','Panoramica',LayoutDashboard],['transactions','Movimenti',Receipt],['accounts','Conti',WalletCards],
    ['recurring','Ricorrenze',Repeat],['goals','Obiettivi',Target],['reports','Report',BarChart3],['categories','Categorie',Tags],['calendar','Scadenze',CalendarDays],['import','Importa',FileUp],['settings','Impostazioni',Settings]
  ]
  if(!isConfigured)return <main className="setup"><div className="setup-card"><div className="logo"><Wallet/></div><p className="eyebrow">FINANZE PERSONALI · CLOUD</p><h1>Configurazione<br/>necessaria.</h1><p>Imposta le variabili VITE_SUPABASE_URL e VITE_SUPABASE_ANON_KEY nell'ambiente Vercel. Non usare mai la service role key nel frontend.</p></div></main>
  if(!authReady)return <main className="setup"><div className="setup-card">Caricamento sessione…</div></main>
  if(resetPasswordMode)return <main className="setup"><form className="setup-card" onSubmit={saveNewPassword}><div className="logo"><Wallet/></div><p className="eyebrow">FINANZE PERSONALI · CLOUD</p><h1>Nuova password.</h1><p>Inserisci la nuova password per il tuo account.</p><label>Nuova password</label><input type="password" required minLength={8} autoComplete="new-password" value={password} onChange={e=>setPassword(e.target.value)} placeholder="Almeno 8 caratteri"/><button className="primary full" disabled={busy}>{busy?'Salvataggio…':'Salva nuova password'}</button>{error&&<p className="error">{error}</p>}</form></main>
  if(!session)return <main className="setup"><form className="setup-card" onSubmit={login}><div className="logo"><Wallet/></div><p className="eyebrow">FINANZE PERSONALI · CLOUD</p><h1>{authMode==='login'?<>Bentornato<br/>nel tuo spazio.</>:<>Crea il tuo<br/>account.</>}</h1><p>{authMode==='login'?'Accedi con la tua email e la tua password.':'Registrati con email e password. Ti chiederemo di confermare il tuo indirizzo email.'}</p><div className="auth-switch"><button type="button" className={authMode==='login'?'active':''} onClick={()=>{setAuthMode('login');setError('');setAuthMessage('')}}>Accedi</button><button type="button" className={authMode==='signup'?'active':''} onClick={()=>{setAuthMode('signup');setError('');setAuthMessage('')}}>Crea account</button></div><label>Email</label><input type="email" required autoComplete="email" value={email} onChange={e=>setEmail(e.target.value)} placeholder="nome@email.com"/><label>Password</label><input type="password" required minLength={8} autoComplete={authMode==='login'?'current-password':'new-password'} value={password} onChange={e=>setPassword(e.target.value)} placeholder="Almeno 8 caratteri"/>{authMode==='login'&&<button type="button" className="auth-link" onClick={()=>void resetPassword()} disabled={busy}>Password dimenticata?</button>}<button className="primary full" disabled={busy}>{busy?(authMode==='login'?'Accesso…':'Creazione account…'):(authMode==='login'?'Accedi':'Crea account')}</button>{authMode==='login'&&passkeySupported&&<><div className="auth-divider"><span>oppure</span></div><button type="button" className="secondary full passkey-login" onClick={()=>void loginWithPasskey()} disabled={busy}><BioIcon size={18}/> Accedi con {bioLabel}</button></>}{authMessage&&<p className="success">{authMessage}</p>}{error&&<p className="error">{error}</p>}<p className="muted auth-footnote">La password viene gestita in modo sicuro da Supabase. Non viene salvata in chiaro.</p><InstallCard/></form></main>

  return <main className="app">
    <header className="app-header"><div className="brand"><div className="logo small"><Wallet/></div><div><b>Finanze Personali</b><span>Il tuo quadro finanziario</span></div></div><div className="header-actions"><label className="currency-setting">Mostra in<select aria-label="Valuta dei riepiloghi" value={displayCurrency} onChange={event=>setDisplayCurrency(event.target.value as Currency)}><option value="EUR">EUR €</option><option value="USD">USD $</option></select></label><div className="cloud-pill"><span/>{loading?'Aggiornamento dati…':'Sincronizzato sul cloud'}</div><button className="icon-btn" onClick={()=>setShowAccentPicker(true)} title="Personalizza colore" aria-label="Personalizza colore d’accento"><Palette size={17}/></button><button className="icon-btn" onClick={backupJson} title="Scarica backup dati" aria-label="Scarica backup dati"><Download size={17}/></button><button className="icon-btn" onClick={()=>void loadAll()} title="Aggiorna" aria-label="Aggiorna dati"><RefreshCw size={17}/></button><button className="icon-btn" onClick={()=>void logout()} title="Esci" aria-label="Esci dall’account"><LogOut size={17}/></button></div></header>
    {currencyRate&&<p className="currency-note">Cambio indicativo {currencyRate.date}: 1 EUR = {currencyRate.eurToUsd.toFixed(4)} USD · Fonte: Frankfurter (tassi di riferimento)</p>}
    {rateMessage&&<div className="notice-banner" role="status">{rateMessage}</div>}
    <InstallCard />
    <nav className="main-nav">{nav.map(([id,label,Icon])=><button key={id} className={tab===id?'active':''} onClick={()=>{setTab(id);setError('');setNotice('')}}><Icon size={16}/>{label}</button>)}</nav>
    {error&&<div className="error-banner" role="alert">{error}</div>}
    {notice&&<div className="notice-banner"><CheckCircle2 size={16}/>{notice}<button onClick={()=>setNotice('')} aria-label="Chiudi"><X size={15}/></button></div>}

    {tab==='overview'&&<><section className="welcome"><div><p className="eyebrow">PANORAMICA</p><h1>Buonasera.</h1><p className="muted">Ecco la situazione dei tuoi movimenti.</p></div><span className="cloud-status">Dati sincronizzati</span></section>
      <div className="dashboard-month"><label>Mese di riferimento</label><input type="month" value={dashboardMonth} onChange={e=>setDashboardMonth(e.target.value||monthNow())}/></div>
      <section className="stats"><article className="stat balance"><div className="stat-head"><span>Disponibilità attuale</span><Wallet size={19}/></div><strong>{hasUnavailableFx?'—':euro(stats.balance,displayCurrency)}</strong><small>{hasUnavailableFx?'Riepilogo sospeso: manca il cambio di riferimento.':`Saldo iniziale e movimenti fino a oggi · cambio ${currencyRate?.date??'non disponibile'}`}</small></article><article className="stat"><div className="stat-head"><span>Entrate del mese</span><ArrowDownLeft className="green"/></div><strong>{hasUnavailableFx?'—':euro(stats.income,displayCurrency)}</strong><small>Movimenti registrati · {dashboardMonth}</small></article><article className="stat"><div className="stat-head"><span>Uscite del mese</span><ArrowUpRight className="red"/></div><strong>{hasUnavailableFx?'—':euro(stats.expense,displayCurrency)}</strong><small>Movimenti registrati · {dashboardMonth}</small></article></section>
      {dashboardMonth===monthNow()&&forecast&&<section className="panel forecast-panel" aria-labelledby="forecast-title">{spendingAllowance&&<div className={`spending-allowance ${spendingAllowance.amount<0?'is-negative':''}`}><div><p className="eyebrow">PER LE SPESE QUOTIDIANE</p><h2>Puoi spendere</h2><p>Fino al prossimo stipendio, previsto il {dateLabel(spendingAllowance.nextIncomeDate)}.</p></div><strong>{spendingAllowance.amount<0?`−${euro(Math.abs(spendingAllowance.amount),displayCurrency)}`:euro(spendingAllowance.amount,displayCurrency)}</strong><small>{spendingAllowance.amount<0?'Le scadenze previste superano il saldo attuale.':'Dopo aver messo da parte le uscite previste fino a quella data.'}</small></div>}<div className="forecast-heading"><div><p className="eyebrow">STIMA DI FINE MESE</p><h2 id="forecast-title">Saldo previsto a fine mese</h2><p className="muted">Dopo le ricorrenze e i movimenti futuri registrati.</p></div><strong className={forecast.endingBalance<0?'red':'green'}>{euro(forecast.endingBalance,displayCurrency)}</strong></div><div className="forecast-summary"><span>Saldo attuale <b>{euro(forecast.currentBalance,displayCurrency)}</b></span><span>Entrate previste <b className="green">+{euro(forecast.projectedIncome,displayCurrency)}</b></span><span>Uscite previste <b className="red">−{euro(forecast.projectedExpense,displayCurrency)}</b></span><span>Variazione <b className={forecast.monthlyNet<0?'red':'green'}>{forecast.monthlyNet<0?'−':'+'}{euro(Math.abs(forecast.monthlyNet),displayCurrency)}</b></span></div>{forecast.points.length>0?<><h3 className="forecast-subtitle">Come cambia il saldo alle prossime scadenze</h3><div className="forecast-list">{forecast.points.map(point=><div className="forecast-row" key={point.date}><div><b>{dateLabel(point.date)}</b><small>{point.items.map(item=>`${item.description} ${item.type==='income'?'+':'−'}${euro(item.amount,displayCurrency)}`).join(' · ')}</small></div><strong className={point.balance<0?'red':'neutral'}>{euro(point.balance,displayCurrency)}</strong></div>)}</div></>:<div className="empty small-empty">Nessuna scadenza futura per questo mese.</div>}<p className="forecast-note">La previsione considera solo le ricorrenze e i movimenti già registrati. Le spese quotidiane o non inserite non sono incluse.</p></section>}
      {budgets.length>0&&<section className="panel budget-panel" aria-labelledby="budget-title"><div className="panel-head"><div><p className="eyebrow">CONTROLLO SPESE · {dashboardMonth}</p><h2 id="budget-title">Budget del mese</h2></div><button className="text-button" onClick={()=>setTab('categories')}>Gestisci</button></div><BudgetBars rows={dashboardBudgets}/></section>}
      <section className="split-section"><div className="panel"><div className="panel-head"><div><p className="eyebrow">PATRIMONIO</p><h2>Conti</h2></div><button className="text-button" onClick={()=>setTab('accounts')}>Tutti i conti</button></div>{accounts.length===0?<div className="empty small-empty">Nessun conto. Importa il vecchio database o creane uno.</div>:accounts.map(a=><div className="account-row" key={a.id}><div className="account-icon"><WalletCards size={18}/></div><div className="grow"><b>{a.name}</b><small>Saldo iniziale {euro(Number(a.opening_balance),a.currency)}</small></div><strong>{formatAmount(Number(a.opening_balance)+transactions.filter(t=>t.occurred_on<=today()).reduce((v,t)=>v+(t.account_id===a.id?(t.type==='income'?Number(t.amount):-Number(t.amount)):0)+(t.type==='transfer'&&t.to_account_id===a.id?Number(t.amount):0),0),a.currency==='USD'?'USD':'EUR')}</strong></div>)}</div>
      <div className="panel"><div className="panel-head"><div><p className="eyebrow">IN SCADENZA</p><h2>Ricorrenze</h2></div><button className="text-button" onClick={()=>setTab('recurring')}>Gestisci</button></div>{recurring.filter(r=>r.active).slice(0,5).map(r=><div className="compact-row" key={r.id}><div><b>{r.description}</b><small>{dateLabel(r.next_due)} · {r.category??'Senza categoria'}</small></div><strong className={r.type==='income'?'green':'red'}>{r.type==='income'?'+':'−'}{formatAmount(Number(r.amount),accountCurrency(r.account_id,r.currency))}</strong></div>)}{recurring.filter(r=>r.active).length===0&&<div className="empty small-empty">Nessuna ricorrenza attiva.</div>}<button className="secondary full-width" onClick={()=>void generateDue()} disabled={busy||!recurring.some(r=>r.active&&r.next_due<=today())}>Genera movimenti ricorrenti</button></div>
      <div className="panel"><div className="panel-head"><div><p className="eyebrow">ANALISI MENSILE</p><h2>Uscite per categoria</h2></div><button className="text-button" onClick={()=>setTab('reports')}>Report</button></div>{hasUnavailableFx?<div className="empty small-empty">Riepilogo temporaneamente sospeso: il cambio online non è disponibile.</div>:dashboardCategories.length===0?<div className="empty small-empty">Nessuna uscita per {dashboardMonth}.</div>:dashboardCategories.slice(0,8).map(([name,value])=><div className="compact-row" key={name}><b>{name}</b><strong className="red">{euro(value,displayCurrency)}</strong></div>)}</div></section>
      <section className="panel recent-panel"><div className="panel-head"><div><p className="eyebrow">ULTIMA ATTIVITÀ</p><h2>Movimenti recenti</h2></div><button className="primary" onClick={()=>{newTransaction();setTab('transactions')}}><Plus size={17}/> Nuovo movimento</button></div><TransactionList rows={transactions.slice(0,6)} accounts={accounts} categories={categories} onEdit={editTransaction} onDelete={deleteTransaction} formatAmount={formatAmount}/>{transactions.length===0&&<div className="empty">Nessun movimento presente.</div>}</section>
    </>}

    {tab==='transactions'&&<section className="page-section"><div className="page-heading"><div><p className="eyebrow">REGISTRO FINANZIARIO</p><h1>Movimenti</h1><p className="muted">Registra entrate, uscite e trasferimenti tra conti.</p></div><div className="heading-actions"><button className="secondary" onClick={txCsv}><Download size={16}/> Esporta CSV</button><button className="primary" onClick={newTransaction}><Plus size={17}/> Nuovo</button></div></div>
      <div className="filter-bar"><div className="search-field"><Search size={16}/><input placeholder="Cerca descrizione o categoria" value={filters.search} onChange={e=>setFilters({...filters,search:e.target.value})}/></div><select value={filters.type} onChange={e=>setFilters({...filters,type:e.target.value})}><option value="all">Tutti i tipi</option><option value="income">Entrate</option><option value="expense">Uscite</option><option value="transfer">Giroconti</option></select><select value={filters.account} onChange={e=>setFilters({...filters,account:e.target.value})}><option value="all">Tutti i conti</option>{accounts.map(a=><option key={a.id} value={a.id}>{a.name}</option>)}</select><input type="month" value={filters.month==='all'?'':filters.month} onChange={e=>setFilters({...filters,month:e.target.value||'all'})}/><select value={filters.category} onChange={e=>setFilters({...filters,category:e.target.value})}><option value="all">Tutte le categorie</option>{categories.map(c=><option key={c.id} value={c.id}>{c.name}</option>)}{[...new Set(transactions.filter(t=>!t.category_id&&t.category).map(t=>t.category as string))].sort().map(name=><option key={`legacy:${name}`} value={`legacy:${name}`}>{name} (storica)</option>)}</select></div>
      <div className="panel list-panel"><div className="panel-head"><h2>{filtered.length} movimenti</h2><span className="muted">Filtri applicati in tempo reale</span></div>
        {filtered.length===0?<div className="empty">Nessun movimento corrisponde ai filtri selezionati.</div>:<TransactionList rows={filtered} accounts={accounts} categories={categories} onEdit={editTransaction} onDelete={deleteTransaction} formatAmount={formatAmount}/>}
      </div>
      {showTxForm&&<div className="panel form-panel"><div className="panel-head"><div><p className="eyebrow">{editingTx?'MODIFICA':'NUOVA REGISTRAZIONE'}</p><h2>{editingTx?'Modifica movimento':'Nuovo movimento'}</h2></div><button className="icon-btn" onClick={()=>{setEditingTx(null);setShowTxForm(false);setTxForm(emptyTx())}} aria-label="Chiudi modulo movimento"><X size={17}/></button></div><form onSubmit={saveTransaction} className="form-grid finance-form">
        <div className="field span-2"><label>Tipologia</label><div className="type-switch"><button type="button" className={txForm.type==='expense'?'selected':''} onClick={()=>setTxForm({...txForm,type:'expense'})}>Uscita</button><button type="button" className={txForm.type==='income'?'selected':''} onClick={()=>setTxForm({...txForm,type:'income'})}>Entrata</button><button type="button" className={txForm.type==='transfer'?'selected':''} onClick={()=>setTxForm({...txForm,type:'transfer'})}>Giroconto</button></div></div>
        <div className="field span-2"><label>Descrizione</label><input required value={txForm.description} onChange={e=>setTxForm({...txForm,description:e.target.value})} placeholder="Descrizione del movimento"/></div>
        <div className="field"><label>Importo ({txForm.account_id?accountCurrency(txForm.account_id):txForm.currency})</label><input required type="number" min="0.01" step="0.01" value={txForm.amount} onChange={e=>setTxForm({...txForm,amount:e.target.value})}/></div>
        <div className="field"><label>Data</label><input required type="date" value={txForm.occurred_on} onChange={e=>setTxForm({...txForm,occurred_on:e.target.value})}/></div>
        <div className="field"><label>Conto {txForm.type==='transfer'?'di origine':''}</label><select value={txForm.account_id} onChange={e=>{const account=accounts.find(a=>a.id===e.target.value);setTxForm({...txForm,account_id:e.target.value,currency:account?.currency==='USD'?'USD':'EUR'})}}><option value="">Nessun conto</option>{accounts.map(a=><option key={a.id} value={a.id}>{a.name} · {a.currency}</option>)}</select></div>
        {!txForm.account_id&&<div className="field"><label>Valuta del movimento</label><select value={txForm.currency} onChange={e=>setTxForm({...txForm,currency:e.target.value as Currency})}><option value="EUR">EUR · Euro</option><option value="USD">USD · Dollaro USA</option></select></div>}
        {txForm.type==='transfer'&&<div className="field"><label>Conto di destinazione</label><select value={txForm.to_account_id} onChange={e=>setTxForm({...txForm,to_account_id:e.target.value})}><option value="">Seleziona conto</option>{accounts.filter(a=>a.id!==txForm.account_id).map(a=><option key={a.id} value={a.id}>{a.name}</option>)}</select></div>}
        <div className="field"><label>Categoria</label><select value={txForm.category} onChange={e=>setTxForm({...txForm,category:e.target.value})}><option value="">Senza categoria</option>{txForm.category==='__legacy__'&&<option value="__legacy__">Valore storico: {txForm.categoryLegacy}</option>}{categories.filter(c=>c.kind==='both'||c.kind===txForm.type).map(c=><option key={c.id} value={c.id}>{c.name}</option>)}</select></div>
        <div className="field span-2"><label>Note</label><textarea rows={2} value={txForm.notes} onChange={e=>setTxForm({...txForm,notes:e.target.value})} placeholder="Note facoltative"/></div>
        <div className="field span-2 form-actions"><button className="primary" disabled={busy}>{busy?'Salvataggio…':editingTx?'Salva modifiche':'Salva movimento'}</button><button type="button" className="secondary" onClick={()=>{setEditingTx(null);setShowTxForm(false);setTxForm(emptyTx())}}>Annulla</button></div>
      </form></div>}
    </section>}

    {tab==='accounts'&&<section className="page-section"><div className="page-heading"><div><p className="eyebrow">GESTIONE LIQUIDITÀ</p><h1>Conti e portafogli</h1><p className="muted">Ogni conto mantiene un saldo iniziale e i propri movimenti.</p></div></div><div className="two-column"><div className="panel"><div className="panel-head"><h2>{editingAccount?'Modifica conto':'Nuovo conto'}</h2></div><form onSubmit={saveAccount} className="stack-form"><label>Nome conto</label><input required value={accountForm.name} onChange={e=>setAccountForm({...accountForm,name:e.target.value})} placeholder="Es. Conto corrente"/><label>Valuta del conto</label><select value={accountForm.currency} onChange={e=>setAccountForm({...accountForm,currency:e.target.value as Currency})}><option value="EUR">EUR · Euro</option><option value="USD">USD · Dollaro USA</option></select><label>Saldo iniziale ({accountForm.currency})</label><input type="number" step="0.01" value={accountForm.opening_balance} onChange={e=>setAccountForm({...accountForm,opening_balance:e.target.value})}/><label>Note</label><textarea rows={3} value={accountForm.notes} onChange={e=>setAccountForm({...accountForm,notes:e.target.value})}/><div className="form-actions"><button className="primary" disabled={busy}>{editingAccount?'Salva conto':'Crea conto'}</button>{editingAccount&&<button type="button" className="secondary" onClick={()=>{setEditingAccount(null);setAccountForm({name:'',opening_balance:'0',currency:'EUR',notes:''})}}>Annulla</button>}</div></form></div><div className="account-grid">{accounts.map(a=>{const bal=calculateAccountBalance(a.id,a.opening_balance,transactions,today());return <article className="panel account-card" key={a.id}><div className="account-card-top"><div className="account-icon"><WalletCards/></div><div className="row-actions"><button className="icon-btn" onClick={()=>{setEditingAccount(a.id);setAccountForm({name:a.name,opening_balance:String(a.opening_balance),currency:a.currency==='USD'?'USD':'EUR',notes:a.notes??''})}} aria-label={`Modifica conto ${a.name}`}><Pencil size={15}/></button><button className="icon-btn danger-btn" onClick={()=>void deleteAccount(a.id)} aria-label={`Elimina conto ${a.name}`}><Trash2 size={15}/></button></div></div><h3>{a.name} · {a.currency}</h3><strong>{formatAmount(bal,a.currency==='USD'?'USD':'EUR')}</strong><small>Saldo iniziale {euro(Number(a.opening_balance),a.currency==='USD'?'USD':'EUR')}</small>{a.notes&&<p>{a.notes}</p>}</article>})}{accounts.length===0&&<div className="empty">Non hai ancora creato conti.</div>}</div></div></section>}

    {tab==='recurring'&&<section className="page-section"><div className="page-heading"><div><p className="eyebrow">PIANIFICAZIONE</p><h1>Movimenti ricorrenti</h1><p className="muted">Regole settimanali, mensili o annuali con intervallo personalizzabile. I movimenti vengono creati quando generi le ricorrenze.</p></div><button className="primary" onClick={()=>void generateDue()} disabled={busy}><RefreshCw size={16}/> Genera ricorrenze</button></div><div className="two-column"><div className="panel"><div className="panel-head"><h2>{editingRec?'Modifica regola':'Nuova regola'}</h2></div><form onSubmit={saveRecurring} className="stack-form"><label>Descrizione</label><input required value={recForm.description} onChange={e=>setRecForm({...recForm,description:e.target.value})}/><div className="form-grid"><div className="field"><label>Importo ({recForm.account_id?accountCurrency(recForm.account_id):recForm.currency})</label><input type="number" min="0.01" step="0.01" required value={recForm.amount} onChange={e=>setRecForm({...recForm,amount:e.target.value})}/></div><div className="field"><label>Tipo</label><select value={recForm.type} onChange={e=>setRecForm({...recForm,type:e.target.value as TxType})}><option value="expense">Uscita</option><option value="income">Entrata</option><option value="transfer">Giroconto</option></select></div></div><label>Categoria</label><input value={recForm.category} onChange={e=>setRecForm({...recForm,category:e.target.value})}/><label>Conto</label><select value={recForm.account_id} onChange={e=>{const account=accounts.find(a=>a.id===e.target.value);setRecForm({...recForm,account_id:e.target.value,currency:account?.currency==='USD'?'USD':'EUR'})}}><option value="">Nessun conto</option>{accounts.map(a=><option key={a.id} value={a.id}>{a.name} · {a.currency}</option>)}</select>{!recForm.account_id&&<><label>Valuta del movimento ricorrente</label><select value={recForm.currency} onChange={e=>setRecForm({...recForm,currency:e.target.value as Currency})}><option value="EUR">EUR · Euro</option><option value="USD">USD · Dollaro USA</option></select></>}{recForm.type==='transfer'&&<><label>Conto destinazione</label><select value={recForm.to_account_id} onChange={e=>setRecForm({...recForm,to_account_id:e.target.value})}><option value="">Seleziona</option>{accounts.filter(a=>a.id!==recForm.account_id).map(a=><option key={a.id} value={a.id}>{a.name}</option>)}</select></>}<div className="form-grid"><div className="field"><label>Frequenza</label><select value={recForm.frequency} onChange={e=>setRecForm({...recForm,frequency:e.target.value as Recurring['frequency']})}><option value="weekly">Settimanale</option><option value="monthly">Mensile</option><option value="yearly">Annuale</option></select></div><div className="field"><label>{recForm.frequency==='weekly'?'Ogni quante settimane?':recForm.frequency==='monthly'?'Ogni quanti mesi?':'Ogni quanti anni?'}</label><input type="number" min="1" max="999" step="1" required value={recForm.interval_count} onChange={e=>setRecForm({...recForm,interval_count:e.target.value})}/></div></div><div className="field"><label>Prossima ricorrenza</label><input type="date" required value={recForm.next_due} onChange={e=>setRecForm({...recForm,next_due:e.target.value})}/></div><div className="form-grid">{recForm.frequency!=='weekly'&&<div className="field"><label>Giorno del mese</label><input type="number" min="1" max="31" value={recForm.day_of_month} onChange={e=>setRecForm({...recForm,day_of_month:Number(e.target.value)})}/></div>}<div className="field"><label>Fine (facoltativa)</label><input type="date" value={recForm.end_date} onChange={e=>setRecForm({...recForm,end_date:e.target.value})}/></div></div><label className="check-label"><input type="checkbox" checked={recForm.active} onChange={e=>setRecForm({...recForm,active:e.target.checked})}/> Regola attiva</label><div className="form-actions"><button className="primary" disabled={busy}>{editingRec?'Salva regola':'Crea ricorrenza'}</button>{editingRec&&<button type="button" className="secondary" onClick={()=>{setEditingRec(null);setRecForm(emptyRecurring())}}>Annulla</button>}</div></form></div><div className="panel"><div className="panel-head"><h2>Regole configurate ({recurring.length})</h2></div>{recurring.map(r=><div className="management-row" key={r.id}><div className="grow"><b>{r.description}</b><small>{kindLabel(r.type)} · {r.frequency==='weekly'?`Ogni ${r.interval_count??1} settiman${(r.interval_count??1)===1?'a':'e'}`:r.frequency==='monthly'?`Ogni ${r.interval_count??1} mes${(r.interval_count??1)===1?'e':'i'}`:`Ogni ${r.interval_count??1} ann${(r.interval_count??1)===1?'o':'i'}`} · Prossima ricorrenza: {dateLabel(r.next_due)}</small><small>{r.category??'Senza categoria'} · {accounts.find(a=>a.id===r.account_id)?.name??'Nessun conto'}</small></div><strong className={r.type==='income'?'green':'red'}>{formatAmount(Number(r.amount),accountCurrency(r.account_id,r.currency))}</strong><div className="row-actions"><button className="icon-btn" onClick={()=>editRecurring(r)} aria-label={`Modifica ricorrenza ${r.description}`}><Pencil size={15}/></button><button className="icon-btn danger-btn" onClick={()=>void deleteRecurring(r.id)} aria-label={`Elimina ricorrenza ${r.description}`}><Trash2 size={15}/></button></div></div>)}{recurring.length===0&&<div className="empty">Nessuna ricorrenza configurata.</div>}</div></div></section>}

    {tab==='goals'&&<section className="page-section"><div className="page-heading"><div><p className="eyebrow">RISPARMIO</p><h1>Obiettivi</h1><p className="muted">Monitora i traguardi e l'avanzamento dei risparmi.</p></div></div><div className="two-column"><div className="panel"><div className="panel-head"><h2>{editingGoal?'Modifica obiettivo':'Nuovo obiettivo'}</h2></div><form onSubmit={saveGoal} className="stack-form"><label>Nome</label><input required value={goalForm.name} onChange={e=>setGoalForm({...goalForm,name:e.target.value})} placeholder="Es. Fondo emergenza"/><label>Valuta obiettivo</label><select value={goalForm.currency} onChange={e=>setGoalForm({...goalForm,currency:e.target.value as Currency})}><option value="EUR">EUR · Euro</option><option value="USD">USD · Dollaro USA</option></select><div className="form-grid"><div className="field"><label>Importo obiettivo ({goalForm.currency})</label><input required type="number" min="0.01" step="0.01" value={goalForm.target_amount} onChange={e=>setGoalForm({...goalForm,target_amount:e.target.value})}/></div><div className="field"><label>Già risparmiato ({goalForm.currency})</label><input type="number" min="0" step="0.01" value={goalForm.current_amount} onChange={e=>setGoalForm({...goalForm,current_amount:e.target.value})}/></div></div><label>Data obiettivo</label><input type="date" value={goalForm.target_date} onChange={e=>setGoalForm({...goalForm,target_date:e.target.value})}/><label>Note</label><textarea rows={3} value={goalForm.notes} onChange={e=>setGoalForm({...goalForm,notes:e.target.value})}/><div className="form-actions"><button className="primary" disabled={busy}>{editingGoal?'Salva obiettivo':'Crea obiettivo'}</button>{editingGoal&&<button type="button" className="secondary" onClick={()=>{setEditingGoal(null);setGoalForm(emptyGoal())}}>Annulla</button>}</div></form></div><div className="goal-list">{goals.map(g=>{const pct=Math.min(100,Math.max(0,Number(g.current_amount)/Number(g.target_amount)*100));return <article className="panel goal-card" key={g.id}><div className="panel-head"><div><p className="eyebrow">OBIETTIVO</p><h2>{g.name}</h2></div><div className="row-actions"><button className="icon-btn" onClick={()=>editGoal(g)} title="Modifica" aria-label={`Modifica obiettivo ${g.name}`}><Pencil size={15}/></button><button className="icon-btn" onClick={event=>addGoalSaving(g,event.currentTarget)} title="Aggiungi quota" aria-label={`Aggiungi quota a ${g.name}`}><Plus size={15}/></button><button className="icon-btn danger-btn" onClick={()=>void deleteGoal(g.id)} title="Elimina" aria-label={`Elimina obiettivo ${g.name}`}><Trash2 size={15}/></button></div></div><div className="goal-amounts"><strong>{formatAmount(Number(g.current_amount),g.currency??'EUR')}</strong><span>di {formatAmount(Number(g.target_amount),g.currency??'EUR')}</span></div><div className="progress"><span style={{width:pct+'%'}}/></div><div className="goal-foot"><span>{pct.toFixed(0)}% completato</span><span>{g.target_date?dateLabel(g.target_date):'Senza scadenza'}</span></div>{g.notes&&<p className="muted">{g.notes}</p>}</article>})}{goals.length===0&&<div className="empty">Nessun obiettivo di risparmio. Creane uno per iniziare.</div>}</div></div></section>}

    {tab==='calendar'&&<section className="page-section"><div className="page-heading"><div><p className="eyebrow">PIANIFICAZIONE</p><h1>Scadenze e calendario</h1><p className="muted">Movimenti registrati e scadenze ricorrenti previste nel mese selezionato.</p></div><div className="month-picker"><CalendarDays size={17}/><input type="month" aria-label="Mese da visualizzare" value={calendarMonth} onChange={e=>setCalendarMonth(e.target.value||monthNow())}/></div></div><div className="panel list-panel"><div className="panel-head"><h2>{calendarTransactions.length} movimenti registrati · {scheduledOccurrences.length} scadenze programmate</h2><button className="secondary" onClick={()=>setTab('transactions')}>Apri registro</button></div>{calendarTransactions.length>0&&<TransactionList rows={calendarTransactions.sort((a,b)=>a.occurred_on.localeCompare(b.occurred_on))} accounts={accounts} categories={categories} onEdit={editTransaction} onDelete={deleteTransaction} formatAmount={formatAmount}/>}{scheduledOccurrences.length>0&&<ScheduledRecurringList rows={scheduledOccurrences} accounts={accounts} formatAmount={formatAmount}/>}{calendarTransactions.length===0&&scheduledOccurrences.length===0&&<div className="empty">Nessun movimento o scadenza programmata questo mese.</div>}</div></section>}

    {tab==='reports'&&<section className="page-section"><div className="page-heading"><div><p className="eyebrow">ANALISI</p><h1>Report</h1><p className="muted">Riepilogo mensile delle entrate, uscite e categorie.</p></div><div className="month-picker"><CalendarDays size={17}/><input type="month" value={reportMonth} onChange={e=>setReportMonth(e.target.value)}/></div></div><section className="stats report-stats"><article className="stat"><div className="stat-head">Entrate del mese</div><strong className="green">{hasUnavailableFx?'—':euro(reportIncome,displayCurrency)}</strong></article><article className="stat"><div className="stat-head">Uscite del mese</div><strong className="red">{hasUnavailableFx?'—':euro(reportExpense,displayCurrency)}</strong></article><article className="stat balance"><div className="stat-head">Differenza</div><strong>{hasUnavailableFx?'—':euro(reportIncome-reportExpense,displayCurrency)}</strong></article></section><div className="panel report-panel"><div className="panel-head"><h2>Saldo per categoria</h2><span className="muted">Entrate positive, uscite negative</span></div>{hasUnavailableFx?<div className="empty">Report temporaneamente sospeso: il cambio online non è disponibile.</div>:categoryTotals.length===0?<div className="empty">Nessun dato per questo mese.</div>:categoryTotals.map(([name,total])=><div className="bar-row" key={name}><div className="bar-label"><b>{name}</b><strong className={total>=0?'green':'red'}>{euro(total,displayCurrency)}</strong></div><div className="bar-track"><span className={total>=0?'positive':'negative'} style={{width:Math.max(2,Math.abs(total)/Math.max(1,...categoryTotals.map(x=>Math.abs(x[1])))*100)+'%'}}/></div></div>)}</div>
      <div className="trend-heading"><p className="eyebrow">ANDAMENTO</p><h2>Ultimi 12 mesi fino a {monthLabel(trendEnd)}</h2><p className="muted">Importi in {displayCurrency}. Passa il mouse o usa le frecce sui grafici per leggere i valori.</p></div>
      {hasUnavailableFx?<div className="panel empty">Grafici temporaneamente sospesi: il cambio online non è disponibile per convertire tutte le valute.</div>:<>
        <div className="panel trend-panel"><div className="panel-head"><div><h2>Saldo a fine mese</h2><p className="muted">Saldi iniziali dei conti più i movimenti registrati fino all’ultimo giorno del mese.</p></div></div><BalanceTrendChart rows={trendBalances} currency={displayCurrency}/></div>
        <div className="panel trend-panel"><div className="panel-head"><div><h2>Entrate e uscite</h2><p className="muted">Totale per mese, giroconti esclusi.</p></div></div><IncomeExpenseChart rows={trendTotals} currency={displayCurrency}/></div>
        <div className="panel trend-panel"><div className="panel-head"><div><h2>Uscite per categoria</h2><p className="muted">{monthLabel(trendEnd)} rispetto a {monthLabel(previousMonth(trendEnd))}.</p></div></div>{trendCategories.length===0?<div className="empty small-empty">Nessuna uscita in questi due mesi.</div>:<CategoryComparisonChart rows={trendCategories} month={trendEnd} previous={previousMonth(trendEnd)} currency={displayCurrency}/>}</div>
      </>}</section>}

    {tab==='categories'&&<section className="page-section"><div className="page-heading"><div><p className="eyebrow">ORGANIZZAZIONE</p><h1>Categorie</h1><p className="muted">Le categorie possono essere assegnate ai movimenti. La personalizzazione di colori e icone non è ancora disponibile.</p></div></div><div className="two-column"><div className="panel"><div className="panel-head"><h2>Nuova categoria</h2></div><form className="stack-form" onSubmit={addCategory}><label>Nome</label><input required value={categoryForm.name} onChange={e=>setCategoryForm({...categoryForm,name:e.target.value})} placeholder="Es. Trasporti"/><label>Ambito</label><select value={categoryForm.kind} onChange={e=>setCategoryForm({...categoryForm,kind:e.target.value})}><option value="both">Entrate e uscite</option><option value="income">Entrate</option><option value="expense">Uscite</option><option value="transfer">Giroconti</option></select><button className="primary">Aggiungi categoria</button></form></div><div className="panel"><div className="panel-head"><h2>Categorie disponibili ({categories.length})</h2></div><div className="category-list">{categories.map(c=><div className="management-row" key={c.id}><span className="category-dot" style={{background:c.color}}/><div className="grow"><b>{c.name}</b><small>{c.kind==='both'?'Entrate e uscite':c.kind==='income'?'Entrate':c.kind==='expense'?'Uscite':'Giroconti'}</small></div><button className="icon-btn danger-btn" onClick={()=>void deleteCategory(c.id)} aria-label={`Elimina categoria ${c.name}`}><Trash2 size={15}/></button></div>)}{categories.length===0&&<div className="empty">Le categorie compariranno qui quando ne creerai una o importerai il database.</div>}</div></div></div>
      <div className="two-column budget-manage"><div className="panel"><div className="panel-head"><div><p className="eyebrow">CONTROLLO SPESE</p><h2>{editingBudget?'Modifica budget':'Nuovo budget mensile'}</h2></div></div><form className="stack-form" onSubmit={saveBudget}><label htmlFor="budget-category">Categoria di uscita</label><select id="budget-category" value={budgetForm.category_id} disabled={!!editingBudget} onChange={e=>setBudgetForm({...budgetForm,category_id:e.target.value})}><option value="">Scegli una categoria</option>{budgetCategories.filter(c=>c.id===budgetForm.category_id||!budgets.some(b=>b.category_id===c.id)).map(c=><option key={c.id} value={c.id}>{c.name}</option>)}</select><div className="form-grid"><div className="field"><label htmlFor="budget-amount">Limite mensile</label><input id="budget-amount" type="text" inputMode="decimal" autoComplete="off" placeholder="Es. 300" value={budgetForm.amount} onChange={e=>setBudgetForm({...budgetForm,amount:e.target.value})}/></div><div className="field"><label htmlFor="budget-currency">Valuta</label><select id="budget-currency" value={budgetForm.currency} onChange={e=>setBudgetForm({...budgetForm,currency:e.target.value as Currency})}><option value="EUR">EUR · Euro</option><option value="USD">USD · Dollaro USA</option></select></div></div><p className="muted budget-note">Il limite vale per ogni mese. La barra diventa arancione all’80% e rossa quando lo superi.</p><div className="form-actions"><button className="primary" disabled={busy||budgetCategories.length===0}>{editingBudget?'Salva budget':'Crea budget'}</button>{editingBudget&&<button type="button" className="secondary" onClick={()=>{setEditingBudget(null);setBudgetForm(emptyBudget())}}>Annulla</button>}</div>{budgetCategories.length===0&&<p className="muted">Crea prima una categoria di uscita.</p>}</form></div>
      <div className="panel"><div className="panel-head"><div><p className="eyebrow">MESE CORRENTE</p><h2>Budget attivi ({budgets.length})</h2></div></div>{currentBudgets.length===0?<div className="empty small-empty">Nessun budget. Creane uno per tenere sotto controllo una categoria di spesa.</div>:<BudgetBars rows={currentBudgets} onEdit={editBudget} onDelete={deleteBudget}/>}</div></div></section>}

    {tab==='import'&&<section className="page-section"><div className="page-heading"><div><p className="eyebrow">IMPORTAZIONE</p><h1>Importa dati</h1><p className="muted">Movimenti dall’estratto conto della banca, oppure tutti i dati dal vecchio programma desktop.</p></div></div><StatementImport key={accounts.map(a=>a.id).join()} userId={session.user.id} accounts={accounts} categories={categories} transactions={transactions} onImported={async message=>{setNotice(message);await loadAll()}}/><h2 className="import-subtitle">Database del programma desktop</h2><div className="import-layout"><div className="panel import-drop"><div className="import-icon"><FileUp size={26}/></div><h2>Seleziona il database SQLite</h2><p>File supportati: .db, .sqlite, .sqlite3. Il file viene letto localmente nel browser e non viene caricato su GitHub.</p><label className="file-button">Scegli file<input type="file" accept=".db,.sqlite,.sqlite3,application/octet-stream" onChange={inspectFile} hidden/></label>{importBusy&&<p className="muted">Analisi o importazione in corso…</p>}{importFileName&&<p className="file-name">{importFileName}</p>}</div>
      {importPreview&&<div className="panel import-summary"><div className="panel-head"><div><p className="eyebrow">ANTEPRIMA LOCALE</p><h2>Dati riconosciuti</h2></div><span className="safe-pill"><CheckCircle2 size={14}/> Pronto</span></div><div className="import-counts">{Object.entries(importPreview.counts).map(([k,v])=><div key={k}><strong>{v}</strong><span>{{accounts:'Conti',transactions:'Movimenti',recurring:'Ricorrenze',goals:'Obiettivi'}[k as keyof ImportPreview['counts']]}</span></div>)}</div><div className="summary-detail"><div><span>Conti</span><b>{importPreview.accountNames.join(', ')||'Nessuno'}</b></div><div><span>Categorie</span><b>{importPreview.categories.join(', ')||'Nessuna'}</b></div><div><span>Periodo movimenti</span><b>{importPreview.dateRange.from?dateLabel(importPreview.dateRange.from)+' – '+dateLabel(importPreview.dateRange.to!):'Nessuno'}</b></div><div><span>Entrate riconosciute</span><b>{euro(importPreview.totalIncome)}</b></div><div><span>Uscite riconosciute</span><b>{euro(importPreview.totalExpense)}</b></div><div><span>Giroconti</span><b>{importPreview.transferCount}</b></div></div><p className="fingerprint">SHA-256: {importPreview.fingerprint}</p><button className="primary full-width" onClick={()=>void runImport()} disabled={importBusy}>Importa nel mio account</button></div>}
      {importResult&&<div className="panel import-summary"><div className="panel-head"><h2><CheckCircle2 className="green"/> Importazione completata</h2></div><div className="import-counts"><div><strong>{importResult.accounts}</strong><span>Conti nuovi</span></div><div><strong>{importResult.transactions}</strong><span>Movimenti nuovi</span></div><div><strong>{importResult.recurring}</strong><span>Ricorrenze nuove</span></div><div><strong>{importResult.goals}</strong><span>Obiettivi nuovi</span></div><div><strong>{importResult.skipped}</strong><span>Già importati / riutilizzati</span></div></div><p className="muted">L'importazione è associata al tuo account. Se ripeti lo stesso caricamento, gli elementi già mappati vengono saltati.</p></div>}
    </div><div className="notice-card"><b>Come funziona la migrazione</b><p>Il database viene analizzato nel browser tramite SQLite/WASM. Soltanto i record riconosciuti vengono inviati alla funzione SQL autenticata; l'importazione conserva gli ID originali in una mappa, rimonta i collegamenti ai conti e alle ricorrenze e può essere ripetuta senza duplicare i record. Il database originale sul computer non viene modificato.</p></div></section>}
    {tab==='settings'&&<section className="page-section"><div className="page-heading"><div><p className="eyebrow">ACCOUNT E SICUREZZA</p><h1>Impostazioni</h1><p className="muted">Account collegato: <b>{session.user.email}</b></p></div></div>
      <div className="two-column"><div className="panel"><div className="panel-head"><div><p className="eyebrow">ACCESSO RAPIDO</p><h2>Accesso biometrico</h2></div><span className="settings-icon"><BioIcon size={22}/></span></div>
        <p className="muted">Accedi senza password usando {bioLabel}. Il riconoscimento avviene sul dispositivo: impronte e dati del volto non vengono mai inviati all’app o al server. Email e password restano sempre utilizzabili.</p>
        {!passkeySupported?<div className="notice-card"><b>Non disponibile</b><p>Questo browser non supporta l’accesso biometrico. Su iPhone usa Safari, su Android Chrome, aggiornati all’ultima versione.</p></div>
        :<>{platformAuthenticator===false&&<div className="notice-card"><b>Nessun sensore rilevato</b><p>Questo dispositivo non sembra avere Face ID, impronta o Windows Hello attivi. Puoi comunque provare: il browser potrebbe proporti di usare il telefono o una chiave di sicurezza.</p></div>}
          <button className="primary full-width" onClick={()=>void enablePasskey()} disabled={passkeyBusy}><BioIcon size={17}/> {passkeyBusy?'Attivazione…':`Attiva ${bioLabel} su questo dispositivo`}</button></>}
      </div>
      <div className="panel"><div className="panel-head"><div><p className="eyebrow">DISPOSITIVI</p><h2>Dispositivi abilitati ({passkeys.length})</h2></div><button className="icon-btn" onClick={()=>void loadPasskeys()} disabled={passkeysLoading} title="Aggiorna elenco" aria-label="Aggiorna elenco dispositivi"><RefreshCw size={15}/></button></div>
        {passkeysLoading&&passkeys.length===0?<div className="empty small-empty">Caricamento…</div>
        :passkeys.length===0?<div className="empty small-empty">Nessun dispositivo abilitato. Attiva l’accesso biometrico su questo dispositivo per iniziare.</div>
        :passkeys.map(p=><div className="management-row" key={p.id}><div className="account-icon"><ShieldCheck size={18}/></div><div className="grow"><b>{p.friendly_name||'Passkey'}</b><small>Attivato il {formatPasskeyDate(p.created_at)}</small><small>Ultimo accesso: {formatPasskeyDate(p.last_used_at)}</small></div><button className="icon-btn danger-btn" onClick={()=>void removePasskey(p)} disabled={passkeyBusy} aria-label={`Rimuovi dispositivo ${p.friendly_name||'passkey'}`}><Trash2 size={15}/></button></div>)}
      </div></div></section>}
    {goalSaving&&<div className="dialog-backdrop"><section ref={goalSavingDialog} className="dialog-card" role="dialog" aria-modal="true" aria-labelledby="goal-saving-title"><div className="panel-head"><div><p className="eyebrow">OBIETTIVO</p><h2 id="goal-saving-title">Aggiungi una quota</h2></div><button type="button" className="icon-btn" aria-label="Chiudi finestra aggiunta quota" onClick={()=>{if(!busy){setGoalSaving(null);setGoalSavingError('')}}}><X size={17}/></button></div><p className="muted">Aggiungi un importo a “{goalSaving.name}”.</p><form className="stack-form" onSubmit={saveGoalSaving}><label htmlFor="goal-saving-amount">Importo ({goalSaving.currency??'EUR'})</label><input id="goal-saving-amount" ref={goalSavingInput} type="text" inputMode="decimal" autoComplete="off" placeholder="Es. 25,00" value={goalSavingAmount} onChange={event=>setGoalSavingAmount(event.target.value)} aria-describedby={goalSavingError?'goal-saving-error':undefined}/>{goalSavingError&&<p id="goal-saving-error" className="error" role="alert">{goalSavingError}</p>}<div className="form-actions"><button type="button" className="secondary" disabled={busy} onClick={()=>{setGoalSaving(null);setGoalSavingError('')}}>Annulla</button><button type="submit" className="primary" disabled={busy}>{busy?'Salvataggio…':'Aggiungi quota'}</button></div></form></section></div>}
    {showAccentPicker&&<AccentColorPicker value={accentColor} onClose={()=>setShowAccentPicker(false)} onApply={setAccentColor}/>}
    <footer>Finanze Personali Cloud · I tuoi dati sono privati e accessibili solo dal tuo account.</footer>
  </main>
}

function TransactionList({rows,accounts,categories,onEdit,onDelete,formatAmount}:{rows:Tx[];accounts:Account[];categories:Category[];onEdit:(t:Tx)=>void;onDelete:(id:string)=>void;formatAmount:(amount:number,currency:Currency)=>string}) {
  if(rows.length===0)return <div className="empty">Nessun movimento presente.</div>
  return <div className="transaction-list">{rows.map(t=>{const category=t.category_id?categories.find(c=>c.id===t.category_id):null;const label=t.description||kindLabel(t.type);return <article className="tx" key={t.id}><div className={'tx-icon '+t.type}>{t.type==='income'?<ArrowDownLeft size={18}/>:t.type==='expense'?<ArrowUpRight size={18}/>:<ArrowLeftRight size={18}/>}</div><div className="tx-main"><b>{label}</b><span>{kindLabel(t.type)} · {dateLabel(t.occurred_on)} · {category?.name||t.category||'Senza categoria'}{t.source_label?' · '+t.source_label:''}{t.account_id?' · '+(accounts.find(a=>a.id===t.account_id)?.name??'Conto'):''}{t.to_account_id?' → '+(accounts.find(a=>a.id===t.to_account_id)?.name??'Conto'):''}</span></div><strong className={t.type==='income'?'green':t.type==='expense'?'red':'neutral'}>{t.type==='income'?'+':t.type==='expense'?'−':''}{formatAmount(Number(t.amount),accounts.find(a=>a.id===t.account_id)?.currency==='USD'?'USD':t.currency??'EUR')}</strong><div className="row-actions"><button className="icon-btn" onClick={()=>onEdit(t)} title="Modifica" aria-label={`Modifica movimento ${label}`}><Pencil size={14}/></button><button className="icon-btn danger-btn" onClick={()=>onDelete(t.id)} title="Elimina" aria-label={`Elimina movimento ${label}`}><Trash2 size={14}/></button></div></article>})}</div>
}

function ScheduledRecurringList({rows,accounts,formatAmount}:{rows:Array<{rule:Recurring;occurred_on:string}>;accounts:Account[];formatAmount:(amount:number,currency:Currency)=>string}) {
  return <div className="scheduled-list"><h3>Scadenze programmate</h3>{rows.map(({rule,occurred_on})=><article className="tx scheduled-tx" key={`${rule.id}-${occurred_on}`}><div className={'tx-icon '+rule.type}><CalendarClock size={18}/></div><div className="tx-main"><b>{rule.description}</b><span>Programmato · {dateLabel(occurred_on)} · {rule.category||'Senza categoria'}{rule.account_id?' · '+(accounts.find(a=>a.id===rule.account_id)?.name??'Conto'):''}{rule.to_account_id?' → '+(accounts.find(a=>a.id===rule.to_account_id)?.name??'Conto'):''}</span></div><strong className={rule.type==='income'?'green':rule.type==='expense'?'red':'neutral'}>{rule.type==='income'?'+':rule.type==='expense'?'−':''}{formatAmount(Number(rule.amount),accounts.find(a=>a.id===rule.account_id)?.currency==='USD'?'USD':rule.currency??'EUR')}</strong><span className="scheduled-pill">Programmato</span></article>)}</div>
}

const hexToHsv=(hex:string):[number,number,number]=>{
  const clean=hex.replace('#','');const n=parseInt(clean,16);const r=((n>>16)&255)/255,g=((n>>8)&255)/255,b=(n&255)/255
  const max=Math.max(r,g,b),min=Math.min(r,g,b),delta=max-min
  let h=0;if(delta){if(max===r)h=60*(((g-b)/delta)%6);else if(max===g)h=60*((b-r)/delta+2);else h=60*((r-g)/delta+4)}
  return [(h+360)%360,max===0?0:delta/max,max]
}
const hsvToHex=(h:number,s:number,v:number)=>{
  const c=v*s,x=c*(1-Math.abs((h/60)%2-1)),m=v-c
  const [r,g,b]=h<60?[c,x,0]:h<120?[x,c,0]:h<180?[0,c,x]:h<240?[0,x,c]:h<300?[x,0,c]:[c,0,x]
  return '#'+[r,g,b].map(n=>Math.round((n+m)*255).toString(16).padStart(2,'0')).join('')
}
function AccentColorPicker({value,onClose,onApply}:{value:string;onClose:()=>void;onApply:(color:string)=>void}) {
  const initial=hexToHsv(value)
  const [hue,setHue]=useState(initial[0]),[saturation,setSaturation]=useState(initial[1]),[brightness,setBrightness]=useState(initial[2]),[hex,setHex]=useState(value)
  const color=hsvToHex(hue,saturation,brightness)
  const updateWheel=(event:ReactPointerEvent<HTMLDivElement>)=>{
    const rect=event.currentTarget.getBoundingClientRect(),dx=event.clientX-(rect.left+rect.width/2),dy=event.clientY-(rect.top+rect.height/2)
    setHue((Math.atan2(dy,dx)*180/Math.PI+360)%360);setSaturation(Math.min(1,Math.hypot(dx,dy)/(rect.width/2)));setHex(hsvToHex((Math.atan2(dy,dx)*180/Math.PI+360)%360,Math.min(1,Math.hypot(dx,dy)/(rect.width/2)),brightness))
  }
  const choose=(next:string)=>{const [h,s,v]=hexToHsv(next);setHue(h);setSaturation(s);setBrightness(v);setHex(next)}
  const presets=['#a6f06c','#58d6c5','#62b8ff','#8d83ff','#e875d8','#ff8a78','#ffc05f','#f3e76b','#e8edf5','#d96b87']
  return <div className="dialog-backdrop" onMouseDown={event=>{if(event.target===event.currentTarget)onClose()}}><section className="dialog-card accent-dialog" role="dialog" aria-modal="true" aria-labelledby="accent-title">
    <div className="panel-head"><div><p className="eyebrow">PERSONALIZZA</p><h2 id="accent-title">Colore d’accento</h2></div><button className="icon-btn" type="button" aria-label="Chiudi" onClick={onClose}><X size={17}/></button></div>
    <p className="muted">Scegli un colore per pulsanti, selezioni e dettagli dell’app. La scelta resta salvata su questo dispositivo.</p>
    <div className="accent-picker-layout"><div className="accent-wheel" role="slider" aria-label="Ruota per tonalità e saturazione" aria-valuetext={hex} onPointerDown={event=>{event.currentTarget.setPointerCapture(event.pointerId);updateWheel(event)}} onPointerMove={event=>{if(event.buttons===1)updateWheel(event)}}><span className="accent-wheel-marker" style={{left:`${50+Math.cos(hue*Math.PI/180)*saturation*50}%`,top:`${50+Math.sin(hue*Math.PI/180)*saturation*50}%`,background:color}}/></div><div className="accent-preview" style={{background:color,color:accentTextColor(color)}}><Palette size={20}/><b>Anteprima</b><span>Pulsanti e accenti</span></div></div>
    <label className="accent-field-label" htmlFor="accent-brightness">Luminosità</label><input id="accent-brightness" className="accent-brightness" type="range" min="0.12" max="1" step="0.01" value={brightness} style={{'--brightness-color':hsvToHex(hue,saturation,1)} as CSSProperties} onChange={event=>{const next=Number(event.target.value);setBrightness(next);setHex(hsvToHex(hue,saturation,next))}}/>
    <label className="accent-field-label" htmlFor="accent-hex">Codice colore</label><div className="accent-hex-row"><input id="accent-hex" value={hex} maxLength={7} spellCheck={false} onChange={event=>{const next=event.target.value.startsWith('#')?event.target.value:'#'+event.target.value;setHex(next);if(/^#[0-9a-fA-F]{6}$/.test(next)){const [h,s,v]=hexToHsv(next);setHue(h);setSaturation(s);setBrightness(v)}}}/><input aria-label="Apri selettore colore" type="color" value={/^#[0-9a-fA-F]{6}$/.test(hex)?hex:color} onChange={event=>choose(event.target.value)}/></div>
    <div className="accent-presets-label">Colori rapidi</div><div className="accent-presets">{presets.map(preset=><button type="button" key={preset} aria-label={`Scegli ${preset}`} title={preset} onClick={()=>choose(preset)} style={{background:preset}}/>)}</div>
    <div className="accent-actions"><button className="secondary" type="button" onClick={()=>choose('#a6f06c')}>Ripristina verde</button><button className="primary" type="button" disabled={!/^#[0-9a-fA-F]{6}$/.test(hex)} onClick={()=>{onApply(color);onClose()}}>Applica colore</button></div>
  </section></div>
}
