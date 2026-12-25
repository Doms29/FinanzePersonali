# Finanze Personali Cloud

PWA React/TypeScript per Windows, macOS, iOS e Android. Il progetto cloud vive sul branch `cloud-migration`; la versione desktop SQLite sul branch `main` resta separata e non viene sovrascritta.

## Stack
- React 18, TypeScript, Vite 6
- Supabase Auth + PostgreSQL con Row Level Security
- sql.js/WASM: lettura locale dei database SQLite nel browser
- PWA con service worker

## Sviluppo locale
1. Usa Node.js 20 o successivo.
2. Copia `.env.example` in `.env.local`.
3. Imposta `VITE_SUPABASE_URL` e `VITE_SUPABASE_ANON_KEY` (publishable/anon key, mai la service role).
4. Esegui `npm install` e `npm run dev`.

## Migrazioni Supabase
- `0001_initial_schema.sql`: schema iniziale, profili, conti, movimenti, ricorrenze e obiettivi.
- `0002_full_finance_and_sqlite_import.sql`: estensione additiva con giroconti, note, date di ricorrenza, ID legacy, categorie, registro importazioni, indici, grants e policy RLS.
- `0003_secure_sqlite_importer.sql`: RPC `import_legacy_sqlite(jsonb)`, eseguibile solo da utenti autenticati, con importazione atomica e idempotente.

Stato del progetto configurato: `0001_initial_schema.sql` è già stata eseguita nel progetto Supabase. Le migrazioni `0002` e `0003` sono state aggiunte al repository ma **devono ancora essere eseguite** nel SQL Editor del progetto, in quest'ordine. Non considerare attiva l'importazione SQLite finché entrambe non restituiscono esito positivo.

## Funzioni applicative
- Registrazione e accesso tramite email e password con Supabase Auth; conferma email al primo accesso.
- Accesso biometrico con passkey (Face ID su iPhone, impronta o volto su Android, Touch ID, Windows Hello): si attiva da **Impostazioni → Accesso biometrico** dopo aver effettuato l'accesso con email e password; nella stessa pagina si vedono e si rimuovono i dispositivi abilitati.

## Struttura del codice
**Sito (`src/`)**
- `App.tsx`: accesso, intestazione, navigazione e finestre comuni.
- `state/useFinanceApp.tsx`: coordinatore che unisce le aree e le condivide con le pagine tramite `state/FinanceContext.tsx` (`useFinance()`). Ogni area ha il suo file in `state/`: `useMessages` (avvisi/errori), `usePreferences` (valuta, colore, cambio), `useAuth` (accesso, passkey), `useFinanceData` (caricamento dati e conversioni), `useSummaries` (riepiloghi, grafici, report, calendario, filtri), `useTransactionActions`, `useAccountActions`, `useRecurringActions`, `useGoalActions`, `useCategoryActions`, `useImportActions`.
- `pages/*Page.tsx`: una pagina per scheda. Il menu ha quattro sezioni (`SECTIONS` in `state/useFinanceApp.tsx`): Home, Movimenti, Piano (In arrivo, Budget, Obiettivi, Persone, Calendario) e Analisi (Riepilogo, Categorie); Conti, Importa e Impostazioni si aprono da lì.
- `components/`, `BudgetBars.tsx`, `TrendCharts.tsx`, `StatementImport.tsx`, `InstallCard.tsx`: componenti riutilizzati.
- `lib/`: calcoli senza interfaccia (con test in `tests/`), `types.ts`: tipi dei dati, `lib/format.ts`: formati e valori iniziali dei moduli.
- Formattazione: `npm run format` (Prettier).

**App Android (`androidApp/src/main/java/it/domss/finanzepersonali/`)**
- `MainActivity.kt`: avvio, blocco biometrico, barra di vetro e finestre; `AppModel.kt`: stato, navigazione (`Page`) e azioni condivise. Schermate: `HomeScreen.kt`, `Lists.kt` (movimenti), `PlanScreen.kt`, `AnalysisScreen.kt`, `SettingsScreen.kt`, `Tools.kt` (allinea/trova la differenza, permettere, cestino, organizza), `EntryFlow.kt` (inserimento guidato), `Dialogs.kt`. Componenti comuni in `Components.kt`, colori in `Theme.kt`.
- Logica pura con test: `CategoryTree.kt`, `EntryHelpers.kt`, `MoneyTools.kt`, `EntryDraft.kt`, `RecurringDates.kt`, `Budgets.kt`, `Trends.kt`, `NotificationChecks.kt`, `Backup.kt`; dati: `SupabaseRepository.kt`.
- `Widgets.kt`: i sei widget (Glance). Mostrano l'ultimo stato pubblicato dall'app (`WidgetState`) e si aggiornano ogni 3 ore. `SpendingWidgetProvider` mantiene il vecchio nome perché il widget già presente sul telefono continui a funzionare.

