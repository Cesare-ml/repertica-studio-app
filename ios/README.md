# Repertica Studio per iOS

Questo progetto è una prima integrazione nativa iOS di Repertica Studio Online in `WKWebView`; richiede connessione a `https://studio.repertica.com`. Non crea un archivio opere separato sul dispositivo. WebKit conserva i dati di sessione e può usare le normali cache del sito; i download vengono creati temporaneamente per essere condivisi.

## Compilazione

Servono macOS, Xcode 15 o successivo e iOS 15 o successivo. Aprire `ReperticaStudio.xcodeproj`, scegliere il target **ReperticaStudio** e un simulatore iPhone, quindi eseguire. Per installare su un iPhone o distribuire occorrono un team Apple, firma e identificativo bundle validi in **Signing & Capabilities**. Il bundle ID presente nel progetto è provvisorio; per App Store servono inoltre icona e configurazione di distribuzione.

Esempio per simulatore, con uno schema generato da Xcode:

```sh
xcodebuild -project ReperticaStudio.xcodeproj -scheme ReperticaStudio -sdk iphonesimulator -configuration Debug CODE_SIGNING_ALLOWED=NO build
```

La selezione di file e foto usa il selettore di WebKit. Il progetto dichiara la finalità di accesso a fotocamera e libreria; verificare su iPhone reale il comportamento del campo HTML `capture`, perché dipende dalla versione iOS e dalle opzioni presentate dal sistema. Le esportazioni tramite link `download` e `blob:` sono gestite con `WKDownload` e il foglio di condivisione: vanno verificate con file reali e sessione autenticata prima della distribuzione. Link HTTPS esterni attivati dall'utente si aprono nel browser di sistema; eventuali nuovi provider di autenticazione esterni richiederanno un flusso dedicato.

Questo progetto non è stato compilato né testato su iOS in un ambiente Windows. La disponibilità delle funzioni dipende da quelle implementate e abilitate sul servizio online: questa integrazione non implica parità funzionale con la versione desktop.
