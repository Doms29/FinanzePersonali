import { useState } from 'react'

/** Avvisi, errori e operazioni in corso, condivisi da tutte le aree. */
export function useMessages() {
  const [busy, setBusy] = useState(false)
  const [error, setErrorState] = useState('')
  const [notice, setNotice] = useState('')
  const setError = (message: string) => {
    setErrorState(message)
    if (message) setNotice('')
  }
  return { busy, setBusy, error, setErrorState, notice, setNotice, setError }
}

export type Messages = ReturnType<typeof useMessages>
