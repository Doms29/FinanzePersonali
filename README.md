# Finanze Personali

Applicazione desktop Windows per la gestione delle finanze personali.

## Aggiornamenti automatici

- Il launcher `Avvia_Finanze.vbs` esegue il controllo aggiornamenti in background.
- Il launcher legge `version.json` dal branch `main`.
- Scarica soltanto i file dichiarati nel manifest e verifica SHA-256 prima di applicarli.
- Prima della sostituzione crea una cartella `backup_update_*`.
- Il database locale `finanze_personali.db` non viene mai scaricato, sovrascritto o pubblicato.

## Installazione

Estrai il pacchetto di avvio, conserva il tuo database nella cartella dell'app e avvia `Avvia_Finanze.vbs`. Consulta `LEGGIMI.txt` per i dettagli.

## Privacy

I dati finanziari rimangono nel database SQLite locale sul PC. Non caricare mai database, backup o log nel repository.