## Piattaforme (strada A)
- **Telefono Android:** app nativa Kotlin/Compose (`androidApp/`), pubblicata come APK firmato a ogni modifica.
- **Computer (Windows/macOS):** il sito installato come app da Chrome o Edge (PWA: finestra propria, icona nella barra, aggiornamenti automatici). Sul computer il sito mostra una scheda "Installa sul computer".
- **iPhone:** il sito aggiunto alla schermata Home da Safari.
- I calcoli presenti in entrambe le app (date ricorrenti, budget, grafici, "Puoi spendere") sono verificati con gli stessi casi di prova in `shared-tests/`: vedi `shared-tests/README.md`. La generazione delle ricorrenze avviene invece sul server.
- Gli altri calcoli restano nei client perché dipendono dal cambio EUR/USD scaricato da ciascun client; spostarli sul server richiederebbe anche il cambio lato server.

## Ricorrenze generate dal server
- La funzione SQL `public.generate_due_recurring()` (migrazione `20261209160000_server_recurring_generation.sql`) crea i movimenti ricorrenti in scadenza e aggiorna `next_due`: è l'unica logica, usata dal sito, dall'app Android e dal job `pg_cron` `generate-due-recurring` (ogni ora, minuto 5, fuso Europe/Rome).
- Chiamata da un utente lavora solo sui suoi dati (`SECURITY INVOKER` + RLS); chiamata dal job elabora tutti gli utenti. Massimo 36 movimenti per regola a chiamata; l'indice `transactions_recurring_once_uidx` impedisce i doppioni.
- Il calcolo delle date (`recurring_next_date`) coincide con `src/lib/recurringDates.ts` e `RecurringDates.kt`, che restano per le previsioni e il calendario.

## Ricorrenze arrivate in anticipo ("Già ricevuto / Già pagato")
- Migrazione `20261224150000_settle_recurring_occurrence.sql`: funzione `settle_recurring_occurrence()`. Va eseguita **prima** di pubblicare sito e app.
- Dalla ricorrenza si sceglie se aggiungere subito il movimento (data e importo reali) o solo saltare questa volta perché è già nel saldo. `next_due` passa alla data successiva calcolata da quella prevista, quindi il giorno abituale non cambia.
- Il client invia la data prevista che sta mostrando (`p_due`): se è già stata gestita (doppio tocco, altro dispositivo, job orario) il server rifiuta e non crea doppioni.
- Modificare una ricorrenza non cambia più i movimenti già registrati.
- "Allinea saldo" avvisa se sul conto è prevista una ricorrenza entro 10 giorni (`src/lib/recurringSettlement.ts`, `RecurringSettlement.kt`, casi in `shared-tests/upcoming-rules.json`).

## Pagamenti dalle notifiche di Revolut (solo Android)
- `RevolutPayments.kt` (logica pura, testata): riconosce solo "Paid … at …" e "You received …" in inglese; tutto il resto è ignorato. Per un testo nuovo aggiungere prima il caso in `RevolutPaymentsTest.kt`.
- `PaymentInbox.kt`: servizio di lettura (scarta le app diverse da `com.revolut.revolut`), registro sul telefono, notifica con i pulsanti e salvataggio. `PaymentUi.kt`: elenco "Da confermare" e attivazione.
- Il testo e il saldo non vengono salvati; al server arrivano solo i movimenti confermati, con `external_id` = `revolut-notif:<id>` (indice unico: nessun doppione). Uscendo dall'account il registro si cancella.
- L'importazione dell'estratto conto sul sito segnala "forse già presente" le righe già registrate a mano o dalle notifiche (`findRecorded`).
- Dalla 3.0 le versioni sono `3.0.N` (prima `2.0.N`): N resta il `versionCode` e deve sempre crescere, perché l'aggiornamento dentro l'app confronta quello.

