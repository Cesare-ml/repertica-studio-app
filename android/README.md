# Repertica Studio per Android — anteprima tecnica

L'app apre `https://studio.repertica.com` in una WebView e usa la sessione del sito. Non implementa un archivio locale o una sincronizzazione offline: dati e funzioni disponibili dipendono dal servizio online. La WebView può conservare cookie, cache e dati del sito. La fotocamera crea una copia temporanea nella cache privata, eliminata all'uscita o all'avvio successivo. Gli export blob sono trasferiti temporaneamente nella cache privata prima che l'utente scelga dove salvarli; i file temporanei residui da interruzioni sono rimossi a un successivo avvio dopo 24 ore.

Questa anteprima **non ha ancora la parità funzionale con Studio desktop**. Link HTTPS esterni e collegamenti `mailto:`/`tel:` si aprono nelle rispettive app. La selezione di file utilizza il selettore di sistema, la fotocamera un'app esterna. Una ricreazione inattesa dell'attività o del processo mentre il selettore è aperto può interrompere l'operazione. L'app ora intercetta i link di download `blob:` dello stesso dominio, fino a 64 MiB, e presenta il selettore di destinazione Android; collega inoltre `window.print()` al sistema di stampa Android. Entrambi i flussi richiedono ancora una verifica end-to-end con il servizio e un account. Il codice tenta i download HTTPS diretti solo sullo stesso host con cookie della sessione, senza redirect; i download diretti che richiedono bearer token e quelli verso host esterni o URL firmati non sono supportati. I flussi OAuth che escono dal dominio e devono tornare all'app non sono ancora implementati. Serve una connessione; dopo un errore è possibile riprovare.

L'integrazione dei blob usa un'interfaccia WebView protetta da una capacità casuale diversa per navigazione, consegnata alla pagina principale Studio, e un trasferimento a blocchi con controllo della dimensione. L'interfaccia WebView è visibile anche ai frame, ma le operazioni rifiutano le chiamate prive della capacità. Non legge né trasmette il bearer token alla parte nativa. Non estendere i domini autorizzati senza una revisione della sicurezza.

## Compilazione

Installare JDK 17 o superiore, Android SDK Platform 36 e Build Tools tramite Android Studio. Da questa cartella:

```sh
./gradlew assembleDebug
```

In Windows usare `gradlew.bat assembleDebug`. Il primo avvio scarica la distribuzione Gradle verificata tramite checksum e le dipendenze Android. L'SDK si può individuare con `ANDROID_HOME` oppure con un `local.properties` locale contenente `sdk.dir`. L'APK di sviluppo si trova in `app/build/outputs/apk/debug/app-debug.apk`; è firmato con la chiave debug e non è una release per gli store. Prima della distribuzione servono firma di produzione, test su dispositivi e verifica dei flussi online, dei caricamenti, dei download e degli aggiornamenti della sessione.

Test unitari: `./gradlew testDebugUnitTest` e `node --test tests/blob-download.test.mjs` (Node 22+). I test del trasferimento non sostituiscono le prove di WebView, selettore file e stampa su un dispositivo.

Test strumentati su emulatore isolato hanno verificato il trasferimento di un blob creato da una pagina sintetica, il selettore di destinazione simulato, i byte salvati e il caricamento di un'anteprima blob in un sottoframe dello stesso dominio. L'eccezione non consente blob esterni o navigazioni blob principali. I test non hanno usato il servizio online o un account e non verificano la stampa effettiva.
