import { useEffect, useState } from 'react'
import { Download, Share2, Smartphone, X } from 'lucide-react'

type InstallPrompt = Event & {
  prompt: () => Promise<void>
  userChoice: Promise<{ outcome: 'accepted' | 'dismissed'; platform: string }>
}

type Release = { assets?: Array<{ name: string; browser_download_url: string }> }
type InstallPlatform = 'ios' | 'android' | null

const RELEASE_API = 'https://api.github.com/repos/Doms29/FinanzePersonali/releases/latest'

export function InstallCard() {
  const [platform, setPlatform] = useState<InstallPlatform>(null)
  const [installed, setInstalled] = useState(false)
  const [dismissed, setDismissed] = useState(false)
  const [installPrompt, setInstallPrompt] = useState<InstallPrompt | null>(null)
  const [apkUrl, setApkUrl] = useState<string | null>(null)
  const [apkChecked, setApkChecked] = useState(false)

  useEffect(() => {
    const userAgent = navigator.userAgent
    const isIos = /iphone|ipad|ipod/i.test(userAgent)
      || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)
    const isAndroid = /android/i.test(userAgent)
    const standalone = window.matchMedia('(display-mode: standalone)').matches
      || (navigator as Navigator & { standalone?: boolean }).standalone === true

    setPlatform(isIos ? 'ios' : isAndroid ? 'android' : null)
    setInstalled(standalone)

    const onBeforeInstall = (event: Event) => {
      event.preventDefault()
      setInstallPrompt(event as InstallPrompt)
    }
    const onInstalled = () => setInstalled(true)
    window.addEventListener('beforeinstallprompt', onBeforeInstall)
    window.addEventListener('appinstalled', onInstalled)

    let active = true
    if (isAndroid) {
      fetch(RELEASE_API, { headers: { Accept: 'application/vnd.github+json' } })
        .then(response => response.ok ? response.json() as Promise<Release> : null)
        .then(release => {
          if (!active) return
          const asset = release?.assets?.find(item => item.name === 'FinanzePersonali.apk')
            ?? release?.assets?.find(item => item.name.toLowerCase().endsWith('.apk'))
          setApkUrl(asset?.browser_download_url ?? null)
          setApkChecked(true)
        })
        .catch(() => { if (active) setApkChecked(true) })
    }

    return () => {
      active = false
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

  if (!platform || installed || dismissed) return null

  return <section className="install-card" aria-label="Installa Finanze Personali">
    <div className="install-card-heading">
      <div className="install-icon"><Smartphone size={19}/></div>
      <div className="install-copy">
        <h2>Porta Finanze Personali sul telefono</h2>
        <p>Aprila dalla schermata Home come un’app.</p>
      </div>
      <button type="button" className="icon-btn install-dismiss" onClick={() => setDismissed(true)} aria-label="Nascondi suggerimento installazione"><X size={15}/></button>
    </div>

    {platform === 'ios' ? <p className="install-instructions"><Share2 size={16}/> In Safari tocca <b>Condividi</b>, poi <b>Aggiungi alla schermata Home</b>.</p> : <>
      {installPrompt ? <button type="button" className="primary install-action" onClick={() => void installWebApp()}><Smartphone size={16}/> Installa app</button> : <p className="install-instructions"><span className="install-menu-dots">⋮</span> Nel menu del browser scegli <b>Installa app</b> o <b>Aggiungi alla schermata Home</b>.</p>}
      {apkUrl ? <a className="secondary install-action" href={apkUrl}><Download size={16}/> Scarica APK Android aggiornato</a> : <p className="install-apk-note">L’APK Android sarà scaricabile qui appena sarà pronta la prima versione firmata.</p>}
      {apkUrl && <p className="install-apk-note">Dopo il download, apri il file APK e conferma l’installazione. Android potrebbe chiederti di consentire l’installazione dal browser.</p>}
      {!apkChecked && <span className="install-release-status" aria-live="polite">Controllo disponibilità APK…</span>}
    </>}
  </section>
}
