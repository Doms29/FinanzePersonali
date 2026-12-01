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

## Migrazione Supabase
Il progetto cloud deve avere già la migrazione `0001_initial_schema.sql`. Per completare lo schema esegui una sola volta, nel SQL Editor del progetto Supabase, il file:

`supabase/migrations/0002_full_finance_and_sqlite_import.sql`

La migrazione è additiva: estende conti, movimenti, ricorrenze e obiettivi e crea categorie, batch di importazione e mappatura degli ID storici. Crea inoltre la funzione RPC autenticata `import_legacy_sqlite(jsonb)`. Non disattiva RLS. Le policy continuano a isolare i dati per utente.

## Funzioni applicative
- Accesso tramite Supabase Magic Link.
- Dashboard con saldo complessivo, entrate, uscite, conti e scadenze.
- Movimenti: entrata, uscita e giroconto; ricerca, filtri, modifica, eliminazione ed esportazione CSV.
- Conti multipli con saldo iniziale, note e calcolo saldo da movimenti.
- Ricorrenze settimanali, mensili e annuali con generazione manuale delle scadenze.
- Obiettivi di risparmio con importo, avanzamento e scadenza.
- Categorie personalizzabili.
- Report mensile per entrate, uscite e saldo per categoria.
- Importazione SQLite locale, anteprima, controlli di integrità, collegamenti ricostruiti, SHA-256 e importazione idempotente.

## Importazione del vecchio database
Apri **Importa database**, seleziona `finanze_personali.db` e controlla l'anteprima. Il browser legge il file tramite WASM: i byte del database non vengono caricati come file né committati nel repository. Solo i record estratti sono inviati alla funzione SQL autenticata per l'importazione nel tuo account.

Tabelle SQLite riconosciute: `accounts`, `transactions`, `recurring`, `goals`.
- Gli ID locali vengono conservati in `legacy_import_map` per ricostruire i rapporti e impedire doppie importazioni.
- Conti, saldi iniziali, date, categorie, note, trasferimenti e collegamenti alle regole ricorrenti vengono preservati.
- Le regole ricorrenti restano regole: l'importatore non genera automaticamente movimenti futuri.
- Il file originale sul computer non viene modificato.
- Esegui l'importazione una prima volta su un account cloud vuoto o controlla con attenzione eventuali conti già esistenti con lo stesso nome.

## Sicurezza e deploy
- Non committare file `.env`, `.db`, `.sqlite` o backup.
- Non mettere mai la service role key nel frontend.
- Le tabelle finanziarie hanno RLS; la funzione di importazione è `SECURITY DEFINER` ma utilizza esclusivamente `auth.uid()` e scrive nell'account autenticato.
- Vercel deve usare `cloud-migration` come Production Branch. I commit su quel branch producono deployment Production; gli altri branch restano Preview.
- La cartella desktop e i suoi updater non vengono modificati.

## Limiti da collaudare
La struttura SQLite fornita contiene le quattro tabelle sopra indicate. La migrazione conserva tutte le colonne presenti in queste tabelle; eventuali funzioni applicative desktop ulteriori non rappresentate nel database devono essere verificate nel sorgente e riprodotte separatamente.
