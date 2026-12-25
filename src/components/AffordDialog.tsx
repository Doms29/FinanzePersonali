import { Dialog } from './Dialog'
import { canAfford } from '../lib/moneyTools'
import { dateLabel, euro, today } from '../lib/format'
import { parseBalance } from '../lib/balanceAdjustment'
import { useFinance } from '../state/FinanceContext'
import { useState } from 'react'

/** "Me lo posso permettere?": quanto resta fino alla prossima entrata dopo una spesa. */
export function AffordDialog({ available, next, onClose }: { available: number; next: string; onClose: () => void }) {
  const { displayCurrency } = useFinance()
  const [text, setText] = useState('')
  const price = parseBalance(text)
  const result = price && price > 0 ? canAfford(available, price, today(), next) : null
  const show = (n: number) => euro(n, displayCurrency)
  return (
    <Dialog title="Me lo posso permettere?" onClose={onClose}>
      <label htmlFor="afford-price">Quanto costa?</label>
      <input id="afford-price" data-autofocus inputMode="decimal" autoComplete="off" value={text} onChange={e => setText(e.target.value)} />
      <div aria-live="polite">
        {!result ? (
          <p className="muted">
            Adesso puoi spendere {show(available)} fino al {dateLabel(next)}.
          </p>
        ) : (
          <>
            <p className={`verdict ${result.level}`}>{{ yes: 'Sì.', tight: 'Sì, ma poi devi stare attento.', no: 'Non ancora.' }[result.level]}</p>
            <p>
              {result.left < 0
                ? `Ti mancherebbero ${show(-result.left)} per arrivare al ${dateLabel(next)} con le spese già previste.`
                : `Ti resterebbero ${show(result.left)} fino al ${dateLabel(next)}: ${show(result.perDay)} al giorno.`}
            </p>
          </>
        )}
      </div>
    </Dialog>
  )
}
