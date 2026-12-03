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

La navigazione Indietro usa `OnBackPressedDispatcher` e l'icona riprende il marchio desktop. Su emulatore Android 16 offline, pagina WebView sintetica, il tasto e il gesto dal bordo hanno attraversato la cronologia e chiuso l'attività a cronologia vuota; la prova del gesto è saltata quando l'emulatore non espone navigazione gestuale verificabile. L'uscita dall'attività con una bozza non salvata richiede ancora una protezione e un collaudo end-to-end. `bundleRelease`, `testDebugUnitTest` e `lintRelease` sono passati sulla copia di build; il bundle risultante non è firmato.

## Debug isolato tramite tunnel (opt-in)

La build ordinaria continua a usare soltanto `https://studio.repertica.com`. Per un collaudo separato l'operatore può generare **localmente** una CA temporanea e fornire soltanto il suo certificato pubblico PEM a Gradle. La CA deve essere valida, autofirmata e marcata CA; un file che contiene chiavi private viene rifiutato. Non aggiungere chiavi private o certificati di test al repository. Proteggere le chiavi sul computer e sul server di prova, limitare la durata e revocare/rimuovere il materiale dopo il collaudo.

```powershell
./gradlew.bat "-PstudioStagingCaFile=E:\percorso-privato\ca-pubblica.pem" assembleDebug
```

Solo con questa proprietà la variante debug usa il package separato `com.repertica.studio.stage`, origine fissa `https://127.0.0.1:14100` e certificato CA specifico; la proprietà non consente di costruire una release. La configurazione di rete resta HTTPS-only e aggiunge la CA soltanto al dominio IP `127.0.0.1` nella build di prova; su quell'IP il trust della CA non distingue le porte, mentre il controllo di navigazione dell'app richiede esattamente la porta 14100. La CA non è presente nelle build normali. L'APK di test deve essere rigenerato quando cambia la CA. Non ignorare errori TLS né installare una CA generica nel dispositivo.

Il certificato del server di prova deve essere firmato dalla CA fornita alla build e contenere `IP:127.0.0.1` nel Subject Alternative Name. Per un tunnel SSM, predisporre prima un proxy TLS **distinto**, in ascolto solo su `127.0.0.1:4101` della macchina di prova e diretto solo all'app isolata su `127.0.0.1:4100`. Server, database, utente OS, directory, chiavi e account di prova devono essere separati; `PUBLIC_ORIGIN` e `IDENTITY_ISSUER` devono corrispondere a `https://127.0.0.1:14100`. Questi passaggi richiedono configurazione esplicita e non sono eseguiti dalla build.

Con i permessi SSM necessari, CLI e Session Manager plugin disponibili, avviare sul computer il port forwarding SSM dalla porta locale 14100 alla 4101 dell'istanza scelta. Esempio: `aws ssm start-session --target <INSTANCE_ID> --document-name AWS-StartPortForwardingSession --parameters "portNumber=4101,localPortNumber=14100"`. Vedere la [procedura AWS StartSession](https://docs.aws.amazon.com/systems-manager/latest/userguide/example_ssm_StartSession_section.html). Il plugin ufficiale AWS 1.2.896.0 è stato estratto e verificato su E:, senza installazione globale; il tunnel non è ancora stato provato. Con un dispositivo USB autorizzato usare `adb -s <SERIAL> reverse tcp:14100 tcp:14100`; rimuovere poi soltanto questo reverse con `adb -s <SERIAL> reverse --remove tcp:14100`. Non aprire la porta 4100 o 4101 su Internet. Una build ordinaria non funziona con questo tunnel perché la sua origine resta quella di produzione.

La verifica sintetica sull'emulatore ha caricato HTTPS su IP tramite CA dedicata, rifiutato un certificato estraneo e rilevato `navigator.locks.request`. È una verifica circoscritta a quell'immagine di WebView, non una garanzia per tutti i dispositivi né un test del servizio remoto. Il bridge export rifiuta i blob oltre 64 MiB prima della lettura della risposta quando la dimensione è disponibile nell'header, e controlla sempre `blob.size` prima del trasferimento nativo; il browser può comunque aver già materializzato il blob in memoria. Non usare il bridge per file grandi assumendo memoria costante.
