# Finanze Personali per Android

L'app Android usa schermate native Jetpack Compose e gli stessi dati Supabase dell'app cloud. Richiede Android 8 (API 26) o successivo e ha come target Android 17 (API 37). Non include credenziali Supabase di servizio: il client incorpora soltanto la chiave pubblica già usata dall'app web; accesso e autorizzazioni dei dati restano gestiti da Supabase Auth e dalle policy RLS.

Per compilare un APK di sviluppo:

```sh
./gradlew :androidApp:assembleDebug
```

Il file generato si trova in `androidApp/build/outputs/apk/debug/androidApp-debug.apk`. Il workflow GitHub Actions produce lo stesso APK come artefatto scaricabile.

L'accesso, la sessione cifrata tramite Android Keystore, la sincronizzazione, i riepiloghi e i moduli nativi di conti, movimenti, ricorrenze, obiettivi, report, scadenze e categorie sono inclusi. L'importazione di database SQLite e l'esportazione CSV restano nell'app web in questa prima fase.
