import type { ReactNode } from 'react'
import { X } from 'lucide-react'
import { useEffect, useRef } from 'react'

/** Finestra comune: il focus resta dentro, Esc chiude e alla fine si torna al pulsante di partenza. */
export function Dialog({
  title,
  busy = false,
  className = '',
  onClose,
  children,
}: {
  title: string
  busy?: boolean
  className?: string
  onClose: () => void
  children: ReactNode
}) {
  const card = useRef<HTMLElement | null>(null)
  const close = useRef(onClose)
  close.current = busy ? () => {} : onClose
  useEffect(() => {
    const trigger = document.activeElement as HTMLElement | null
    ;(card.current?.querySelector<HTMLElement>('[data-autofocus]') ?? card.current)?.focus()
    const keys = (event: KeyboardEvent) => {
      if (event.key === 'Escape') return close.current()
      if (event.key !== 'Tab') return
      const items = card.current?.querySelectorAll<HTMLElement>('button:not(:disabled), input:not(:disabled), select:not(:disabled), textarea, a[href]')
      if (!items?.length) return
      const [first, last] = [items[0], items[items.length - 1]]
      if (event.shiftKey ? document.activeElement === first : document.activeElement === last) {
        event.preventDefault()
        ;(event.shiftKey ? last : first).focus()
      }
    }
    window.addEventListener('keydown', keys)
    return () => {
      window.removeEventListener('keydown', keys)
      trigger?.focus()
    }
  }, [])
  return (
    <div className="dialog-backdrop">
      <section ref={card} className={`dialog-card ${className}`} role="dialog" aria-modal="true" aria-label={title} tabIndex={-1}>
        <div className="panel-head">
          <h2>{title}</h2>
          <button type="button" className="icon-btn" aria-label="Chiudi" disabled={busy} onClick={onClose}>
            <X size={17} />
          </button>
        </div>
        {children}
      </section>
    </div>
  )
}
