import type { Currency, CurrencyRate } from '../lib/currency'
import { accentTextColor } from '../lib/format'
import { fetchLatestRate, readCachedRate } from '../lib/currency'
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

  useEffect(() => {
    document.documentElement.style.setProperty('--accent', accentColor)
    document.documentElement.style.setProperty('--accent-ink', accentTextColor(accentColor))
    localStorage.setItem('finanze-personali-accent-color', accentColor)
  }, [accentColor])
  useEffect(() => {
    localStorage.setItem('finanze-personali-display-currency', displayCurrency)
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

  return {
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
