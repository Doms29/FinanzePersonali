import type { Currency } from './currency'
import type { Tx, TxType } from '../types'
import { formatCurrency } from './currency'

export const AUTH_REDIRECT_URL = 'https://finanzepersonali-domss.vercel.app'
export const euro = (n: number, currency: Currency = 'EUR') => formatCurrency(n, currency)
export const today = () => {
  const d = new Date()
  return [d.getFullYear(), String(d.getMonth() + 1).padStart(2, '0'), String(d.getDate()).padStart(2, '0')].join('-')
}
export const monthNow = () => today().slice(0, 7)
export const dateLabel = (s: string) => (s ? new Date(s + 'T12:00:00').toLocaleDateString('it-IT') : '—')
export const kindLabel = (t: TxType) => (t === 'income' ? 'Entrata' : t === 'expense' ? 'Uscita' : 'Giroconto')
/** Tipo di un movimento registrato: le rettifiche del saldo non sono vere entrate o uscite. */
export const txKindLabel = (t: Pick<Tx, 'type' | 'is_adjustment'>) =>
  t.is_adjustment ? (t.type === 'income' ? 'Rettifica in aumento' : 'Rettifica in diminuzione') : kindLabel(t.type)
export const accentTextColor = (hex: string) => {
  const channels = hex
    .slice(1)
    .match(/.{2}/g)
    ?.map(part => parseInt(part, 16) / 255) ?? [0.65, 0.94, 0.42]
  const luminance = channels
    .map(channel => (channel <= 0.04045 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4))
    .reduce((sum, channel, index) => sum + channel * [0.2126, 0.7152, 0.0722][index], 0)
  return luminance > 0.42 ? '#0b1220' : '#f8fafc'
}
export const emptyTx = () => ({
  description: '',
  amount: '',
  currency: 'EUR' as Currency,
  type: 'expense' as TxType,
  occurred_on: today(),
  category: '',
  categoryLegacy: '',
  account_id: '',
  to_account_id: '',
  notes: '',
  /** Parti del movimento diviso: category = id della categoria oppure "legacy:<nome>". Vuoto = non diviso. */
  splits: [] as { category: string; amount: string }[],
})
export const emptyGoal = () => ({
  name: '',
  target_amount: '',
  current_amount: '0',
  currency: 'EUR' as Currency,
  target_date: '',
  notes: '',
})
export const emptyRecurring = () => ({
  description: '',
  amount: '',
  currency: 'EUR' as Currency,
  type: 'expense' as TxType,
  category: '',
  account_id: '',
  to_account_id: '',
  frequency: 'monthly' as 'weekly' | 'monthly' | 'yearly',
  interval_count: '1',
  next_due: today(),
  active: true,
  day_of_month: Number(today().slice(8, 10)),
  start_date: today(),
  end_date: '',
  notes: '',
})
