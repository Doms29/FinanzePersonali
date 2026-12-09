# Finanze Personali

> **Archivio.** Questo branch contiene la vecchia app desktop (Python/SQLite), che non è più sviluppata.
> La versione attuale è l'app cloud (sito web e app Android) sul branch [`cloud-migration`](https://github.com/Doms29/FinanzePersonali/tree/cloud-migration).
> I dati del vecchio database si possono trasferire dall'app cloud con **Importa database**.
> Il branch resta disponibile perché i programmi desktop già installati leggono da qui `version.json`.

Applicazione desktop locale per la gestione delle finanze personali, con database SQLite.

## Piattaforme

- Windows 10/11: launcher BAT/VBS e updater PowerShell.
- macOS Intel (Sonoma incluso): app Finder `Finanze Personali.app` e updater Python.

## Aggiornamenti automatici

Entrambe le piattaforme leggono `version.json` dal branch `main`, scaricano i file dichiarati e ne verificano SHA-256 prima dell'installazione. Prima di sostituire i file viene creato un backup locale.

## Database e privacy

Il database `finanze_personali.db` rimane sul computer dell'utente. Non deve essere pubblicato, incluso nelle release o sincronizzato mentre il programma è aperto. Il manifest rifiuta esplicitamente file database.

## macOS

Per macOS Intel installare Python 3 dal pacchetto macOS 64-bit universal2 di [python.org](https://www.python.org/downloads/macos/) assicurandosi che Tcl/Tk sia incluso. Estrarre il pacchetto Mac, collocare il database locale nella cartella dell'app e aprire `Finanze Personali.app`. Al primo avvio, se Gatekeeper blocca l'app non firmata, usare Ctrl-clic > Apri.

## Sicurezza degli aggiornamenti

L'updater verifica gli hash SHA-256 dichiarati nel manifest, scarica prima in una cartella temporanea e crea una copia dei file sostituiti. Se l'applicazione dell'aggiornamento fallisce, ripristina i file precedenti.
