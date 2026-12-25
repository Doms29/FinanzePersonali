import type { Currency, CurrencyRate } from '../lib/currency'
import { contrast, readLook, readableAccent, saveLook } from '../lib/look'
import { fetchLatestRate, hideAmounts, readCachedRate } from '../lib/currency'
import { useEffect, useState } from 'react'

/** Preferenze del dispositivo: valuta di visualizzazione, colore principale e cambio EUR/USD. */
export function usePreferences() {
  const [displayCurrency, setDisplayCurrency] = useState<Currency>(() =>
    localStorage.getItem('finanze-personali-display-currency') === 'USD' ? 'USD' : 'EUR',
  )
  const [accentColor, setAccentColor] = useState(() => {
    const saved = localStorage.getItem('finanze-personali-accent-color')
    return saved && /^#[0-9a-fA-F]{6}$/.test(saved) ? saved : '#a6f06c'
  })
  const [showAccentPicker, setShowAccentPicker] = useState(false)
  const [currencyRate, setCurrencyRate] = useState<CurrencyRate | null>(() => readCachedRate())
  const [rateMessage, setRateMessage] = useState('')

  const [look, setLook] = useState(readLook)
  const [amountsHidden, setAmountsHidden] = useState(() => {
    const saved = localStorage.getItem('finanze-personali-hide') === '1'
    hideAmounts(saved)
    return saved
  })
  const [systemDark, setSystemDark] = useState(() => matchMedia('(prefers-color-scheme: dark)').matches)
  const dark = look.mode === 'system' ? systemDark : look.mode === 'dark'

  useEffect(() => {
    const query = matchMedia('(prefers-color-scheme: dark)')
    const update = () => setSystemDark(query.matches)
    query.addEventListener('change', update)
    return () => query.removeEventListener('change', update)
  }, [])
  useEffect(() => {
    const root = document.documentElement
    // Sul tema chiaro il colore scelto si scurisce quanto basta per restare leggibile.
    const accent = readableAccent(accentColor, dark ? '#121d2e' : '#ffffff', dark)
    root.dataset.theme = dark ? 'dark' : 'light'
    root.toggleAttribute('data-oled', dark && look.oled)
    root.style.setProperty('--accent', accent)
    root.style.setProperty('--accent-soft', dark ? `color-mix(in srgb, ${accent} 72%, white)` : accent)
    root.style.setProperty('--accent-ink', contrast('#0b1220', accent) >= contrast('#ffffff', accent) ? '#0b1220' : '#ffffff')
    document.querySelector('meta[name="theme-color"]')?.setAttribute('content', dark ? (look.oled ? '#000000' : '#0b1220') : '#f3f6f4')
    localStorage.setItem('finanze-personali-accent-color', accentColor)
    saveLook(look)
  }, [accentColor, look, dark])
  function hide(value: boolean) {
    hideAmounts(value)
    localStorage.setItem('finanze-personali-hide', value ? '1' : '0')
    setAmountsHidden(value)
  }
  useEffect(() => {
    let active = true
    fetchLatestRate()
      .then(rate => {
        if (active) {
          setCurrencyRate(rate)
          setRateMessage('')
        }
      })
      .catch(() => {
        if (active)
          setRateMessage(
            'Cambio online non disponibile: se usi entrambe le valute, i riepiloghi saranno sospesi finché il tasso non sarà aggiornato.',
          )
      })
    return () => {
      active = false
    }
  }, [])

  useEffect(() => localStorage.setItem('finanze-personali-display-currency', displayCurrency), [displayCurrency])

  return {
    look,
    setLook,
    amountsHidden,
    hideAmounts: hide,
    displayCurrency,
    setDisplayCurrency,
    accentColor,
    setAccentColor,
    showAccentPicker,
    setShowAccentPicker,
    currencyRate,
    setCurrencyRate,
    rateMessage,
    setRateMessage,
  }
}

export type Preferences = ReturnType<typeof usePreferences>
