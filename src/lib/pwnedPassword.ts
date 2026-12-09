/**
 * Controllo delle password compromesse con Have I Been Pwned (Pwned Passwords, k-anonimato):
 * si invia solo l'inizio (5 caratteri) dell'impronta SHA-1, mai la password. Sostituisce la
 * "Leaked password protection" di Supabase, disponibile solo nel piano Pro.
 */
const PWNED_RANGE_URL = 'https://api.pwnedpasswords.com/range/'

export async function sha1Hex(text: string): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-1', new TextEncoder().encode(text))
  return [...new Uint8Array(digest)]
    .map(b => b.toString(16).padStart(2, '0'))
    .join('')
    .toUpperCase()
}

/** Quante volte il suffisso compare nella risposta del servizio (le righe di riempimento hanno 0). */
export function pwnedCount(rangeResponse: string, suffix: string): number {
  const wanted = suffix.toUpperCase()
  for (const line of rangeResponse.split(/\r?\n/)) {
    const [hashSuffix, count] = line.trim().split(':')
    if (hashSuffix?.toUpperCase() === wanted) return Number(count) || 0
  }
  return 0
}

/**
 * Numero di volte in cui la password compare tra quelle rubate; null se il servizio non risponde
 * (in quel caso non si blocca l'utente: il controllo è una protezione in più, non un requisito).
 */
export async function passwordLeakCount(password: string, fetcher: typeof fetch = fetch): Promise<number | null> {
  try {
    const hash = await sha1Hex(password)
    const response = await fetcher(PWNED_RANGE_URL + hash.slice(0, 5), { headers: { 'Add-Padding': 'true' } })
    if (!response.ok) return null
    return pwnedCount(await response.text(), hash.slice(5))
  } catch {
    return null
  }
}

export const PWNED_PASSWORD_MESSAGE =
  'Questa password compare in elenchi di password rubate in altri siti: scegline una diversa, che non usi altrove.'
