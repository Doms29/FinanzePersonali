import type { CSSProperties, PointerEvent as ReactPointerEvent } from 'react'
import { Palette, X } from 'lucide-react'
import { contrast } from '../lib/look'

const accentTextColor = (hex: string) => (contrast('#0b1220', hex) >= contrast('#ffffff', hex) ? '#0b1220' : '#ffffff')
import { useState } from 'react'

export const hexToHsv = (hex: string): [number, number, number] => {
  const clean = hex.replace('#', '')
  const n = parseInt(clean, 16)
  const r = ((n >> 16) & 255) / 255,
    g = ((n >> 8) & 255) / 255,
    b = (n & 255) / 255
  const max = Math.max(r, g, b),
    min = Math.min(r, g, b),
    delta = max - min
  let h = 0
  if (delta) {
    if (max === r) h = 60 * (((g - b) / delta) % 6)
    else if (max === g) h = 60 * ((b - r) / delta + 2)
    else h = 60 * ((r - g) / delta + 4)
  }
  return [(h + 360) % 360, max === 0 ? 0 : delta / max, max]
}
export const hsvToHex = (h: number, s: number, v: number) => {
  const c = v * s,
    x = c * (1 - Math.abs(((h / 60) % 2) - 1)),
    m = v - c
  const [r, g, b] =
    h < 60
      ? [c, x, 0]
      : h < 120
        ? [x, c, 0]
        : h < 180
          ? [0, c, x]
          : h < 240
            ? [0, x, c]
            : h < 300
              ? [x, 0, c]
              : [c, 0, x]
  return (
    '#' +
    [r, g, b]
      .map(n =>
        Math.round((n + m) * 255)
          .toString(16)
          .padStart(2, '0'),
      )
      .join('')
  )
}
export function AccentColorPicker({
  value,
  onClose,
  onApply,
}: {
  value: string
  onClose: () => void
  onApply: (color: string) => void
}) {
  const initial = hexToHsv(value)
  const [hue, setHue] = useState(initial[0]),
    [saturation, setSaturation] = useState(initial[1]),
    [brightness, setBrightness] = useState(initial[2]),
    [hex, setHex] = useState(value)
  const color = hsvToHex(hue, saturation, brightness)
  const updateWheel = (event: ReactPointerEvent<HTMLDivElement>) => {
    const rect = event.currentTarget.getBoundingClientRect(),
      dx = event.clientX - (rect.left + rect.width / 2),
      dy = event.clientY - (rect.top + rect.height / 2)
    setHue(((Math.atan2(dy, dx) * 180) / Math.PI + 360) % 360)
    setSaturation(Math.min(1, Math.hypot(dx, dy) / (rect.width / 2)))
    setHex(
      hsvToHex(
        ((Math.atan2(dy, dx) * 180) / Math.PI + 360) % 360,
        Math.min(1, Math.hypot(dx, dy) / (rect.width / 2)),
        brightness,
      ),
    )
  }
  const choose = (next: string) => {
    const [h, s, v] = hexToHsv(next)
    setHue(h)
    setSaturation(s)
    setBrightness(v)
    setHex(next)
  }
  const presets = [
    '#a6f06c',
    '#58d6c5',
    '#62b8ff',
    '#8d83ff',
    '#e875d8',
    '#ff8a78',
    '#ffc05f',
    '#f3e76b',
    '#e8edf5',
    '#d96b87',
  ]
  return (
    <div
      className="dialog-backdrop"
      onMouseDown={event => {
        if (event.target === event.currentTarget) onClose()
      }}
    >
      <section className="dialog-card accent-dialog" role="dialog" aria-modal="true" aria-labelledby="accent-title">
        <div className="panel-head">
          <div>
            <p className="eyebrow">PERSONALIZZA</p>
            <h2 id="accent-title">Colore d’accento</h2>
          </div>
          <button className="icon-btn" type="button" aria-label="Chiudi" onClick={onClose}>
            <X size={17} />
          </button>
        </div>
        <p className="muted">
          Scegli un colore per pulsanti, selezioni e dettagli dell’app. La scelta resta salvata su questo dispositivo.
        </p>
        <div className="accent-picker-layout">
          <div
            className="accent-wheel"
            role="slider"
            aria-label="Ruota per tonalità e saturazione"
            aria-valuetext={hex}
            onPointerDown={event => {
              event.currentTarget.setPointerCapture(event.pointerId)
              updateWheel(event)
            }}
            onPointerMove={event => {
              if (event.buttons === 1) updateWheel(event)
            }}
          >
            <span
              className="accent-wheel-marker"
              style={{
                left: `${50 + Math.cos((hue * Math.PI) / 180) * saturation * 50}%`,
                top: `${50 + Math.sin((hue * Math.PI) / 180) * saturation * 50}%`,
                background: color,
              }}
            />
          </div>
          <div className="accent-preview" style={{ background: color, color: accentTextColor(color) }}>
            <Palette size={20} />
            <b>Anteprima</b>
            <span>Pulsanti e accenti</span>
          </div>
        </div>
        <label className="accent-field-label" htmlFor="accent-brightness">
          Luminosità
        </label>
        <input
          id="accent-brightness"
          className="accent-brightness"
          type="range"
          min="0.12"
          max="1"
          step="0.01"
          value={brightness}
          style={{ '--brightness-color': hsvToHex(hue, saturation, 1) } as CSSProperties}
          onChange={event => {
            const next = Number(event.target.value)
            setBrightness(next)
            setHex(hsvToHex(hue, saturation, next))
          }}
        />
        <label className="accent-field-label" htmlFor="accent-hex">
          Codice colore
        </label>
        <div className="accent-hex-row">
          <input
            id="accent-hex"
            value={hex}
            maxLength={7}
            spellCheck={false}
            onChange={event => {
              const next = event.target.value.startsWith('#') ? event.target.value : '#' + event.target.value
              setHex(next)
              if (/^#[0-9a-fA-F]{6}$/.test(next)) {
                const [h, s, v] = hexToHsv(next)
                setHue(h)
                setSaturation(s)
                setBrightness(v)
              }
            }}
          />
          <input
            aria-label="Apri selettore colore"
            type="color"
            value={/^#[0-9a-fA-F]{6}$/.test(hex) ? hex : color}
            onChange={event => choose(event.target.value)}
          />
        </div>
        <div className="accent-presets-label">Colori rapidi</div>
        <div className="accent-presets">
          {presets.map(preset => (
            <button
              type="button"
              key={preset}
              aria-label={`Scegli ${preset}`}
              title={preset}
              onClick={() => choose(preset)}
              style={{ background: preset }}
            />
          ))}
        </div>
        <div className="accent-actions">
          <button className="secondary" type="button" onClick={() => choose('#a6f06c')}>
            Ripristina verde
          </button>
          <button
            className="primary"
            type="button"
            disabled={!/^#[0-9a-fA-F]{6}$/.test(hex)}
            onClick={() => {
              onApply(color)
              onClose()
            }}
          >
            Applica colore
          </button>
        </div>
      </section>
    </div>
  )
}
