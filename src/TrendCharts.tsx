import { useEffect, useRef, useState } from 'react'
import type { KeyboardEvent, PointerEvent, ReactNode } from 'react'
import { displayCurrency as formatCurrency } from './lib/currency'
import type { Currency } from './lib/currency'
import { monthLabel } from './lib/trends'
import type { CategoryComparison, MonthBalance, MonthTotals } from './lib/trends'

// Colori validati con lo script della skill dataviz sullo sfondo dei pannelli (#121d2e):
// categoriali blu/arancione (entrate/uscite), due tonalità di blu per il confronto tra mesi.
const C = {
  series1: '#338ced', series2: '#e76624',
  previous: 'var(--chart-previous)', current: 'var(--chart-current)',
  surface: 'var(--c-121d2e)', grid: 'var(--c-253247)', baseline: 'var(--c-34445c)',
  text: 'var(--c-e8edf5)', muted: 'var(--c-9eabc0)',
}
const FONT = 'system-ui, -apple-system, "Segoe UI", sans-serif'

function useWidth<T extends HTMLElement>() {
  const ref = useRef<T | null>(null)
  const [width, setWidth] = useState(0)
  useEffect(() => {
    const el = ref.current
    if (!el) return
    const update = () => setWidth(el.clientWidth)
    update()
    const observer = new ResizeObserver(update)
    observer.observe(el)
    return () => observer.disconnect()
  }, [])
  return [ref, width] as const
}

/** Tacche "pulite" per l'asse verticale. */
function niceTicks(min: number, max: number, count = 4): number[] {
  if (min === max) { max = min + 1; min = Math.min(0, min) }
  const raw = (max - min) / count
  const magnitude = 10 ** Math.floor(Math.log10(raw))
  const step = [1, 2, 2.5, 5, 10].map(f => f * magnitude).find(s => s >= raw) ?? raw
  const start = Math.floor(min / step) * step
  const ticks: number[] = []
  for (let v = start; v <= max + step * 0.001; v += step) ticks.push(Math.round(v * 100) / 100)
  if (ticks[ticks.length - 1] < max) ticks.push(ticks[ticks.length - 1] + step)
  return ticks
}

function axisMoney(value: number, currency: Currency) {
  const compact = Math.abs(value) >= 10000
  return new Intl.NumberFormat('it-IT', { style: 'currency', currency, maximumFractionDigits: compact ? 1 : 0, useGrouping: 'always', notation: compact ? 'compact' : 'standard' }).format(value)
}

function Tooltip({ x, y, width, children }: { x: number; y: number; width: number; children: ReactNode }) {
  // Il tooltip (max 240px) resta dentro il grafico: se a destra non c'è spazio va a sinistra del punto.
  const left = x + 12 + 240 > width ? Math.max(4, x - 12 - 240) : x + 12
  return <div className="chart-tooltip" style={{ left, top: Math.max(0, y - 8) }} role="status">{children}</div>
}

function TooltipRow({ color, value, label, kind = 'line' }: { color: string; value: string; label: string; kind?: 'line' | 'dot' }) {
  return <div className="chart-tooltip-row">
    <span className={`chart-key ${kind}`} style={{ background: color }} aria-hidden="true" />
    <b>{value}</b><span>{label}</span>
  </div>
}

function Legend({ items }: { items: Array<{ color: string; label: string; kind: 'rect' | 'dot' }> }) {
  return <div className="chart-legend">{items.map(item => <span key={item.label}><i className={`chart-key ${item.kind}`} style={{ background: item.color }} aria-hidden="true" />{item.label}</span>)}</div>
}

function DataTable({ caption, head, rows }: { caption: string; head: string[]; rows: string[][] }) {
  return <details className="chart-table">
    <summary>Mostra i dati in tabella</summary>
    <table><caption>{caption}</caption><thead><tr>{head.map(h => <th key={h} scope="col">{h}</th>)}</tr></thead>
      <tbody>{rows.map((r, i) => <tr key={i}>{r.map((c, j) => j === 0 ? <th key={j} scope="row">{c}</th> : <td key={j}>{c}</td>)}</tr>)}</tbody></table>
  </details>
}

/** Gestione comune di hover e tastiera: un indice selezionato per mese. */
function useIndexSelection(count: number) {
  const [index, setIndex] = useState<number | null>(null)
  const onKeyDown = (event: KeyboardEvent) => {
    if (event.key === 'ArrowRight') { event.preventDefault(); setIndex(i => Math.min(count - 1, (i ?? -1) + 1)) }
    else if (event.key === 'ArrowLeft') { event.preventDefault(); setIndex(i => Math.max(0, (i ?? count) - 1)) }
    else if (event.key === 'Escape') setIndex(null)
  }
  return { index, setIndex, onKeyDown, onFocus: () => setIndex(i => i ?? count - 1), onBlur: () => setIndex(null) }
}

