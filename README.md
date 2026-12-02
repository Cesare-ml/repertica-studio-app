# Repertica Studio App

Client mobile per accedere al proprio archivio **Repertica Studio Online**. Android è il primo obiettivo; la cartella iOS contiene la base per iPhone.

## Stato del progetto

Questa è una prima integrazione sperimentale: l'app apre il servizio online in una vista web nativa e usa la stessa sessione del sito. Non crea un database dell'archivio sul telefono. Le funzioni disponibili dipendono dalla versione e dalla configurazione effettivamente installate sul servizio online; questa base **non realizza ancora la parità con Studio desktop**. Il contenuto web può conservare cookie, cache e dati del sito sul dispositivo, e i file che l'utente sceglie di scaricare possono rimanervi.

Il codice del nuovo Studio Online consultato durante lo sviluppo non risulta ancora distribuito; il dominio `studio.repertica.com` è documentato come pilot precedente. Non è stato possibile verificare l'accesso al servizio reale né provare un account. Una build o il semplice caricamento della schermata di login non dimostrano che le operazioni sull'archivio funzionino.

La versione Android in sviluppo aggiunge supporto iniziale per esportazioni `blob:` e stampa; la copertura e i limiti sono descritti in [`android/README.md`](android/README.md). Nel progetto cloud separato sono in sviluppo spese e certificati, ancora non distribuiti sul pilot.

## Cartelle

- [`android/`](android/): progetto Android, istruzioni di compilazione e verifica.
- [`ios/`](ios/): progetto iPhone, istruzioni e limiti della verifica.
- [`docs/PARITA-E-COLLAUDO.md`](docs/PARITA-E-COLLAUDO.md): funzionalità desktop da portare e verifiche necessarie.

## Architettura

L'app carica `https://studio.repertica.com` direttamente, mantenendo le chiamate e la sessione nello stesso dominio del servizio. Non contiene credenziali, non sostituisce le autorizzazioni del server e non sincronizza SQLite dal desktop. È necessaria una connessione; l'assenza di rete non consente modifiche differite. Accesso, isolamento degli account, salvataggi e disponibilità delle funzioni restano responsabilità del servizio online.

Prima di distribuire l'app servono il collaudo con un account di prova e dispositivi reali, la verifica delle capacità del servizio e della sua interfaccia mobile, oltre alle normali verifiche di firma e pubblicazione per ogni piattaforma.
