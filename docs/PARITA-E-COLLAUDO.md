# Parità e collaudo

## Ambito

L'obiettivo è rendere disponibili sul telefono le funzioni di Studio desktop usando l'archivio online. Il contenitore nativo è solo il punto di partenza: non implementa funzionalità che il servizio remoto non espone. La disponibilità del pilot e dei suoi flag va accertata con un account di prova, senza modificare dati reali.

L'inventario seguente deriva dal codice desktop e dalla documentazione del ramo di sviluppo di Studio Online consultati il 1° dicembre 2026; non è una verifica di produzione. La versione di sviluppo cloud documenta opere, media, collezionisti e vendite, ma non risulta pubblicata sul dominio. Il pilot precedente può avere differenze.

## Avanzamento locale

Nel ramo di sviluppo di Studio Online sono state aggiunte una prima gestione delle spese con riepilogo mensile, un registro certificati, tag e raccolte e un editor che salva una copia dell'immagine. La build web e test su un database PostgreSQL temporaneo verificano il codice locale. Queste modifiche **non sono distribuite** sul pilot: l'app Android pubblicata non può ancora usarle. La gestione economica non copre ancora tutte le ripartizioni desktop; i certificati richiedono anche una verifica della stampa da Android con un account di prova. L'editor non sostituisce la cronologia revisioni: il salvataggio crea un file distinto.

L'app Android include una prima gestione delle esportazioni `blob:` e della stampa di pagine web. I test automatizzati locali non sostituiscono il collaudo di autenticazione, caricamenti e operazioni reali con il servizio. Il controllo del selettore file non distingue l'origine di un eventuale frame incorporato: è necessario verificare la configurazione dei frame del servizio prima del rilascio.

Un inventario in sola lettura del 1° dicembre ha trovato il pilot attivo con area pubblicazioni configurata come abilitata e PDF disabilitato; lo stato per ciascun account non è stato verificato. La nuova estrazione cloud non comprende ancora tutte le funzioni del pilot: un'eventuale distribuzione richiede una migrazione senza perdita di funzionalità e una verifica separata.

| Area desktop | Lavoro per la parità online e mobile |
| --- | --- |
| Panoramica e opere | Verificare creazione, ricerca, filtri, modifica, cancellazione e galleria sul pilot; adattare i flussi touch e confrontare tutti i campi. |
| Libreria immagini | Verificare caricamento e gestione delle foto; portare le funzioni mancanti, tra cui modifiche non distruttive, tag, raccolte, cestino e duplicati, dove assenti. |
| Collezionisti | Verificare anagrafiche, allegati e acquisti; confrontare filtri e campi. |
| Vendite ed economia | Verificare vendite, incassi e rate; aggiungere dove necessario ripartizioni, spese, materiali e viste economiche. |
| Certificati e brochure | Realizzare o abilitare registro, generazione e stampa/download sul servizio online; verificare immutabilità dei certificati. |
| Aste e posta | Integrare le funzioni disponibili e i relativi account; non presumere che bozze locali o collegamenti desktop funzionino online. |
| Impostazioni e dati | Adattare prezzi, preferenze, esportazioni, importazioni e gestione account al modello cloud. Backup locale, ripristino SQLite, aggiornamenti desktop e MCP locale richiedono equivalenti specifici, non una copia meccanica. |

Per ogni funzione il completamento richiede API e permessi lato server, isolamento degli account, interfaccia accessibile su telefono e verifica end-to-end con dati sintetici. Le operazioni critiche devono conservare i controlli di integrità, concorrenza e conferma previsti dal dominio.

## Collaudo prima dell'MVP Android

1. Verificare quale release e quali moduli siano effettivamente attivi su `studio.repertica.com`; utilizzare un account e dati di prova autorizzati.
2. Provare login, ripresa e revoca della sessione, logout, scadenza, nessuna rete e ripristino della connessione.
3. Eseguire i flussi reali di opere, foto, collezionisti e vendite; verificare risultato e isolamento tra due account. Provare caricamento dalla galleria e dai file, download e stampa quando presenti.
4. Verificare navigazione indietro, rotazione, tastiera, accessibilità, dimensioni dei controlli, collegamenti esterni e WebView Android aggiornata su dispositivi e versioni Android supportate.
5. Misurare e correggere le lacune funzionali e di usabilità mobile; non considerare il solo caricamento del sito un collaudo funzionale completo.
6. Eseguire build firmata e verifiche di distribuzione dopo i test; per iPhone ripetere il collaudo su Xcode, simulatore e dispositivo reale.