## Versione 3.0
- Migrazione `20261225190000_version_3.sql`: va eseguita **prima** di pubblicare sito e app. È solo additiva: le versioni vecchie continuano a funzionare. Senza la migrazione sito e app nuovi si aprono lo stesso, ma non salvano categorie con sottocategorie, persone e cestino.
- **Categorie:** due livelli (`categories.parent_id`, controllato da un trigger). I nomi restano unici per utente. Rinominare una categoria aggiorna anche il testo in movimenti, parti e ricorrenze. Budget e filtri di una principale comprendono le sottocategorie. Le categorie proposte e le parole chiave sono in `shared/category-catalog.json`, usato sia dal sito sia dall'app; nessuno le riceve senza confermare "Organizza in automatico".
- **Inserimento guidato:** `EntryWizard.tsx` e `EntryFlow.kt`. Il conto non va mai preselezionato: era la causa delle spese finite sul conto sbagliato.
- **Trova la differenza** (`findDifference`): guarda solo i movimenti dopo l'ultimo allineamento.
- **Senza rete (solo Android):** `OfflineStore.kt` tiene una copia cifrata dei dati e la coda dei movimenti nuovi. L'identificativo lo decide il telefono, quindi rinviare lo stesso movimento non crea doppioni.
- **Cestino:** lo riempie il trigger `transactions_keep_deleted`; si recupera con `restore_transaction()`. Dopo 30 giorni sito e app cancellano righe e foto; un job notturno pulisce quelle oltre i 40.
- **Persone:** tabella `person_debts`; i movimenti che restituiscono soldi hanno `person_debt_id`. Non cambiano i saldi.
- **Spese a fette:** `recurring_rules.spread_monthly`; la quota maturata si toglie da "Puoi spendere" (`setAside`).
- **Colori del sito:** in `style.css` ogni colore è una variabile chiamata come il suo valore scuro (`--c-121d2e`); tema chiaro e nero OLED ridefiniscono solo quelle.
- Le schermate Android si disegnano nei test (`ScreensTest.kt`, `WidgetsScreenTest.kt`): le immagini finiscono in `androidApp/build/schermate`.

## Foto degli scontrini
- Migrazione `20261211090000_receipt_photos.sql`: colonna `transactions.receipt_path` e bucket Storage privato `receipts` (5 MB, solo immagini). Ogni utente legge e scrive solo nella cartella `<user_id>/`.
- Sito (`src/lib/receipts.ts`) e Android (`Receipts.kt`) riducono la foto a 1600 px in JPEG prima di caricarla (senza dati EXIF/GPS); la foto si vede con un link firmato di 2 minuti (sito) o scaricandola con la sessione (Android).
- La foto sostituita o rimossa viene cancellata dopo il salvataggio; quella di un movimento eliminato quando esce dal cestino, dopo 30 giorni.

