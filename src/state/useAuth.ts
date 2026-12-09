import type { FormEvent } from 'react'
import type { PasskeyListItem, Session } from '@supabase/supabase-js'
import type { Tab } from '../types'
import type { Messages } from './useMessages'
import { AUTH_REDIRECT_URL } from '../lib/format'
import { Fingerprint, ScanFace } from 'lucide-react'
import {
  biometricLabel,
  detectDevice,
  deviceName,
  hasPlatformAuthenticator,
  isPasskeySupported,
  passkeyErrorMessage,
} from '../lib/passkeys'
import { errorMessage } from '../lib/errorMessage'
import { PWNED_PASSWORD_MESSAGE, passwordLeakCount } from '../lib/pwnedPassword'
import { supabase } from '../lib/supabase'
import { useEffect, useMemo, useState } from 'react'

/** Accesso: sessione, email e password, recupero password, passkey (Face ID / impronta). */
export function useAuth(messages: Messages, tab: Tab) {
  const { setBusy, setError, setNotice } = messages
  const [session, setSession] = useState<Session | null>(null)
  const [authReady, setAuthReady] = useState(false)
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [authMode, setAuthMode] = useState<'login' | 'signup'>('login')
  const [authMessage, setAuthMessage] = useState('')
  const [resetPasswordMode, setResetPasswordMode] = useState(false)
  const device = useMemo(() => detectDevice(navigator.userAgent, navigator.maxTouchPoints), [])
  const bioLabel = biometricLabel(device)
  const BioIcon = device === 'ios' ? ScanFace : Fingerprint
  const [passkeySupported] = useState(() => isPasskeySupported())
  const [platformAuthenticator, setPlatformAuthenticator] = useState<boolean | null>(null)
  const [passkeys, setPasskeys] = useState<PasskeyListItem[]>([])
  const [passkeysLoading, setPasskeysLoading] = useState(false)
  const [passkeyBusy, setPasskeyBusy] = useState(false)

  useEffect(() => {
    void hasPlatformAuthenticator().then(setPlatformAuthenticator)
  }, [])

  useEffect(() => {
    if (!supabase) {
      setAuthReady(true)
      return
    }
    let active = true
    supabase.auth.getSession().then(({ data }) => {
      if (active) {
        setSession(data.session)
        setAuthReady(true)
      }
    })
    const { data } = supabase.auth.onAuthStateChange((event, next) => {
      if (event === 'PASSWORD_RECOVERY') setResetPasswordMode(true)
      setSession(next)
      setAuthReady(true)
    })
    return () => {
      active = false
      data.subscription.unsubscribe()
    }
  }, [])

  async function login(e: FormEvent) {
    e.preventDefault()
    if (!supabase) return
    setBusy(true)
    setError('')
    setAuthMessage('')
    try {
      if (authMode === 'signup') {
        if (((await passwordLeakCount(password)) ?? 0) > 0) {
          setError(PWNED_PASSWORD_MESSAGE)
          return
        }
        const { data, error } = await supabase.auth.signUp({
          email: email.trim(),
          password,
          options: { emailRedirectTo: AUTH_REDIRECT_URL },
        })
        if (error) throw error
        if (data.session) setAuthMessage('Account creato. Accesso effettuato.')
        else
          setAuthMessage(
            'Account creato. Controlla la tua email e conferma l’indirizzo: dopo la conferma potrai accedere con email e password.',
          )
      } else {
        const { error } = await supabase.auth.signInWithPassword({ email: email.trim(), password })
        if (error) throw error
      }
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }
  async function resetPassword() {
    if (!supabase || !email.trim()) {
      setError('Inserisci prima il tuo indirizzo email.')
      return
    }
    setBusy(true)
    setError('')
    setAuthMessage('')
    const { error } = await supabase.auth.resetPasswordForEmail(email.trim(), { redirectTo: AUTH_REDIRECT_URL })
    if (error) setError(error.message)
    else setAuthMessage('Se l’indirizzo è registrato, riceverai un’email con il link per reimpostare la password.')
    setBusy(false)
  }
  async function saveNewPassword(e: FormEvent) {
    e.preventDefault()
    if (!supabase) return
    if (password.length < 8) {
      setError('La password deve contenere almeno 8 caratteri.')
      return
    }
    setBusy(true)
    setError('')
    if (((await passwordLeakCount(password)) ?? 0) > 0) {
      setError(PWNED_PASSWORD_MESSAGE)
      setBusy(false)
      return
    }
    const { error } = await supabase.auth.updateUser({ password })
    if (error) setError(error.message)
    else {
      setResetPasswordMode(false)
      setPassword('')
      setAuthMessage('Password aggiornata correttamente.')
    }
    setBusy(false)
  }

  async function loginWithPasskey() {
    if (!supabase) return
    setBusy(true)
    setError('')
    setAuthMessage('')
    try {
      const { error } = await supabase.auth.signInWithPasskey()
      if (error) throw error
    } catch (e) {
      setError(passkeyErrorMessage(e))
    } finally {
      setBusy(false)
    }
  }
  async function loadPasskeys() {
    if (!supabase || !session) return
    setPasskeysLoading(true)
    try {
      const { data, error } = await supabase.auth.passkey.list()
      if (error) throw error
      setPasskeys(data ?? [])
    } catch (e) {
      setError(passkeyErrorMessage(e))
    } finally {
      setPasskeysLoading(false)
    }
  }
  useEffect(() => {
    if (session && tab === 'settings') void loadPasskeys()
  }, [session, tab])
  async function enablePasskey() {
    if (!supabase || !session) return
    setPasskeyBusy(true)
    setError('')
    setNotice('')
    try {
      const { data, error } = await supabase.auth.registerPasskey()
      if (error) throw error
      const name = deviceName(device, navigator.userAgent)
      const friendly = data.friendly_name ? `${name} · ${data.friendly_name}` : name
      await supabase.auth.passkey.update({ passkeyId: data.id, friendlyName: friendly.slice(0, 120) })
      setNotice(`Accesso con ${bioLabel} attivato su questo dispositivo.`)
      await loadPasskeys()
    } catch (e) {
      setError(passkeyErrorMessage(e))
    } finally {
      setPasskeyBusy(false)
    }
  }
  async function removePasskey(item: PasskeyListItem) {
    if (!supabase) return
    if (
      !window.confirm(
        `Rimuovere l’accesso biometrico per “${item.friendly_name || 'questo dispositivo'}”? Su quel dispositivo dovrai di nuovo accedere con email e password.`,
      )
    )
      return
    setPasskeyBusy(true)
    setError('')
    setNotice('')
    try {
      const { error } = await supabase.auth.passkey.delete({ passkeyId: item.id })
      if (error) throw error
      setNotice(
        'Dispositivo rimosso. Ricorda di eliminare la passkey anche dalle impostazioni del dispositivo, se non ti serve più.',
      )
      await loadPasskeys()
    } catch (e) {
      setError(passkeyErrorMessage(e))
    } finally {
      setPasskeyBusy(false)
    }
  }

  /** Esce dall'account (i dati vengono svuotati dal coordinatore). */
  async function signOut() {
    await supabase?.auth.signOut()
    setPasskeys([])
  }

  return {
    session,
    setSession,
    authReady,
    setAuthReady,
    email,
    setEmail,
    password,
    setPassword,
    authMode,
    setAuthMode,
    authMessage,
    setAuthMessage,
    resetPasswordMode,
    setResetPasswordMode,
    device,
    bioLabel,
    BioIcon,
    passkeySupported,
    platformAuthenticator,
    setPlatformAuthenticator,
    passkeys,
    setPasskeys,
    passkeysLoading,
    setPasskeysLoading,
    passkeyBusy,
    setPasskeyBusy,
    login,
    resetPassword,
    saveNewPassword,
    loginWithPasskey,
    loadPasskeys,
    enablePasskey,
    removePasskey,
    signOut,
  }
}
