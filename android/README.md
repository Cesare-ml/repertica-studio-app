# Repertica Studio per Android — anteprima tecnica

L'app apre `https://studio.repertica.com` in una WebView e usa la sessione del sito. Non implementa un archivio locale o una sincronizzazione offline: dati e funzioni disponibili dipendono dal servizio online. La WebView può conservare cookie, cache e dati del sito. La fotocamera crea una copia temporanea nella cache privata, eliminata all'uscita o all'avvio successivo.

Questa anteprima **non ha ancora la parità funzionale con Studio desktop**. Link HTTPS esterni e collegamenti `mailto:`/`tel:` si aprono nelle rispettive app. La selezione di file utilizza il selettore di sistema, la fotocamera un'app esterna. Una ricreazione inattesa dell'attività o del processo mentre il selettore è aperto può interrompere l'operazione. Il codice tenta i download autenticati solo con URL HTTPS dello stesso host e cookie della sessione, senza redirect; questo flusso non è stato verificato con un account. Gli URL `blob:`, i download che richiedono un bearer token e quelli verso host esterni o URL firmati non sono supportati. In particolare l'esportazione media del pilot che usa `blob:` non è ancora utilizzabile nell'app. I flussi OAuth che escono dal dominio e devono tornare all'app non sono ancora implementati. Serve una connessione; dopo un errore è possibile riprovare.

## Compilazione

Installare JDK 17 o superiore, Android SDK Platform 36 e Build Tools tramite Android Studio. Da questa cartella:

```sh
./gradlew assembleDebug
```

In Windows usare `gradlew.bat assembleDebug`. Il primo avvio scarica la distribuzione Gradle verificata tramite checksum e le dipendenze Android. L'SDK si può individuare con `ANDROID_HOME` oppure con un `local.properties` locale contenente `sdk.dir`. L'APK di sviluppo si trova in `app/build/outputs/apk/debug/app-debug.apk`; è firmato con la chiave debug e non è una release per gli store. Prima della distribuzione servono firma di produzione, test su dispositivi e verifica dei flussi online, dei caricamenti, dei download e degli aggiornamenti della sessione.
