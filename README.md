# Finanze Personali

Applicazione desktop Windows per la gestione delle finanze personali.

## Aggiornamenti

Il launcher `Avvia_Finanze.vbs` esegue `updater.ps1` senza mostrare finestre CMD.
Il launcher controlla `version.json` sul branch `main`, scarica l'archivio della release
configurata e sostituisce i file dell'applicazione preservando il database locale
`finanze_personali.db`.

## Dati personali

Il database SQLite resta sul PC e non deve essere mai pubblicato nel repository.
