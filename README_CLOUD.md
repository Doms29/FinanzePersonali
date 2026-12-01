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

Le migrazioni sono già state applicate al progetto Supabase collegato. I file nel repository documentano lo schema riproducibile per ambienti futuri. Non rieseguire manualmente una migrazione su un progetto già aggiornato senza verificare prima lo stato delle tabelle.

## Funzioni applicative
- Accesso tramite Supabase Magic Link.
- Dashboard con saldo complessivo, entrate, uscite e movimenti recenti.
- Movimenti: entrata, uscita e giroconto; ricerca, filtri per tipo/conto/mese/categoria, modifica, eliminazione ed esportazione CSV.
- Conti multipli con saldo iniziale, note e calcolo saldo da movimenti.
- Ricorrenze settimanali, mensili e annuali con generazione manuale delle scadenze e rispetto della data finale.
- Obiettivi di risparmio con importo, avanzamento, note e scadenza.
- Categorie personalizzabili.
- Report mensile per entrate, uscite e saldo per categoria.
- Importazione SQLite locale, anteprima, controlli, rimappatura dei collegamenti, SHA-256 e protezione dai duplicati.

## Importazione del vecchio database
Apri **Importa database**, seleziona `finanze_personali.db` e controlla l'anteprima. Il browser legge il file tramite SQLite/WASM: il file non viene caricato come allegato, salvato su GitHub o conservato su un server. Solo i record estratti vengono inviati alla funzione SQL autenticata.

Tabelle SQLite riconosciute: `accounts`, `transactions`, `recurring`, `goals`.
- Conti, saldi iniziali e note vengono preservati.
- Movimenti: tipo, importo, descrizione, categoria, data, conto di origine/destinazione, collegamento alla ricorrenza e data di creazione.
- Ricorrenze desktop: giorno del mese, mese iniziale, mese finale, stato attivo e ultimo mese generato. Sono importate come regole mensili e non generano movimenti automaticamente.
- Obiettivi: importo target, risparmio corrente, scadenza e note.
- Gli ID originali sono conservati nelle colonne `legacy_source_id` per evitare duplicazioni e mantenere i collegamenti.
- L'hash SHA-256 del file impedisce di importare accidentalmente due volte lo stesso database.
- Il file originale sul computer non viene modificato.
- I giroconti richiedono due conti distinti. Le ricorrenze giroconto del vecchio formato non sono importabili automaticamente perché la tabella SQLite `recurring` non memorizza il conto di destinazione: l'importatore le segnala prima dell'invio.

Il database fornito in questa conversazione è stato analizzato in sola lettura: 2 conti, 4 movimenti, 4 ricorrenze e 0 obiettivi. I due file caricati avevano lo stesso SHA-256.

## Sicurezza e deploy
- Non committare file `.env`, `.db`, `.sqlite` o backup.
- Non mettere mai la service role key nel frontend.
- Le tabelle finanziarie hanno RLS; la RPC di importazione usa `SECURITY INVOKER` e `auth.uid()`, quindi opera esclusivamente nell'account autenticato.
- Vercel deve usare `cloud-migration` come Production Branch. I commit su quel branch producono deployment Production; gli altri branch restano Preview.
- La cartella desktop e i suoi updater non vengono modificati.

## Limiti da collaudare
L'importatore è stato implementato per lo schema SQLite desktop 3.x esaminato. Prima di considerare conclusa la migrazione dei dati, eseguire il test dall'interfaccia, controllare il riepilogo e verificare i saldi dei due conti e le date delle quattro ricorrenze.
