# Finanze Personali Cloud

Nuova applicazione web installabile (PWA) per Windows, macOS, iOS e Android. Questa migrazione viene sviluppata sul branch `cloud-migration`; l'app desktop SQLite resta su `main`.

## Stack
- React + TypeScript + Vite
- Supabase Auth + PostgreSQL
- PWA installabile

## Avvio locale
1. Installa Node.js LTS.
2. Copia `.env.example` in `.env.local`.
3. Inserisci URL Supabase e chiave publishable/anon del progetto.
4. `npm install`
5. `npm run dev`

## Database
Esegui `supabase/migrations/0001_initial_schema.sql` nel SQL Editor del progetto Supabase. Le tabelle hanno Row Level Security e ogni riga è vincolata all'utente autenticato.

## Sicurezza
- Non committare file `.env`.
- Non inserire mai la service role key nel frontend.
- Non caricare mai database SQLite, backup o dati finanziari nel repository.
- Prima della migrazione, lavorare su una copia del database e verificare conteggi e saldi.

## Stato
Scaffold iniziale: autenticazione via link email e prima schermata movimenti. Conti, categorie, ricorrenze, obiettivi, importazione SQLite e report saranno completati nelle fasi successive.