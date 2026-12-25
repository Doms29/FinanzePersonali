export type RecurringFrequency = 'weekly' | 'monthly' | 'yearly'

export type CalendarRecurringRule = {
  id: string
  description: string
  amount: number
  type: 'income' | 'expense' | 'transfer'
  category: string | null
  frequency: RecurringFrequency
  interval_count?: number
  next_due: string
  active: boolean
  day_of_month: number
  end_date: string | null
  /** Spesa annuale (o comunque non mensile) da mettere da parte un po' alla volta. */
  spread_monthly?: boolean | null
}

function dateFromISO(value: string): Date {
  const [year, month, day] = value.split('-').map(Number)
  return new Date(Date.UTC(year, month - 1, day, 12))
}

function isoDate(date: Date): string {
  return [date.getUTCFullYear(), String(date.getUTCMonth() + 1).padStart(2, '0'), String(date.getUTCDate()).padStart(2, '0')].join('-')
}

function daysInMonth(year: number, month: number): number {
  return new Date(Date.UTC(year, month + 1, 0, 12)).getUTCDate()
}

export function addInterval(value: string, frequency: RecurringFrequency, day: number, intervalCount = 1): string {
  const date = dateFromISO(value)
  const requestedDay = Math.max(1, Math.min(31, Math.trunc(day) || 1))
  const count = Math.max(1, Math.trunc(intervalCount) || 1)

  if (frequency === 'weekly') {
    date.setUTCDate(date.getUTCDate() + 7 * count)
    return isoDate(date)
  }

  const year = date.getUTCFullYear() + (frequency === 'yearly' ? count : 0)
  const month = date.getUTCMonth() + (frequency === 'monthly' ? count : 0)
  const normalizedYear = year + Math.floor(month / 12)
  const normalizedMonth = month % 12
  const nextDay = Math.min(requestedDay, daysInMonth(normalizedYear, normalizedMonth))
  return isoDate(new Date(Date.UTC(normalizedYear, normalizedMonth, nextDay, 12)))
}

export function recurringDatesInMonth(rule: CalendarRecurringRule, month: string): string[] {
  if (!rule.active || !/^\d{4}-(0[1-9]|1[0-2])$/.test(month) || !/^\d{4}-\d{2}-\d{2}$/.test(rule.next_due)) return []

  const [year, monthNumber] = month.split('-').map(Number)
  const firstDay = `${month}-01`
  const afterLastDay = isoDate(new Date(Date.UTC(year, monthNumber, 1, 12)))
  const occurrences: string[] = []
  let due = rule.next_due
  let steps = 0

  while (due < firstDay && steps < 1200) {
    due = addInterval(due, rule.frequency, rule.day_of_month, rule.interval_count)
    steps++
  }
  while (due < afterLastDay && (!rule.end_date || due <= rule.end_date) && steps < 1200) {
    occurrences.push(due)
    due = addInterval(due, rule.frequency, rule.day_of_month, rule.interval_count)
    steps++
  }
  return occurrences
}