/** Saldo complessivo a fine mese: una linea (serie unica, nessuna legenda). */
export function BalanceTrendChart({ rows, currency }: { rows: MonthBalance[]; currency: Currency }) {
  const [ref, width] = useWidth<HTMLDivElement>()
  const sel = useIndexSelection(rows.length)
  const height = 236, top = 14, bottom = 28, left = 64, right = 84
  const plotW = Math.max(0, width - left - right), plotH = height - top - bottom
  const values = rows.map(r => r.balance)
  const lo = Math.min(...values), hi = Math.max(...values)
  const pad = (hi - lo) * 0.08 || Math.abs(hi) * 0.1 || 1
  const ticks = niceTicks(lo > 0 && lo / Math.max(hi, 1) > 0.4 ? lo - pad : Math.min(0, lo - pad), hi + pad)
  const yMin = ticks[0], yMax = ticks[ticks.length - 1]
  const x = (i: number) => left + (rows.length === 1 ? plotW / 2 : (i / (rows.length - 1)) * plotW)
  const y = (v: number) => top + plotH - ((v - yMin) / (yMax - yMin || 1)) * plotH
  const line = rows.map((r, i) => `${i ? 'L' : 'M'}${x(i).toFixed(1)},${y(r.balance).toFixed(1)}`).join(' ')
  const area = `${line} L${x(rows.length - 1).toFixed(1)},${top + plotH} L${x(0).toFixed(1)},${top + plotH} Z`
  const labelEvery = Math.max(1, Math.ceil((rows.length * 46) / Math.max(plotW, 1)))
  const last = rows[rows.length - 1]
  const onMove = (event: PointerEvent<SVGRectElement>) => {
    const box = event.currentTarget.getBoundingClientRect()
    const ratio = (event.clientX - box.left) / Math.max(box.width, 1)
    sel.setIndex(Math.round(ratio * (rows.length - 1)))
  }
  const active = sel.index === null ? null : rows[sel.index]
  return <div className="chart" ref={ref}>
    {width > 0 && <svg width={width} height={height} role="img" aria-label={`Saldo a fine mese, da ${monthLabel(rows[0].month)} a ${monthLabel(last.month)}. Ultimo valore ${formatCurrency(last.balance, currency)}. Usa le frecce per leggere i mesi.`}
      tabIndex={0} onKeyDown={sel.onKeyDown} onFocus={sel.onFocus} onBlur={sel.onBlur} style={{ fontFamily: FONT }}>
      {ticks.map(t => <g key={t}>
        <line x1={left} x2={left + plotW} y1={y(t)} y2={y(t)} stroke={t === 0 ? C.baseline : C.grid} strokeWidth={1} />
        <text x={left - 8} y={y(t)} dy="0.32em" textAnchor="end" fill={C.muted} fontSize={11} style={{ fontVariantNumeric: 'tabular-nums' }}>{axisMoney(t, currency)}</text>
      </g>)}
      {rows.map((r, i) => i % labelEvery === (rows.length - 1) % labelEvery && <text key={r.month} x={x(i)} y={height - 8} textAnchor="middle" fill={C.muted} fontSize={11}>{monthLabel(r.month, i === 0 || r.month.endsWith('-01'))}</text>)}
      <path d={area} fill={C.series1} opacity={0.1} />
      <path d={line} fill="none" stroke={C.series1} strokeWidth={2} strokeLinejoin="round" strokeLinecap="round" />
      <circle cx={x(rows.length - 1)} cy={y(last.balance)} r={4.5} fill={C.series1} stroke={C.surface} strokeWidth={2} />
      <text x={x(rows.length - 1) + 10} y={y(last.balance)} dy="0.32em" fill={C.text} fontSize={12} fontWeight={600}>{formatCurrency(last.balance, currency)}</text>
      {sel.index !== null && <g pointerEvents="none">
        <line x1={x(sel.index)} x2={x(sel.index)} y1={top} y2={top + plotH} stroke={C.muted} strokeWidth={1} opacity={0.6} />
        <circle cx={x(sel.index)} cy={y(rows[sel.index].balance)} r={4.5} fill={C.series1} stroke={C.surface} strokeWidth={2} />
      </g>}
      <rect x={left} y={top} width={plotW} height={plotH} fill="transparent" onPointerMove={onMove} onPointerLeave={() => sel.setIndex(null)} />
    </svg>}
    {active && sel.index !== null && <Tooltip x={x(sel.index)} y={y(active.balance)} width={width}>
      <TooltipRow color={C.series1} value={formatCurrency(active.balance, currency)} label={`Saldo a fine ${monthLabel(active.month)}`} />
    </Tooltip>}
    <DataTable caption="Saldo complessivo a fine mese" head={['Mese', 'Saldo']} rows={rows.map(r => [monthLabel(r.month), formatCurrency(r.balance, currency)])} />
  </div>
}

