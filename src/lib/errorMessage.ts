const SESSION_ERRORS = /jwt expired|invalid refresh token|refresh token not found/i

function messageFrom(value: unknown): string | null {
  if (typeof value === 'string') return value.trim() || null
  if (value instanceof Error) return value.message.trim() || null
  if (!value || typeof value !== 'object') return null

  const record = value as Record<string, unknown>
  for (const key of ['message', 'error_description', 'error', 'details', 'hint']) {
    const candidate = record[key]
    if (typeof candidate === 'string' && candidate.trim()) return candidate.trim()
  }
  return null
}

export function errorMessage(value: unknown): string {
  const message = messageFrom(value)
  if (!message) return 'Si è verificato un errore imprevisto. Riprova.'
  if (SESSION_ERRORS.test(message)) {
    return 'La sessione è scaduta. Esci e accedi di nuovo per continuare.'
  }
  return message
}