## Changelog dell'app Android
- Impostazioni → Aggiornamenti → **Changelog** mostra le note delle release GitHub `android-vX.Y.Z` (`Changelog.kt`, letto dall'API pubblica di GitHub).
- **A ogni modifica dell'app scrivere le novità in `androidApp/release-notes.md`** (elenco "- ..." in italiano semplice): il workflow di pubblicazione le usa come note della nuova versione. Se il file non è cambiato dall'ultima release, la nota è "Correzioni e piccoli miglioramenti".
- Le note di una release già uscita si correggono con `gh release edit android-vX.Y.Z --notes-file ...`.

## Movimenti divisi su più categorie
- Migrazione `20261211120000_split_categories.sql`: colonna `transactions.splits` (JSON, 2-10 parti con categoria e importo, somma = importo), controllata da `valid_transaction_splits()`. Se un'app vecchia cambia importo o tipo senza toccare le parti, il trigger `transactions_clear_stale_splits` le toglie.
- `category`/`category_id` restano valorizzate con la parte più grande. Saldi e totali usano l'importo del movimento; budget, report per categoria, confronto categorie e filtro usano le parti (`src/lib/splits.ts`, `Splits.kt`, casi in `shared-tests/split-categories.json`).
- Non si dividono giroconti, ricorrenze e movimenti importati.

## Allinea saldo (rettifiche)
- Migrazione `20261224090000_balance_adjustments.sql`: colonna `transactions.is_adjustment` (predefinita `false`). Va eseguita **prima** di pubblicare sito e app.
- Conti → **Allinea saldo**: si scrive il saldo reale e la differenza diventa un movimento "Rettifica saldo" con la data di oggi. Prima di calcolarla, sito e app rileggono i dati dal server.
- Le rettifiche contano nei saldi (quindi anche in "Puoi spendere" e nelle previsioni), ma non in entrate/uscite, categorie e budget. Non si modificano: si eliminano o si allinea di nuovo.
- Logica in `src/lib/balanceAdjustment.ts` e `Adjustments.kt`, casi in `shared-tests/balance-adjustment.json` e `trends.json`.

## Accesso biometrico (passkey)
- Usa le passkey di Supabase Auth (`supabase.auth.registerPasskey()`, `signInWithPasskey()`, `passkey.list()/update()/delete()`), quindi richiede `@supabase/supabase-js` 2.105 o successivo. La funzione è in beta su Supabase.
- Configurazione Supabase: Dashboard → Authentication → Passkeys attivo, Relying Party ID `finanzepersonali-domss.vercel.app`, origine `https://finanzepersonali-domss.vercel.app`.
- Le passkey funzionano solo sull'indirizzo di produzione: sulle anteprime Vercel e su `localhost` il pulsante mostra un messaggio di errore. Se cambia il dominio, le passkey esistenti vanno ricreate.
- I dati biometrici restano sul dispositivo; il server riceve solo la firma crittografica della passkey.
- Dashboard mensile: saldo disponibile calcolato fino a oggi, entrate e uscite del mese selezionato, conti, ricorrenze e uscite per categoria.
- Movimenti: entrata, uscita e giroconto; ricerca, filtri per tipo/conto/mese/categoria, modifica, eliminazione ed esportazione CSV.
- Conti multipli con saldo iniziale, note e calcolo saldo da movimenti.
- Ricorrenze settimanali, mensili e annuali, generazione automatica delle scadenze all'accesso e generazione manuale, rispetto della data finale e prevenzione dei duplicati.
- Obiettivi di risparmio con importo, avanzamento, aggiunta quote, note e scadenza.
- Categorie personalizzabili.
- Report mensile per entrate, uscite e saldo per categoria; calendario delle scadenze e movimenti mensili.
- Importazione SQLite locale, anteprima, controlli di integrità, rimappatura dei collegamenti, SHA-256 e protezione dai duplicati; backup completo JSON scaricabile e CSV movimenti.

## Importazione del vecchio database
Apri **Importa database**, seleziona `finanze_personali.db` e controlla l'anteprima. Il browser legge il file tramite SQLite/WASM: il file non viene caricato come allegato, salvato su GitHub o conservato su un server. Solo i record estratti vengono inviati alla funzione SQL autenticata.

Tabelle SQLite riconosciute: `accounts`, `transactions`, `recurring`, `goals`.
- Conti, saldi iniziali e note vengono preservati.
- Movimenti: tipo, importo, descrizione, categoria, data, conto di origine/destinazione, collegamento alla ricorrenza e data di creazione.
- Ricorrenze desktop: giorno del mese, mese iniziale, mese finale, stato attivo e ultimo mese generato. Sono importate come regole mensili; alla prima apertura cloud viene generata soltanto la rata del mese corrente se prevista, senza generare arretrati dei mesi passati.
- Obiettivi: importo target, risparmio corrente, scadenza e note.
- Gli ID originali sono conservati nelle colonne `legacy_source_id` per evitare duplicazioni e mantenere i collegamenti.
- L'hash SHA-256 del file impedisce di importare accidentalmente due volte lo stesso database.
- Il file originale sul computer non viene modificato.
- I giroconti richiedono due conti distinti. Le ricorrenze giroconto del vecchio formato non sono importabili automaticamente perché la tabella SQLite `recurring` non memorizza il conto di destinazione: l'importatore le segnala prima dell'invio.

Il database fornito in questa conversazione è stato analizzato in sola lettura: 2 conti, 4 movimenti, 4 ricorrenze e 0 obiettivi. I due file caricati avevano lo stesso SHA-256.

## Password compromesse
- Il sito controlla in registrazione e nel cambio password se la password compare tra quelle rubate (`src/lib/pwnedPassword.ts`, servizio Have I Been Pwned con k-anonimato: parte solo l'inizio dell'impronta SHA-1). Se il servizio non risponde, non blocca.
- **L'avviso Supabase "Leaked Password Protection Disabled" è atteso e va ignorato:** quella protezione esiste solo nel piano Pro e il progetto è sul piano Free. Non va più consigliato di attivarla.

## Sicurezza e deploy
- Non committare file `.env`, `.db`, `.sqlite` o backup.
- Non mettere mai la service role key nel frontend.
- Le tabelle finanziarie hanno RLS; la RPC di importazione usa `SECURITY INVOKER` e `auth.uid()`, quindi opera esclusivamente nell'account autenticato.
- Vercel deve usare `cloud-migration` come Production Branch. I commit su quel branch producono deployment Production; gli altri branch restano Preview.
- La cartella desktop e i suoi updater non vengono modificati.

## Limiti da collaudare
L'importatore è stato implementato per lo schema SQLite desktop 3.x esaminato. Dopo aver applicato le migrazioni 0002 e 0003, eseguire il test dall'interfaccia, controllare il riepilogo e verificare i saldi dei conti e le date delle ricorrenze. L'app cloud ha superato la build TypeScript/Vite in GitHub Actions e il deploy su Vercel è automatico dal branch `cloud-migration`.