/** Entrate e uscite per mese: colonne affiancate, due serie con legenda. */
export function IncomeExpenseChart({ rows, currency }: { rows: MonthTotals[]; currency: Currency }) {
  const [ref, width] = useWidth<HTMLDivElement>()
  const sel = useIndexSelection(rows.length)
  const height = 236, top = 14, bottom = 28, left = 64, right = 12
  const plotW = Math.max(0, width - left - right), plotH = height - top - bottom
  const ticks = niceTicks(0, Math.max(1, ...rows.flatMap(r => [r.income, r.expense])))
  const yMax = ticks[ticks.length - 1]
  const band = plotW / Math.max(rows.length, 1)
  const barW = Math.max(3, Math.min(24, (band - 10) / 2))
  const y = (v: number) => top + plotH - (v / (yMax || 1)) * plotH
  const bar = (cx: number, value: number) => {
    const h = Math.max(0, top + plotH - y(value))
    if (h <= 0) return ''
    const r = Math.min(4, h, barW / 2), x0 = cx, x1 = cx + barW, yb = top + plotH, yt = yb - h
    return `M${x0},${yb} V${yt + r} Q${x0},${yt} ${x0 + r},${yt} H${x1 - r} Q${x1},${yt} ${x1},${yt + r} V${yb} Z`
  }
  const labelEvery = Math.max(1, Math.ceil((rows.length * 46) / Math.max(plotW, 1)))
  const active = sel.index === null ? null : rows[sel.index]
  return <div className="chart" ref={ref}>
    <Legend items={[{ color: C.series1, label: 'Entrate', kind: 'rect' }, { color: C.series2, label: 'Uscite', kind: 'rect' }]} />
    {width > 0 && <svg width={width} height={height} role="img" aria-label="Entrate e uscite per mese. Usa le frecce per leggere i mesi." tabIndex={0}
      onKeyDown={sel.onKeyDown} onFocus={sel.onFocus} onBlur={sel.onBlur} style={{ fontFamily: FONT }}>
      {ticks.map(t => <g key={t}>
        <line x1={left} x2={left + plotW} y1={y(t)} y2={y(t)} stroke={t === 0 ? C.baseline : C.grid} strokeWidth={1} />
        <text x={left - 8} y={y(t)} dy="0.32em" textAnchor="end" fill={C.muted} fontSize={11} style={{ fontVariantNumeric: 'tabular-nums' }}>{axisMoney(t, currency)}</text>
      </g>)}
      {rows.map((r, i) => {
        const center = left + band * i + band / 2
        const dim = sel.index !== null && sel.index !== i
        return <g key={r.month} opacity={dim ? 0.55 : 1}>
          <path d={bar(center - barW - 1, r.income)} fill={C.series1} />
          <path d={bar(center + 1, r.expense)} fill={C.series2} />
          {i % labelEvery === (rows.length - 1) % labelEvery && <text x={center} y={height - 8} textAnchor="middle" fill={C.muted} fontSize={11}>{monthLabel(r.month, i === 0 || r.month.endsWith('-01'))}</text>}
          <rect x={left + band * i} y={top} width={band} height={plotH} fill="transparent" onPointerEnter={() => sel.setIndex(i)} onPointerLeave={() => sel.setIndex(null)} />
        </g>
      })}
    </svg>}
    {active && sel.index !== null && <Tooltip x={left + band * sel.index + band / 2} y={y(Math.max(active.income, active.expense)) + 22} width={width}>
      <div className="chart-tooltip-title">{monthLabel(active.month)}</div>
      <TooltipRow color={C.series1} value={formatCurrency(active.income, currency)} label="Entrate" />
      <TooltipRow color={C.series2} value={formatCurrency(active.expense, currency)} label="Uscite" />
      <div className="chart-tooltip-foot">Differenza {formatCurrency(active.income - active.expense, currency)}</div>
    </Tooltip>}
    <DataTable caption="Entrate e uscite per mese" head={['Mese', 'Entrate', 'Uscite', 'Differenza']}
      rows={rows.map(r => [monthLabel(r.month), formatCurrency(r.income, currency), formatCurrency(r.expense, currency), formatCurrency(r.income - r.expense, currency)])} />
  </div>
}

