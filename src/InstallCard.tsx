import { useEffect, useState } from 'react'
import { Download, Monitor, Share2, Smartphone, X } from 'lucide-react'

type InstallPrompt = Event & {
  prompt: () => Promise<void>
  userChoice: Promise<{ outcome: 'accepted' | 'dismissed'; platform: string }>
}

type InstallPlatform = 'ios' | 'android' | 'desktop' | null
const APK_DOWNLOAD_URL = 'https://github.com/Doms29/FinanzePersonali/releases/latest/download/androidApp-release.apk'
const DESKTOP_DISMISS_KEY = 'finanze-personali-desktop-install-dismissed'

export function InstallCard() {
  const [platform, setPlatform] = useState<InstallPlatform>(null)
  const [installed, setInstalled] = useState(false)
  const [dismissed, setDismissed] = useState(false)
  const [installPrompt, setInstallPrompt] = useState<InstallPrompt | null>(null)

  useEffect(() => {
    const userAgent = navigator.userAgent
    const isIos = /iphone|ipad|ipod/i.test(userAgent)
      || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)
    const isAndroid = /android/i.test(userAgent)
    const standalone = window.matchMedia('(display-mode: standalone)').matches
      || (navigator as Navigator & { standalone?: boolean }).standalone === true

    setPlatform(isIos ? 'ios' : isAndroid ? 'android' : 'desktop')
    setInstalled(standalone)
    if (!isIos && !isAndroid) setDismissed(localStorage.getItem(DESKTOP_DISMISS_KEY) === '1')

    const onBeforeInstall = (event: Event) => {
      event.preventDefault()
      setInstallPrompt(event as InstallPrompt)
    }
    const onInstalled = () => setInstalled(true)
    window.addEventListener('beforeinstallprompt', onBeforeInstall)
    window.addEventListener('appinstalled', onInstalled)

    return () => {
      window.removeEventListener('beforeinstallprompt', onBeforeInstall)
      window.removeEventListener('appinstalled', onInstalled)
    }
  }, [])

  async function installWebApp() {
    if (!installPrompt) return
    try {
      await installPrompt.prompt()
      const choice = await installPrompt.userChoice
      if (choice.outcome === 'accepted') setInstalled(true)
    } catch {
      // Fall back to the browser's manual install instructions.
    }
    setInstallPrompt(null)
  }

  if (!platform || (platform === 'ios' && (installed || dismissed))) return null

  if (platform === 'desktop') {
    if (installed || dismissed) return null
    const dismiss = () => { localStorage.setItem(DESKTOP_DISMISS_KEY, '1'); setDismissed(true) }
    return <section className="install-card" aria-label="Installa Finanze Personali sul computer">
      <div className="install-card-heading">
        <div className="install-icon"><Monitor size={19}/></div>
        <div className="install-copy">
          <h2>Installa Finanze Personali sul computer</h2>
          <p>Si apre in una finestra sua, con l’icona nella barra delle applicazioni, e si aggiorna da sola.</p>
        </div>
        <button type="button" className="icon-btn install-dismiss" onClick={dismiss} aria-label="Nascondi suggerimento installazione"><X size={15}/></button>
      </div>
      {installPrompt
        ? <button type="button" className="primary install-action" onClick={() => void installWebApp()}><Monitor size={16}/> Installa sul computer</button>
        : <p className="install-instructions"><Download size={16}/> In Chrome o Edge clicca l’icona <b>Installa</b> a destra nella barra degli indirizzi, oppure nel menu <b>⋮</b> scegli <b>Installa Finanze Personali</b>.</p>}
    </section>
  }

  return <section className="install-card" aria-label="Installa Finanze Personali">
    <div className="install-card-heading">
      <div className="install-icon"><Smartphone size={19}/></div>
      <div className="install-copy">
        <h2>{platform === 'android' ? 'App Finanze Personali per Android' : 'Porta Finanze Personali sul telefono'}</h2>
        <p>{platform === 'android' ? 'Scarica la versione Android da installare.' : 'Aprila dalla schermata Home come un’app.'}</p>
      </div>
      {platform === 'ios' && <button type="button" className="icon-btn install-dismiss" onClick={() => setDismissed(true)} aria-label="Nascondi suggerimento installazione"><X size={15}/></button>}
    </div>

    {platform === 'ios' ? <p className="install-instructions"><Share2 size={16}/> In Safari tocca <b>Condividi</b>, poi <b>Aggiungi alla schermata Home</b>.</p> : <>
      {installed && <p className="install-instructions">Hai già installato la versione web. Il pulsante qui sotto scarica l’app Android in formato APK.</p>}
      <a className="primary install-action" href={APK_DOWNLOAD_URL}><Download size={16}/> Scarica app Android (APK)</a>
      <p className="install-apk-note">Dopo il download apri il file e conferma l’installazione. Android potrebbe chiederti di autorizzare l’installazione da questo browser.</p>
      {!installed && <>
        <p className="install-apk-note">In alternativa puoi installare la versione web, che si aggiorna automaticamente.</p>
        {installPrompt ? <button type="button" className="secondary install-action" onClick={() => void installWebApp()}><Smartphone size={16}/> Installa versione web</button> : <p className="install-instructions"><span className="install-menu-dots">⋮</span> Per la versione web, nel menu del browser scegli <b>Installa app</b> o <b>Aggiungi alla schermata Home</b>.</p>}
      </>}
    </>}
  </section>
}
