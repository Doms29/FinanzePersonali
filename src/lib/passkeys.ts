import { errorMessage } from './errorMessage.ts'

export type DeviceKind = 'ios' | 'android' | 'mac' | 'windows' | 'other'

/** Riconosce il tipo di dispositivo dallo user agent (iPadOS si presenta come Mac con touch). */
export function detectDevice(userAgent: string, maxTouchPoints = 0): DeviceKind {
  if (/iPhone|iPad|iPod/i.test(userAgent)) return 'ios'
  if (/Macintosh/i.test(userAgent) && maxTouchPoints > 1) return 'ios'
  if (/Android/i.test(userAgent)) return 'android'
  if (/Macintosh|Mac OS X/i.test(userAgent)) return 'mac'
  if (/Windows/i.test(userAgent)) return 'windows'
  return 'other'
}

/** Nome del metodo biometrico mostrato nei pulsanti. */
export function biometricLabel(device: DeviceKind): string {
  switch (device) {
    case 'ios': return 'Face ID'
    case 'android': return 'impronta o volto'
    case 'mac': return 'Touch ID'
    case 'windows': return 'Windows Hello'
    default: return 'biometria'
  }
}

/** Nome leggibile del dispositivo, usato per rinominare la passkey appena creata. */
export function deviceName(device: DeviceKind, userAgent: string): string {
  switch (device) {
    case 'ios': return /iPad/i.test(userAgent) || /Macintosh/i.test(userAgent) ? 'iPad' : 'iPhone'
    case 'android': return 'Android'
    case 'mac': return 'Mac'
    case 'windows': return 'PC Windows'
    default: return 'Dispositivo'
  }
}

export function isPasskeySupported(): boolean {
  return typeof window !== 'undefined' && typeof window.PublicKeyCredential === 'function' && !!navigator.credentials
}

/** true se il dispositivo ha un sensore integrato (Face ID, impronta, Windows Hello…). */
export async function hasPlatformAuthenticator(): Promise<boolean> {
  if (!isPasskeySupported()) return false
  try { return await PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable() }
  catch { return false }
}

const AUTH_CODES: Record<string, string> = {
  passkey_disabled: 'L’accesso biometrico non è attivo sul server. Attiva le passkey nella dashboard Supabase.',
  too_many_passkeys: 'Hai raggiunto il numero massimo di dispositivi registrati. Rimuovine uno dalle Impostazioni.',
  webauthn_credential_exists: 'Questo dispositivo è già registrato per l’accesso biometrico.',
  webauthn_credential_not_found: 'Nessun accesso biometrico trovato per questo dispositivo. Accedi con email e password e attivalo nelle Impostazioni.',
  webauthn_challenge_not_found: 'La richiesta è scaduta. Riprova.',
  webauthn_challenge_expired: 'La richiesta è scaduta. Riprova.',
  webauthn_verification_failed: 'Verifica biometrica non riuscita. Riprova oppure accedi con email e password.',
  email_not_confirmed: 'Conferma prima il tuo indirizzo email.',
  user_banned: 'Questo account è stato disattivato.',
}

const WEBAUTHN_CODES: Record<string, string> = {
  ERROR_CEREMONY_ABORTED: 'Operazione annullata.',
  ERROR_AUTHENTICATOR_PREVIOUSLY_REGISTERED: 'Questo dispositivo è già registrato per l’accesso biometrico.',
  ERROR_INVALID_DOMAIN: 'L’accesso biometrico funziona solo sull’indirizzo ufficiale dell’app.',
  ERROR_INVALID_RP_ID: 'L’accesso biometrico funziona solo sull’indirizzo ufficiale dell’app.',
  ERROR_AUTHENTICATOR_MISSING_USER_VERIFICATION_SUPPORT: 'Questo dispositivo non supporta la verifica biometrica.',
  ERROR_AUTHENTICATOR_MISSING_DISCOVERABLE_CREDENTIAL_SUPPORT: 'Questo dispositivo non supporta l’accesso biometrico senza email.',
}

/** Traduce gli errori di Supabase Auth e WebAuthn in messaggi comprensibili in italiano. */
export function passkeyErrorMessage(value: unknown): string {
  if (value && typeof value === 'object') {
    const err = value as { code?: unknown; name?: unknown; cause?: unknown }
    const code = typeof err.code === 'string' ? err.code : ''
    if (AUTH_CODES[code]) return AUTH_CODES[code]
    if (WEBAUTHN_CODES[code]) return WEBAUTHN_CODES[code]
    const cause = err.cause as { name?: unknown } | undefined
    const name = typeof cause?.name === 'string' ? cause.name : typeof err.name === 'string' ? err.name : ''
    if (name === 'NotAllowedError' || name === 'AbortError') return 'Operazione annullata o tempo scaduto. Riprova.'
    if (name === 'SecurityError') return 'L’accesso biometrico funziona solo sull’indirizzo ufficiale dell’app.'
    if (name === 'NotSupportedError') return 'Questo browser non supporta l’accesso biometrico.'
  }
  return errorMessage(value)
}

/** Data e ora brevi in italiano, o un trattino se mancanti. */
export function formatPasskeyDate(value?: string | null): string {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return '—'
  return date.toLocaleString('it-IT', { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' })
}