/** Uscite per categoria: mese selezionato contro il precedente (dumbbell, una tonalità in due gradazioni). */
export function CategoryComparisonChart({ rows, month, previous, currency }: { rows: CategoryComparison[]; month: string; previous: string; currency: Currency }) {
  const [ref, width] = useWidth<HTMLDivElement>()
  const [hover, setHover] = useState<number | null>(null)
  // Su schermi stretti il nome va sopra la riga e i punti usano tutta la larghezza.
  const compact = width < 480
  const rowH = compact ? 50 : 38, top = 8, labelW = Math.min(150, Math.max(96, width * 0.3)), valueW = 92
  const plotX = compact ? 10 : labelW + 12, plotW = Math.max(0, compact ? width - 20 : width - plotX - valueW - 8)
  const height = top + rows.length * rowH + 22
  const ticks = niceTicks(0, Math.max(1, ...rows.flatMap(r => [r.current, r.previous])), compact ? 2 : 3)
  const xMax = ticks[ticks.length - 1]
  const x = (v: number) => plotX + (v / (xMax || 1)) * plotW
  const truncate = (s: string) => s.length > 20 ? `${s.slice(0, 19)}…` : s
  const active = hover === null ? null : rows[hover]
  return <div className="chart" ref={ref}>
    <Legend items={[{ color: C.current, label: monthLabel(month), kind: 'dot' }, { color: C.previous, label: monthLabel(previous), kind: 'dot' }]} />
    {width > 0 && <svg width={width} height={height} role="group" aria-label={`Uscite per categoria, ${monthLabel(month)} rispetto a ${monthLabel(previous)}`} style={{ fontFamily: FONT }}>
      {ticks.map(t => <g key={t}>
        <line x1={x(t)} x2={x(t)} y1={top} y2={top + rows.length * rowH} stroke={t === 0 ? C.baseline : C.grid} strokeWidth={1} />
        <text x={x(t)} y={height - 6} textAnchor="middle" fill={C.muted} fontSize={11} style={{ fontVariantNumeric: 'tabular-nums' }}>{axisMoney(t, currency)}</text>
      </g>)}
      {rows.map((r, i) => {
        const rowTop = top + i * rowH
        const cy = compact ? rowTop + 34 : rowTop + rowH / 2
        const textY = compact ? rowTop + 13 : cy
        const a = x(r.previous), b = x(r.current)
        return <g key={r.category} tabIndex={0} role="img" className="chart-focusable" aria-label={`${r.category}: ${formatCurrency(r.current, currency)} in ${monthLabel(month)}, ${formatCurrency(r.previous, currency)} in ${monthLabel(previous)}`}
          onPointerEnter={() => setHover(i)} onPointerLeave={() => setHover(null)} onFocus={() => setHover(i)} onBlur={() => setHover(null)} style={{ outline: 'none' }}>
          <rect x={0} y={rowTop} width={width} height={rowH} fill={hover === i ? 'rgba(255,255,255,0.04)' : 'transparent'} rx={8} />
          <text x={compact ? plotX : labelW} y={textY} dy="0.32em" textAnchor={compact ? 'start' : 'end'} fill={C.text} fontSize={12}>{compact ? (r.category.length > 30 ? `${r.category.slice(0, 29)}…` : r.category) : truncate(r.category)}</text>
          <line x1={Math.min(a, b)} x2={Math.max(a, b)} y1={cy} y2={cy} stroke={C.baseline} strokeWidth={2} strokeLinecap="round" />
          <circle cx={a} cy={cy} r={5} fill={C.previous} stroke={C.surface} strokeWidth={2} />
          <circle cx={b} cy={cy} r={5} fill={C.current} stroke={C.surface} strokeWidth={2} />
          <text x={width - 4} y={textY} dy="0.32em" textAnchor="end" fill={C.text} fontSize={12} fontWeight={600} style={{ fontVariantNumeric: 'tabular-nums' }}>{formatCurrency(r.current, currency)}</text>
        </g>
      })}
    </svg>}
    {active && hover !== null && <Tooltip x={compact ? plotX : Math.max(x(active.current), x(active.previous))} y={top + hover * rowH + rowH} width={width}>
      <div className="chart-tooltip-title">{active.category}</div>
      <TooltipRow kind="dot" color={C.current} value={formatCurrency(active.current, currency)} label={monthLabel(month)} />
      <TooltipRow kind="dot" color={C.previous} value={formatCurrency(active.previous, currency)} label={monthLabel(previous)} />
      <div className="chart-tooltip-foot">{active.previous > 0 ? `Variazione ${active.current >= active.previous ? '+' : '−'}${Math.abs(Math.round((active.current / active.previous - 1) * 100))}%` : 'Nessuna spesa il mese precedente'}</div>
    </Tooltip>}
    <DataTable caption={`Uscite per categoria, ${monthLabel(month)} e ${monthLabel(previous)}`} head={['Categoria', monthLabel(month), monthLabel(previous)]}
      rows={rows.map(r => [r.category, formatCurrency(r.current, currency), formatCurrency(r.previous, currency)])} />
  </div>
}
