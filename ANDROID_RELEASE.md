# Pubblicare l'APK Android

Il workflow `Publish Android APK` pubblica l'APK firmato come asset `FinanzePersonali.apk` in una release GitHub. Il pulsante nella web app scarica questo asset quando è disponibile.

## Configurazione iniziale

Serve una chiave di firma stabile: Android accetta un aggiornamento solo se l'APK è firmato con la stessa chiave della versione installata.

1. Crea una keystore sul Mac con `keytool -genkeypair -v -keystore finanzepersonali-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias finanzepersonali`. Annota alias e password.
2. Conserva una copia sicura della keystore e delle password. Non aggiungerle al repository.
3. Codifica la keystore in Base64 con `base64 < finanzepersonali-release.jks | pbcopy`.
4. In GitHub apri **Settings → Secrets and variables → Actions** e crea questi repository secrets:
   - `ANDROID_KEYSTORE_BASE64`: il contenuto Base64 copiato.
   - `ANDROID_KEYSTORE_PASSWORD`: password della keystore.
   - `ANDROID_KEY_ALIAS`: `finanzepersonali` (o l'alias scelto al primo passaggio).
   - `ANDROID_KEY_PASSWORD`: password della chiave.

Dopo la configurazione, le modifiche Android pubblicate sul ramo web di produzione generano un APK firmato e una release scaricabile. Il `versionCode` cresce a ogni release.

## Prima installazione della versione firmata

Le build di sviluppo create prima di configurare questa keystore usano la firma di debug e non possono essere aggiornate con la nuova firma. Per installare la prima APK firmata potrebbe essere necessario rimuovere la vecchia app e installare quella nuova. I movimenti e gli altri dati sincronizzati restano nell'account cloud; poi basta accedere di nuovo.
