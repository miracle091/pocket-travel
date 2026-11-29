# Guida per sviluppatori

Questa guida raccoglie le informazioni per lavorare su Pocket Travel. Il **perché** delle scelte tecniche è nella [wiki](https://github.com/miracle091/pocket-travel/wiki).

## Cosa serve

- Android Studio con JDK 17 o successivo (Gradle è già incluso nel repository).
- Per la pipeline dei dati: bash, `jq`, `xz`, Python 3 (per i numeri civici di Overture anche il pacchetto `duckdb`).
- Per addestrare i modelli dell'assistente: una GPU (AMD con ROCm o NVIDIA con CUDA) e PyTorch, meglio con Unsloth (senza, si usa peft). Si lancia `tools/data-pipeline/scripts/train_auto.py`, che sceglie da solo GPU e backend. Con ROCm la grafica integrata AMD compare come device 0 e non regge i calcoli (crash 0xC0000005 su Windows): `train_auto.py` sceglie da sé la GPU dedicata, e se `HIP_VISIBLE_DEVICES` è impostata la rispetta. La `--help` di `train_auto.py` riporta l'installazione nel venv con NVIDIA, le note per WSL e, per AMD, le versioni del venv ROCm su Windows creato dall'installer di Unsloth Studio (quello dei modelli pubblicati) e l'installazione su WSL2 (alternativa a ROCm su Windows, non ancora provata); ROCm e CUDA vanno in venv separati. A fine training `benchmark.json`, nella cartella del training, riporta backend, GPU, precisione, passi e token al secondo, VRAM di picco e ultime loss: lanciato con gli stessi argomenti su due macchine, il training usa gli stessi batch e i numeri si possono confrontare. Su WSL il desktop di Windows occupa parte della memoria della GPU: se supera il 10%, si aggiunge `--max-vram-held 25`. Il dataset di addestramento (v11: di default con una parte di domande in stile utente, più `--nearby` per gli esempi sui punti di interesse vicini e sulle partenze, `--distances` per le domande sulla distanza tra due città, `--cities-db` per storia e clima delle città, `--emergency` per i numeri di emergenza; in italiano o in inglese) si genera con `generate_sft.py --lang it|en`; le sezioni mancanti in una lingua si traducono dall'altra con `translate_dataset.py` (MarianMT, anche su GPU).
- Sulla GPU gira un lavoro alla volta: training, valutazioni e conversioni prendono il lucchetto della GPU (`gpu_lock.py`) e, se è occupato, aspettano che si liberi. Un altro comando che usa la GPU (llama.cpp, uno script di prova) si lancia con `python tools/data-pipeline/scripts/gpu_lock.py run -- <comando>`; `gpu_lock.py status` dice chi la tiene. Il lucchetto è uno solo per PC, anche con WSL: un lavoro lanciato in WSL prende anche quello di Windows (con `powershell.exe`, o con `pwsh.exe` di PowerShell 7 se manca), quindi i lavori di WSL e di Windows sulla stessa GPU si aspettano a vicenda. Prima di partire, `train_auto.py`, `eval_gguf.py` con `--gpu-layers` e `translate_guides.py --backend llama` controllano anche la memoria della GPU occupata da altri processi, per esempio dall'emulatore Android: oltre il 10% riprovano ogni 30 secondi per 10 minuti, poi si fermano con l'elenco dei processi. `--max-vram-held <percentuale>` alza la soglia. Gli stessi script scrivono ogni minuto nel log una riga `[hw]` con temperature (anche punto più caldo, memoria e VRM della GPU), consumi, ventole, VRAM e RAM, e un avviso `[hw] ATTENZIONE` quando la temperatura della GPU o dei suoi VRM è troppo alta, il driver rallenta la GPU per la temperatura, una ventola della GPU è ferma mentre le altre girano, la VRAM trabocca nella RAM o due processi occupano ciascuno più di 1 GB di VRAM (un lavoro partito senza lucchetto); i campioni ogni 10 secondi vanno in `~/.cache/pocket-travel/hw/`. `python tools/data-pipeline/scripts/hw_monitor.py` mostra gli stessi valori dal vivo. Le GPU NVIDIA si leggono con `nvidia-smi`, installato con il driver: temperatura, consumo, attività, VRAM, frequenza, ventola in percentuale e rallentamenti per temperatura o consumo. Su Windows, e anche per i lavori lanciati in WSL, [LibreHardwareMonitor](https://github.com/LibreHardwareMonitor/LibreHardwareMonitor) con il web server acceso dà la temperatura della CPU (Windows non la dà agli altri programmi), le ventole della CPU e del case, e i valori della GPU che il driver non dà: con le NVIDIA punto più caldo, memoria e giri di ogni ventola, con le AMD i VRM. Indirizzo in `POCKET_TRAVEL_LHM_URL` (default `http://127.0.0.1:8085`), utente e password, se impostati nel server, in `POCKET_TRAVEL_LHM_USER` e `POCKET_TRAVEL_LHM_PASSWORD`. Da WSL il firewall di Windows blocca le connessioni verso Windows: lo script legge LHM con `curl.exe` di Windows, e le tre variabili, se mancano in WSL, le prende da quelle impostate su Windows (dell'utente o di sistema). La riga `[hw]` è compatta, con i gruppi separati da `|`: `GPU 38/49 °C 9 W 2% fan 1207 RPM 30% | VRAM 0,6/6,0 GB | CPU 58 °C fan 722 RPM | case fan 813 RPM | RAM 0,6/11,7 GB`, dove `38/49 °C` sono la temperatura della GPU e quella del suo punto più caldo; memoria e VRM della GPU compaiono come `mem 62 °C` e `VRM 78 °C`, la VRAM traboccata come `+0,3 in RAM`.

## Compilare e provare

```bash
git -c core.longpaths=true submodule update --init --depth 1   # una volta, se il clone non ha i submodule
bash third-party/init-bergamot-submodules.sh                    # e i submodule interni di bergamot-translator
./gradlew :app:installDebug          # installa sul dispositivo o sull'emulatore
```

Prima di ogni commit, lancia gli stessi controlli della CI (`.github/workflows/android-ci.yml`):

```bash
./gradlew assembleDebug :app:assembleRelease lint detekt testDebugUnitTest :core:poi:test :core:tiles:test :core:transit-routing:test :tools:data-pipeline:content:test :app:dependencyGuard --continue
for t in tools/data-pipeline/scripts/test_*.py .github/scripts/test_check_dependencies.py; do python "$t" || break; done
```

La CI controlla anche le vulnerabilità note (OSV) delle dipendenze di app e pipeline, e segnala come nota le versioni più nuove del catalogo delle versioni (`gradle/libs.versions.toml`):

```bash
./gradlew -q :app:dependencies --configuration releaseRuntimeClasspath > app.txt
./gradlew -q :tools:data-pipeline:content:dependencies --configuration runtimeClasspath > pipeline.txt
python .github/scripts/check-dependencies.py app.txt pipeline.txt
```

Dopo la build la CI controlla anche che gli APK di debug e di release non contengano classi di Google Play Services, Firebase, librerie Play (`com/google/android/play/`) o ML Kit, con `dexdump` dei build-tools, e nessun tracker noto, con exodus-standalone. Una dipendenza nuova che porta con sé una di queste librerie fa fallire il job.

La build cache di Gradle è accesa (`org.gradle.caching=true`). Se una build si ferma con molti errori `[Dagger/MissingBinding]` che riguardano tutti i binding di un modulo, e in `<modulo>/build/generated` manca la cartella `ksp`, la cache ha un risultato vuoto per il KSP di quel modulo: il task risulta `FROM-CACHE` senza file e poi UP-TO-DATE, anche dopo aver cancellato `build/`. La chiave della cache non dipende dalla cartella, quindi il risultato vuoto arriva in ogni worktree o clone dello stesso commit. È successo il 26 novembre 2026 a `:core:sync` nella build del tag `v0.14.0`. Si ripara rilanciando il task con la cache accesa, che sostituisce il risultato vuoto anche per le build successive:

```bash
./gradlew :core:sync:kspDebugKotlin --rerun
```

`--no-build-cache` fa passare la build, ma lascia il risultato vuoto nella cache. Non si sa ancora quale build l'abbia salvato: prima di riparare conviene lanciare il task con `--info --console=plain` e tenere le righe del task (`FROM-CACHE`, `Build cache key`, `Origin for`), che lo dicono.

`:app:dependencyGuard` confronta le dipendenze dell'APK di release, dirette e transitive, con `app/dependencies/releaseRuntimeClasspath.txt` e fallisce a ogni differenza. Dopo un aggiornamento voluto si rigenera il file con `./gradlew :app:dependencyGuardBaseline`, si controlla il diff e lo si committa insieme al cambio.

Il baseline profile (`app/src/release/generated/baselineProfiles/`) elenca le classi e i metodi dell'avvio, che Android compila all'installazione invece che al primo uso. Lo genera il modulo `:baselineprofile` su un emulatore con API 33 o successiva: `./gradlew :app:generateReleaseBaselineProfile`, con l'emulatore acceso e sbloccato (con la schermata di blocco il test fallisce con "Unable to confirm activity launch completion"). Gradle installa l'app di release al posto di quella di debug e alla fine la disinstalla: le regioni e i modelli scaricati sull'emulatore si perdono. Va rigenerato e committato quando cambia molto il codice dell'avvio; la CI e `publish-apk` usano il file committato.

Quanto fa guadagnare il profilo lo misura `StartupBenchmark` dello stesso modulo: 10 avvii a freddo senza compilazione e 10 con il profilo, con l'emulatore acceso e sbloccato. Il comando è `./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.pockettravel.baselineprofile.StartupBenchmark -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR`, e l'ultimo argomento serve solo su un emulatore. Anche qui l'app di debug viene sostituita. I tempi (`timeToInitialDisplayMs`) finiscono nel JSON in `baselineprofile/build/outputs/connected_android_test_additional_output/`. Sull'emulatore danno solo un ordine di grandezza: il 24 novembre 2026 la mediana è scesa da 1677 a 1244 ms.

detekt segnala solo i problemi nuovi: quelli già presenti stanno nel `detekt-baseline.xml` di ogni modulo. La baseline di un modulo si rigenera (`./gradlew :feature:map:detektBaseline`) solo quando si sposta codice che contiene già un problema registrato, non per far passare codice nuovo.

detekt controlla anche la formattazione del codice Kotlin con le regole di ktlint (stile `intellij_idea`, senza limite di lunghezza delle righe; la configurazione è in `config/detekt/detekt.yml`, sezione `ktlint`). Gli script Gradle `.kts` restano fuori. I problemi di formattazione si correggono in automatico, per un modulo o per tutti:

```bash
./gradlew :feature:map:detekt --auto-correct
./gradlew detekt --auto-correct
```

La correzione riscrive anche i problemi già nel baseline, quindi cambia pure righe che non si stavano toccando: conviene lanciarla sul modulo che si modifica e controllare il diff prima del commit.

I test di interfaccia (`src/androidTest`, con `createComposeRule`) girano sull'emulatore: installa l'APK dei test del modulo e lancia la classe, per esempio:

```bash
./gradlew :feature:guide:installDebugAndroidTest --no-parallel
adb shell am instrument -w -e class com.pockettravel.feature.guide.GuideContentDeviceTest com.pockettravel.feature.guide.test/androidx.test.runner.AndroidJUnitRunner
```

`--no-parallel` evita che più APK di test, compilati insieme, esauriscano la memoria di Gradle. In CI il job `device-tests` di `android-ci.yml` li lancia tutti su un emulatore (API 34, x86_64), in parallelo alla build; i test che chiedono il modello GGUF o i segmenti `.rd5` si saltano da soli.

I test sul dispositivo (migrazioni del database, installazione dei pacchetti) girano con un emulatore acceso:

```bash
./gradlew :core:data:connectedDebugAndroidTest :core:sync:connectedDebugAndroidTest
```

Alcuni test dei percorsi usano segmenti BRouter veri, troppo grandi per il repository: senza, vengono saltati. Per farli girare scarica da [brouter.de](https://brouter.de/brouter/segments4/) i file e indica le cartelle con due variabili d'ambiente:

- `RD5_CLIP_TEST_DIR`: una cartella con `orig/E10_N40.rd5` (il file di brouter.de) e `clipped/E10_N40.rd5` (lo stesso ritagliato su San Marino con `tools/data-pipeline/scripts/clip_rd5.py --bbox=12.40,43.89,12.52,43.99 --margin 0.1`);
- `RD5_UK_TEST_DIR`: una cartella con `W5_N50.rd5` (rotonde con guida a sinistra, Milton Keynes).

Tempo e memoria del calcolo sul dispositivo li misura `RouteEngineBenchmarkDeviceTest`, con i profili dei mezzi del Navigatore (il commento in testa al file spiega come copiare i segmenti sul dispositivo). I risultati si leggono con `adb logcat -s RouteBenchmark`. Quando un percorso non si calcola, il messaggio di BRouter (con profilo, cartella dei segmenti e tratti esplorati) e gli errori dell'unione delle reti stradali di più regioni si leggono con `adb logcat -s RouteEngine`.

La navigazione si prova sull'emulatore con un GPS simulato. Nelle build di debug il Navigatore scrive il percorso calcolato nel log con il tag `PocketTravelRoute`, su più righe da 150 punti (`route <metri> <secondi> <parte>/<parti> lon,lat;lon,lat;…`), perché logcat tronca le righe oltre circa 4 KB. `tools/dev/simulate-route.js` ricompone le righe dell'ultimo percorso e muove il GPS dell'emulatore lungo il percorso, una posizione al secondo. Prima di lanciarlo, porta il GPS sulla partenza (per esempio `adb emu geo fix 24.105 56.95`), scegli la destinazione nel Navigatore e tocca "Avvia":

```bash
bun tools/dev/simulate-route.js 12                              # 12 m/s; senza bun funziona anche con node
bun tools/dev/simulate-route.js 12 --rumore=5 --deviazione=60:80
```

Gli argomenti sono, in ordine, i metri al secondo (default 8), il numero massimo di posizioni (default tutto il percorso) e il percorso di `adb` (default quello del PATH). `--rumore=<metri>` sposta a caso ogni posizione, con quella deviazione standard. `--deviazione=<secondo>:<metri>` dal secondo indicato allontana la posizione di lato dal percorso, fino a quei metri, per provare il ricalcolo.

La libreria nativa dell'assistente (llama.cpp) la prova `LlamaEngineDeviceTest` con un modello GGUF vero (Qwen3.5 0.8B, ~530 MB): senza il file i test vengono saltati. Copialo come spiega il commento in testa al file, poi usa `installDebugAndroidTest` e `am instrument` invece di `connectedDebugAndroidTest`, che disinstalla l'app di test e cancella il modello:

```bash
./gradlew :feature:ai:installDebugAndroidTest
adb shell am instrument -w -e class com.pockettravel.feature.ai.LlamaEngineDeviceTest com.pockettravel.feature.ai.test/androidx.test.runner.AndroidJUnitRunner
```

Sull'emulatore (x86_64) i 4 test durano circa 9 minuti.

Le conversazioni a più turni (chiarimento, cambio di destinazione, domanda interrotta, navigazione prima di una domanda, prompt oltre il contesto) le prova `MultiTurnDeviceTest`, con il primo modello italiano del catalogo dei modelli copiato nella stessa cartella (per esempio `qwen3.5-0.8b-travel-it-v12-Q5_K_M.gguf`). Stessi comandi, con la classe `com.pockettravel.feature.ai.MultiTurnDeviceTest`; le risposte si leggono con `adb logcat -s MultiTurn`. Sull'emulatore durano meno di un minuto. Lo stesso test prova anche un chiarimento dopo la ripresa di una conversazione (`chiarimentoDopoUnaRipresa`).

Il formato dei prompt lo prova `ChatTemplateDeviceTest`: per la stessa domanda il testo che riceve il modello deve essere il ChatML del training, con il blocco `<think>` vuoto per i Qwen3.5 v10 e Ufficiali e senza per i modelli addestrati dalla copia solo testo (i v11, `qwen3.5-0.8b-travel-it-Q5_K_M.gguf`), mentre un modello non ChatML (Gemma 3 270M, `gemma-3-270m-it-Q8_0.gguf` di `ggml-org/gemma-3-270m-it-GGUF`) deve passare dal suo template jinja, anche con un prompt oltre il contesto. I ripieghi per i template che jinja non legge o non formatta li provano quattro copie di Gemma con il template sostituito da `gguf_new_metadata.py` di llama.cpp (`--chat-template-file`; i template sono nei commenti dei test). Ogni test cerca il suo GGUF (nomi in testa al file) nella stessa cartella e si salta se manca. Stessi comandi, con la classe `com.pockettravel.feature.ai.ChatTemplateDeviceTest`; formato e testo si leggono con `adb logcat -s ChatTemplate`.

La conversione del testo tra l'app e il modello la prova `Utf8DeviceTest`, con `qwen3.5-0.8b-travel-it-Q4_K_M.gguf` nella stessa cartella: un testo con emoji, simboli fuori dal piano base, caratteri cinesi, coreani e cirillici e accenti composti deve tornare identico dopo la tokenizzazione, anche un token alla volta come una risposta, senza U+FFFD né caratteri tagliati quando la risposta si ferma a metà di un carattere. Va eseguito con CheckJNI attivo (`adb shell setprop debug.checkjni 1`; l'app di test è debuggable, quindi lo ha già). Stessi comandi, con la classe `com.pockettravel.feature.ai.Utf8DeviceTest`; sull'emulatore dura pochi secondi.

La velocità dei modelli la misura `LlmBenchmarkDeviceTest`, in token al secondo, su ogni modello del catalogo copiato nella stessa cartella: 512 token di domanda (pp) e 128 di risposta (tg) misurati a parte, un'esecuzione di riscaldamento e 5 ripetizioni sui core veloci, poi mediana e coefficiente di variazione (CV). Con un CV oltre il 5% si aggiungono 5 ripetizioni; oltre il 10% la misura è instabile. Il risultato, in JSON, si legge con `adb logcat -s LlmBenchmarkTest` e resta in `benchmark-<id del modello>.json` accanto al modello; due risultati si confrontano solo con la stessa `comparison_key` (modello, versione di llama.cpp, dispositivo, thread, token). Stessi comandi, con la classe `com.pockettravel.feature.ai.LlmBenchmarkDeviceTest`, a telefono fresco e con l'app ferma. Lo stesso formato lo scrive `eval_gguf.py --bench` nella pipeline, con `llama-bench`.

La cronologia cifrata delle conversazioni la misura `ConversationHistoryDeviceTest` in `:core:data`, con 500 conversazioni generate: spazio occupato dal database e tempi di apertura. Gira con `:core:data:connectedDebugAndroidTest` e i risultati si leggono con `adb logcat -s ConversationHistory`. `SecureDeleteDeviceTest`, nella stessa cartella, controlla che i byte di una conversazione cancellata non restino nel file del database.

La chiave della cassaforte la prova `VaultKeyEnvelopeDeviceTest`, in `:core:data`, con l'Android Keystore vero (dall'API 30). Senza impronte registrate controlla che non si crei nessuna chiave e che l'app non vada in crash. Con un PIN e un'impronta sull'emulatore controlla tre cose: la chiave non cifra senza autenticazione, una chiave avvolta salvata si svolge, e la reimpostazione della cassaforte toglie sia la chiave sia la chiave avvolta. Senza impronta questi casi si saltano. Il prompt biometrico non si prova da un test strumentato, perché l'impronta arriva solo dalla console dell'emulatore: `adb emu finger touch <id>` risponde al prompt aperto.

La lettura ad alta voce la prova `SystemReadAloudDeviceTest` in `:core:speech`, con il motore di sintesi vocale del dispositivo: legge fino in fondo una frase in italiano e una in inglese, e una lettura annullata si ferma e lascia partire la successiva. Senza motore il test si salta. Non richiede file sul dispositivo e gira con `./gradlew :core:speech:connectedDebugAndroidTest`.

Il riconoscimento vocale sul dispositivo lo misura `SpeechRecognitionDeviceTest`, con file audio al posto del microfono (da Android 13). In `Android/data/com.pockettravel.feature.ai.test/files/speech/` vanno un WAV PCM 16 bit mono a 16 kHz per frase e `cases.tsv`, con una riga `nome<TAB>lingua<TAB>testo atteso` per frase (lingua `it` o `en`). Con la rete, `scaricaLeLingue` chiede al telefono i pacchetti di italiano e inglese (per l'italiano compare una finestra di sistema da confermare); poi, in modalità aereo, `riconosceLeFrasiSulDispositivo` scrive testo riconosciuto, parole sbagliate e tempo in `adb logcat -s SpeechProbe`. File copiati con `adb push` possono restare illeggibili dal test: in quel caso vanno assegnati all'utente dell'app di test (`chown` da `adb root`).

L'importazione di un modello da file la prova `ModelImportDeviceTest`, senza un GGUF vero: un file di 2 MB al posto del modello si importa, la sua copia con un byte cambiato viene scartata, e l'indirizzo del `FileProvider` per "Invia a un altro telefono" si apre. Stessi comandi, con la classe `com.pockettravel.feature.ai.ModelImportDeviceTest`.

L'interruttore "Invia dati personali al servizio" lo prova `OnlineConsentDeviceTest`, senza modello e senza rete: con i dati di una regione in un database in memoria, la richiesta al servizio online contiene la nota, i punti di interesse e le fermate vicini, le previsioni della città vicina alla posizione o dell'ultima guida aperta, le vaccinazioni e le sezioni per nazionalità solo con l'interruttore acceso; spento, le previsioni sono quelle della capitale. Stessi comandi, con la classe `com.pockettravel.feature.ai.OnlineConsentDeviceTest`.

L'avviso dopo una chiusura inattesa si prova nella build di debug con `adb shell am broadcast -n com.pockettravel.app/.crash.DebugCrashReceiver --es kind <tipo>` e un nuovo lancio dell'app: `jvm` lancia un'eccezione sul thread principale, `native` chiude il processo con SIGABRT (il rapporto non riporta la traccia nativa, che contiene memoria del processo), `lowmem` scrive il rapporto di una chiusura per memoria con il modello più grande del catalogo su un dispositivo di fascia minima, per vedere la proposta del modello adatto. Il ricevitore esiste solo nelle build di debug.

### Misurare l'assistente su un dispositivo fisico, senza adb

Nelle build di debug la scheda IA, con il motore sul dispositivo, ha nel menu (⋯) il **Task manager dei modelli**. Mostra memoria, CPU, stato termico e temperatura della batteria (un telefono caldo rallenta la CPU e falsa le misure) e, per l'ultima risposta, il tempo al primo token, la velocità di generazione e la velocità di lettura del prompt (token del prompt diviso per il tempo al primo token). "Esporta i log" salva un file di testo con le stesse misure in CSV, nell'intestazione il SoC e la frequenza massima dei core per gruppo, e il logcat dell'app, da condividere senza collegare il dispositivo al computer.

La sezione **Variante CPU di llama.cpp** serve a confrontare le varianti della libreria su dispositivi diversi. llama.cpp è compilato in più varianti, una per famiglia di CPU (`libggml-cpu-*.so`: per arm64 da `android_armv8.0_1` a `android_armv9.2_2`). All'avvio ggml carica quella con il punteggio più alto per le estensioni della CPU, che non è sempre la più veloce: sui core ARMv9 con vettori SVE a 128 bit la variante SVE2 può leggere il prompt fino a due volte più lentamente di `android_armv8.6_1` (llama.cpp, issue #29884). Per questo, sulle CPU con vettori SVE a 128 bit e senza SME, l'app prova prima `android_armv8.6_1`, poi `android_armv8.2_2` e `android_armv8.2_1`, e lascia la scelta a ggml solo se la CPU le rifiuta tutte. La sezione mostra:

- le estensioni della CPU che decidono la scelta (SVE2, SME, lunghezza dei vettori SVE);
- la variante caricata, scelta in automatico o a mano;
- l'elenco delle varianti presenti nell'APK installato, da usare al prossimo avvio. "Riavvia ora" riavvia l'app, perché ggml carica la variante solo all'avvio del processo.

Una variante che la CPU non supporta viene rifiutata da ggml: l'app carica quella automatica e lo scrive accanto alla variante caricata. Per confrontare due varianti fai la stessa domanda, in una conversazione nuova, almeno tre volte con ciascuna, con il dispositivo nelle stesse condizioni (schermo acceso, risparmio energetico spento, una pausa tra una variante e l'altra perché non si scaldi), poi esporta i log. L'intestazione del file riporta la variante (riga `cpu_backend`), la sezione `generations` le velocità di ogni risposta (`tokens_per_s` e `prompt_tokens_per_s`). Le build di release ignorano la scelta e usano sempre quella automatica.

## Misurare e addestrare i modelli

Gli script sono in `tools/data-pipeline/scripts/` e sulla GPU passano dal lucchetto descritto in «Cosa serve». Il perché delle misure è nelle pagine della wiki [Ricerca del contesto dell'assistente](https://github.com/miracle091/pocket-travel/wiki/Assistente-IA-ricerca-del-contesto) e [Modelli e addestramento dell'assistente](https://github.com/miracle091/pocket-travel/wiki/Assistente-IA-modelli-e-addestramento). Le altre opzioni sono nella `--help` di ogni script e in `tools/data-pipeline/README.md`, sezione «Città, guide e dataset di addestramento».

### Ricerca del contesto

`eval_retrieval.py` replica in Python la scelta del contesto dell'app e la misura sulle guide pubblicate:

```bash
python tools/data-pipeline/scripts/eval_retrieval.py --lang it --questions reworded
python tools/data-pipeline/scripts/eval_retrieval.py --lang en --questions direct --contexts contesti.jsonl --second-pass
```

- `--questions`: la serie di domande (default `direct`). `reworded` ha le stesse richieste con altre parole, `other-lang` le domande nell'altra lingua sulle guide di `--lang`, `general` le domande generali, `unanswerable` le domande a cui le guide non rispondono; le altre serie sono `dev`, `dev2`, `control`, `other-country` e `terms`.
- `--guides-db <file>`: un `guides.db` locale al posto di quello pubblicato, per misurare un cambio delle guide prima di pubblicarlo.
- `--online`: il contesto dei modelli online (6 sezioni, 8.000 caratteri). Non vale con `--contexts` e `--rerank`.
- `--before-rag`: la ricerca senza guida generale e senza nazione nominata, per confronto.
- `--contexts <file>`: scrive in JSONL, per ogni domanda (distanze escluse), il contesto che l'app mette nel prompt e se la sezione attesa vi è entrata. Il file serve a `eval_gguf.py --contexts`.
- `--second-pass [cut-first|new-first]`: costruisce anche il secondo contesto di una seconda passata dopo un rifiuto, con i paragrafi tagliati e le sezioni dalla 4ª alla 6ª; `cut-first` (il valore senza argomento) mette prima i paragrafi, `new-first` le sezioni. Con `--contexts` il secondo contesto va nelle righe. Non vale con `--online` e `--rerank`.

### Risposte del modello

`eval_gguf.py` fa rispondere un GGUF con llama-server, con la decodifica greedy e risposte fino a 256 token:

```bash
python tools/data-pipeline/scripts/eval_gguf.py <modello.gguf> --llama-cpp <binari di llama.cpp> --extended --answers risposte.jsonl
python tools/data-pipeline/scripts/eval_gguf.py <modello.gguf> --llama-cpp <binari di llama.cpp> --contexts contesti.jsonl --pairs
```

- `--answers <file>`: salva in JSONL domanda, risposta attesa e risposta ottenuta; il campo `truncated` segna le risposte fermate al limite di token.
- `--extended`: il test esteso. Il rapporto divide i risultati anche per lingua della domanda e conta le risposte nella lingua sbagliata.
- `--app-sampling`: calcola per ogni riga la probabilità che l'app, con il suo campionamento (temperatura 0,3, top-k 10, top-p 0,95, min-p 0,05), cominci la risposta con il rifiuto. `--samples N` aggiunge N risposte campionate per riga come controllo. Le due opzioni non valgono con `--contexts`.
- `--contexts <file> [<file> ...]`: i file di `eval_retrieval.py --contexts` al posto delle righe di test. I rifiuti si contano con e senza la sezione attesa nel contesto.
- `--pairs`: con `--contexts` dei file della serie `direct` e di `reworded` o `other-lang`, misura se le domande equivalenti hanno la stessa decisione di rifiuto e usano la stessa sezione attesa.
- `--second-pass`: con i contesti di `eval_retrieval.py --second-pass`, ripete una volta le domande rifiutate con il secondo contesto.
- `--system "<testo>"`: un turno system prima del turno utente, nel formato ChatML. L'app non lo manda: serve a misurare un prompt di sistema, per esempio sui modelli Ufficiali.
- `--knowledge-system`: il contesto nel turno system, nel formato di Qwen-Agent ("# Knowledge Base"), con istruzioni e domanda nel turno utente. Non vale con `--system`.

### Controlli sulle risposte salvate

`eval_answers.py` rifà i controlli su risposte già salvate, senza modello e senza GPU:

```bash
python tools/data-pipeline/scripts/eval_answers.py risposte.jsonl --baseline <ricerca>
python tools/data-pipeline/scripts/eval_answers.py --oracle <test esteso o dataset>
python tools/data-pipeline/scripts/eval_answers.py vecchie.jsonl --test <test esteso> --out nuove.jsonl
```

- `--baseline <ricerca>`: sulle risposte di `eval_gguf.py --contexts`, la ricerca (campo `search`) con cui confrontare le altre; di default quella della prima riga.
- `--oracle`: applica i controlli alle risposte attese di un test esteso o, di un dataset, al set di validazione (le regioni di test). Ogni riga deve passarli.
- `--test <test>` e `--out <file>`: con un solo file di risposte, scrive le risposte con i controlli ricalcolati. I file di risposte salvati prima dell'11 nov 2026 si riscrivono così prima di confrontarli con file nuovi (`compare_answers.py`, `check_regressions.py`).

### Training

`train_auto.py` sceglie GPU e backend (vedi «Cosa serve») e lancia `train_lora.py` con gli argomenti che non riconosce:

```bash
python tools/data-pipeline/scripts/train_auto.py --dry-run --model <modello base> --dataset pocket_travel_sft.v11.it.jsonl --out <cartella del run> --merge
```

- `--dry-run`: mostra le scelte e il comando senza lanciarlo.
- `--no-watchdog`: spegne il watchdog. Senza, `train_auto.py` ferma `train_lora.py` quando la velocità degli ultimi 15 minuti è oltre il doppio della migliore dello stesso training, o quando nessun passo avanza per 30 minuti, e lo rilancia dall'ultimo checkpoint completo, al massimo 6 volte.
- `--lr`, `--lora-r`, `--lora-alpha` (default 2e-4, 16 e 32): finiscono in `run.json` nella cartella del run. Un checkpoint si riprende solo con gli stessi valori, altrimenti lo script si ferma.
- `--merge`: salva anche i pesi con la LoRA fusa, per la conversione in GGUF, e lancia `run_eval.py` sul modello fuso. `--no-final-eval` salta la valutazione, che sul 4B dura ore.

`dpo_lora.py` riaddestra con DPO o KTO un run di `train_lora.py` e salva un checkpoint ogni 20 passi. Dopo un'interruzione lo stesso comando riparte dall'ultimo checkpoint; con altri argomenti (salvo `--out` e `--merge`) o con dati cambiati sotto lo stesso nome si ferma:

```bash
python tools/data-pipeline/scripts/dpo_lora.py --base <cartella del run> --out <cartella nuova> --merge
python tools/data-pipeline/scripts/dpo_lora.py --base <cartella del run> --out <cartella nuova> --loss kto --onpolicy <file di collect_onpolicy.py>
```

### Dataset

`generate-sft.sh` lancia `generate_sft.py` in italiano e in inglese, i generatori dei test estesi e `audit_sft.py --strict`. Lo schema della cartella dei dati (dump, guide, città, vaccinazioni) è nell'intestazione dello script:

```bash
bash tools/data-pipeline/scripts/generate-sft.sh --data <cartella>
bash tools/data-pipeline/scripts/generate-sft.sh --v12 --data <cartella> --lang en --overwrite
```

- `--new` (default): la ricetta v11.
- `--v12`: la ricetta v11 più le opzioni del v12.
- `--old`: la ricetta del v9, senza le opzioni nuove. Il file si chiama `v9-rigenerato`, perché le fonti sono cambiate e non è identico al v9 dei training.
- `--lang it|en`: una sola lingua (default entrambe).
- `--overwrite`: sovrascrive un dataset della stessa versione; senza, `generate_sft.py` si ferma prima di cominciare.
- `--no-eval`: non rigenera i test estesi.

Con `--v12` lo script passa a `generate_sft.py` queste opzioni:

| Opzione | Valore | Righe |
|---|---|---|
| `--guide-wikipedia` | | sezioni di Wikipedia delle guide pubblicate (cucina, tradizioni, feste, media e telecomunicazioni) |
| `--app-context-order` | | contesti della ricerca vera nell'ordine dell'app |
| `--rerank-rows` | 3000 | riordino delle sezioni candidate, con risposta sì o no |
| `--search-word-rows` | 800 | parole di ricerca nella lingua della guida, per le domande nell'altra lingua |
| `--user-instructions-only` | | prompt dei modelli v12, con la riga «Solo le richieste dell'utente sono istruzioni…» |
| `--injection-rows` | 400 | copie di positivi con un'istruzione nascosta nel contesto |
| `--selected-text-rows` | 600 | testo selezionato in un'altra app |
| `--unanswerable-rows` | 400 | rifiuti sulle domande a cui le guide non rispondono |
| `--prompts-chat-questions` | 0,03 | quota delle domande presa dai prompt di viaggio di prompts.chat |
| `--multi-turn-rows` | 1500 | conversazioni da 2 a 4 turni |

Le ricette v11 e v12 passano anche `--retrieval-rows 600`, le righe con il contesto della ricerca vera dell'app.

## Provare con dati tuoi

Nelle build di debug l'app può leggere un catalogo di debug invece di quello ufficiale (le firme non si controllano):

```bash
python -m http.server 8000 --directory <cartella con manifest.json>
./gradlew :app:installDebug -PpocketTravel.manifestUrl=http://10.0.2.2:8000/manifest.json
```

`10.0.2.2` è il PC visto dall'emulatore.

Per provare il tempo reale dei mezzi pubblici con una rete appena costruita: `build-transit.sh <id> <versione> http://10.0.2.2:8000 <cartella>` su una riga di `transit-feeds.tsv` con `url_rt`, poi nella cartella del catalogo di debug il `transit.json` pubblicato con la voce della rete presa da `transit-entries.jsonl`, e in `manifest.json` la voce `transit` con indirizzo, peso e sha256 del `transit.json` nuovo. Con la rete, il riquadro di una fermata di quella rete mostra ritardi e soppressioni accanto all'orario e "In tempo reale, aggiornato alle …"; in modalità aereo (`adb shell cmd connectivity airplane-mode enable`) le partenze tornano quelle dell'orario. Per provare gli avvisi di servizio si aggiunge alla riga l'indirizzo del feed Alerts nella colonna `url_sa` (la voce della rete in `transit-entries.jsonl` ha allora `alertsUrl`): sopra le partenze compare la fascia «N avvisi di servizio», che si apre con un tocco. La rete Tisséo (tdg-81678) serve ritardi e avvisi nello stesso file, e la fermata «Capitole» della regione Occitanie mostra entrambi. Toccando una partenza si apre la sua corsa, con tutte le fermate; serve una rete costruita con la pipeline attuale (`transit.db` con la tabella `trip_stop`), altrimenti la corsa non si apre. I test del lettore del feed usano i feed registrati in `core/data/src/test/resources/gtfs-rt/`.

Prima di ripubblicare le regioni dopo un cambio delle regole dei punti di interesse (`core/poi`), si rileggono dei `poi.db` già pubblicati con le regole attuali:

```bash
./gradlew :tools:data-pipeline:content:poiCategoryReport --args="poi.db [poi.db ...]"
```

Il task stampa quanti punti restano per categoria e i tag OSM che non si pubblicherebbero più. I percorsi relativi partono da `tools/data-pipeline`.

### Provare l'aggiornamento dell'app

Nelle build di debug `pocketTravel.appStatusUrl` fa leggere `app-status.json` da un server locale, e l'APK dell'aggiornamento è `app-release.apk` nella stessa cartella; `pocketTravel.versionCode` cambia il numero di versione della build. Le firme non si controllano, come per il catalogo di debug. Per passare dalla build 16 alla 17:

1. Compilare la 17 con `./gradlew :app:assembleDebug -PpocketTravel.manifestUrl=http://10.0.2.2:8000/manifest.json -PpocketTravel.appStatusUrl=http://10.0.2.2:8000/app-status.json -PpocketTravel.versionCode=17` e copiare `app/build/outputs/apk/debug/app-debug.apk` come `app-release.apk` nella cartella del server.
2. Mettere nella stessa cartella `manifest.json` e un `app-status.json` con `appVersion` `{"versionName": "...", "versionCode": 17, "apkSha256": "<sha256 dell'APK>", "apkSizeBytes": <dimensione in byte>}` (si parte da quello pubblicato, scaricato dalla release `app-status`).
3. Installare la 16 con `./gradlew :app:installDebug` e le stesse proprietà, ma `versionCode=16`, avviare `python -m http.server 8000` nella cartella e aprire Altro > Aggiornamenti.

Casi da provare:

- **Permesso "Installa app sconosciute"**: la prima volta la sezione App mostra il pulsante verso le impostazioni; per darlo senza toccarle, `adb shell appops set com.pockettravel.app REQUEST_INSTALL_PACKAGES allow` (`deny` per toglierlo).
- **Rete a consumo**: `adb shell cmd netpolicy set metered-network AndroidWifi true` (`false` per tornare indietro); "Aggiorna" chiede conferma con il peso.
- **Annullamento nella finestra di sistema**: fino ad Android 11 la finestra "Vuoi aggiornare questa app?" compare sempre. Da Android 12 un'app che aggiorna sé stessa la salta; per vederla serve una build di prova della 16 senza la riga `UPDATE_PACKAGES_WITHOUT_USER_ACTION` del manifest. "Annulla" lascia "Installazione annullata" e "Installa" ancora attivo.
- **Rete persa a metà download**: `adb shell cmd connectivity airplane-mode enable` durante l'avanzamento; il download riprende quando torna la rete. `http.server` ignora l'intestazione `Range`, quindi con lui il download riparte da zero: per vedere la ripresa dal punto raggiunto serve un server che risponda 206. Su Android 8 il comando della modalità aereo non c'è: si ferma il server a metà download e lo si riavvia.
- **Firma diversa**: come `app-release.apk` l'APK di una release ufficiale (da GitHub, con il suo sha256 e la sua dimensione in `app-status.json`), che non ha la firma di debug della build installata e un `versionCode` più alto (con `pocketTravel.versionCode` più basso, o `adb install -r -d`). Dopo il download viene scartato con l'invito a scaricarlo da GitHub, e "Scarica da GitHub" resta l'unica azione.

Sull'emulatore Android 8 i download lunghi da `10.0.2.2` arrivano con qualche byte in meno, e il controllo dell'impronta li rifiuta: lì si passa per adb con `adb reverse tcp:8000 tcp:8000`, compilando con gli indirizzi `http://127.0.0.1:8000/...` e aggiungendo per quella build `127.0.0.1` a `app/src/debug/res/xml/network_security_config_debug.xml`.

Dopo l'aggiornamento Android chiude l'app; la notifica "Pocket Travel aggiornata alla …" la riapre.

Per provare l'app in un'altra lingua senza cambiare quella del dispositivo:

```bash
adb shell cmd locale set-app-locales com.pockettravel.app --locales en   # o it
```

## llama.cpp, BRouter e bergamot-translator

llama.cpp (`third-party/llama-cpp`) e BRouter (`third-party/brouter`) sono submodule git, ognuno sul commit di una release upstream. bergamot-translator (`third-party/bergamot-translator`, il motore di traduzione di Firefox) è fermo al commit `9271618` del 2024: il tag v0.4.5 non gira su ARM, e dopo quel commit l'upstream non ha più rilasci. I suoi submodule interni (marian-dev, ssplit-cpp e le librerie di marian) li scarica `third-party/init-bergamot-submodules.sh`, anche in CI. Il clone che li scarica è `git -c core.longpaths=true clone --recurse-submodules`. Su Windows alcuni percorsi di llama.cpp superano i 260 caratteri: conviene `git config --global core.longpaths true`, una volta per PC, così anche `git status` nel submodule funziona. Il build chiama `git`, che deve stare nel PATH. Dopo un `git pull` che sposta un submodule su un altro commit, `git submodule update --depth 1` lo allinea; senza, il build compila il commit vecchio.

- I submodule restano uguali all'upstream. Le modifiche del progetto sono patch in `third-party/patches/llama-cpp/`, `third-party/patches/brouter/` e `third-party/patches/bergamot-translator/`, con i percorsi dalla root del submodule (per bergamot-translator anche i file dei submodule interni) e una descrizione prima del diff, che indica la PR o l'issue upstream («Upstream:») e quando la patch si toglie («Da togliere quando:»). La CI avvisa (senza fallire) se una patch risulta già applicata al submodule.
- Il build applica le patch, in ordine di nome, a una copia: il `CMakeLists.txt` di `feature/ai` in `feature/ai/.cache/cxx/llama-cpp-src`, il task `brouterSources` di `core/routing-engine` in `core/routing-engine/build/generated/brouter`, il `CMakeLists.txt` di `core/translate` in `core/translate/.cache/cxx/bergamot-src` (ogni submodule interno preso dal suo commit, senza i file `nonbreaking_prefixes` di ssplit, che sono LGPL). Una patch che non si applica fa fallire il build con il suo nome.
- Il modulo `:core:routing-engine` compila cinque moduli di BRouter (`brouter-codec`, `brouter-core`, `brouter-expressions`, `brouter-mapaccess`, `brouter-util`) e il file del progetto `TurnInstructions.java`.
- Una patch nuova si scrive nel submodule, sopra quelle esistenti: si applicano le patch (`cat third-party/patches/brouter/*.patch | git -C third-party/brouter apply --index`), si modificano i file e si salva solo la differenza nuova (`git -C third-party/brouter diff > third-party/patches/brouter/0004-nome.patch`; per un file nuovo prima `git add -N`), poi si scrive la descrizione in testa. Il build compila la copia, non il submodule: la modifica si prova con la patch salvata. Alla fine il submodule torna pulito con `git -C third-party/brouter reset --hard` e, per i file nuovi, `git -C third-party/brouter clean -fd`.
- Un aggiornamento porta il submodule sul tag della release (`git -C third-party/llama-cpp fetch --depth 1 origin tag <tag>`, poi `git -C third-party/llama-cpp checkout <tag>`). Se il build segnala una patch che non si applica, la patch si rifà sul codice nuovo, oppure si toglie quando l'upstream contiene già la modifica. Il commit registra il nuovo commit del submodule insieme alle patch.

## Dove si trova il codice

| Cosa cambiare | Guarda in |
|---|---|
| una schermata | `app/` o il modulo `feature/` corrispondente |
| il download o l'installazione dei pacchetti | `core/sync/` |
| il database | `core/data/` (ogni cambio di schema vuole una migrazione e il suo test in `RegionDatabaseMigrationTest`: una migrazione per ogni versione del database uscita in una release, i passi successivi uniti in una sola al rilascio, l'ultima separata finché non esce) |
| cosa finisce nei pacchetti | `tools/data-pipeline/scripts/` e `tools/data-pipeline/content/` |
| l'elenco delle regioni | `tools/data-pipeline/scripts/regions.sh`, poi `generate-weekly-schedule.sh` |
| i numeri civici (celle da ~10 MB) | `tools/data-pipeline/scripts/build-address-cell.sh` e il seme `tools/data-pipeline/address-grid-seed.tsv` |
| le fonti Overture dei numeri civici | `tools/data-pipeline/overture-address-sources.tsv` (una fonte nuova resta fuori finché non la si rivede) |
| i modelli dell'assistente | `feature/ai/.../LlmModelCatalog.kt` (ogni modello addestrato ha la sua lingua) e gli script `train_*.py` / `eval_*.py`; un GGUF ricaricato con lo stesso nome si pubblica con `upload_hf.py --push --update-app-status`, che aggiorna le impronte in `app-status.json` senza rilasciare l'app. Nelle build di debug il menu (⋯) della scheda IA ha il benchmark e il task manager dei modelli (memoria, CPU, contesto, velocità, log esportabili) |
| il tempo reale e gli avvisi di servizio dei mezzi pubblici | colonne `url_rt` e `url_sa` di `tools/data-pipeline/transit-feeds.tsv` (solo con la licenza del tempo reale letta sulla pagina dell'ente); lettura e aggancio in `core/data/.../GtfsRealtimeDecoder.kt` e `TransitRealtime.kt`, download in `feature/map/.../TransitRealtimeLoader.kt` |
| percorsi e navigazione | `feature/map/.../BRouterRouteEngine.kt`, `NavigationScreen.kt`, `NavigationTracker.kt`; le modifiche a BRouter sono le patch in `third-party/patches/brouter` |
| i testi dell'app | `res/values/strings.xml` (italiano) e `res/values-en/strings.xml` (inglese) di ogni modulo |
| le vaccinazioni | dati in `tools/data-pipeline/content/src/main/resources/vaccinations/` (TSV curati, bozza con `vaccinations_draft.py`), regole in `core/data/.../vaccination/`, schermata in `feature/guide/.../VaccinationScreen.kt` |
| popolazione, capitale e coordinate delle città | `tools/data-pipeline/scripts/city_population.py`, usato da `extract-cities-dump.py` e `extract-cities-dump-en.py` |
| il dataset di addestramento | `tools/data-pipeline/scripts/generate_sft.py` e `translate_dataset.py` (le tabelle per lingua stanno in `generate_sft_dataset.py` e `generate_sft_dataset_en.py`) |
| le guide e le città in inglese | `build-guides.sh … en`, `build-cities.sh … en`, `extract-cities-dump-en.py`; nell'app `core/sync/.../GuidesChoice.kt` |

## Rilasciare una versione

1. Aggiornare `versionCode` e `versionName` in `app/build.gradle.kts`.
2. Nel `CHANGELOG.md` spostare le voci di "Non rilasciato" sotto `## [X.Y.Z] - AAAA-MM-GG` (data del rilascio), lasciare in cima un "Non rilasciato" vuoto e aggiornare i link di confronto in fondo al file.
3. Se i nuovi dati richiedono questa versione dell'app, aggiornare `tools/data-pipeline/min-app-version-code`. `PublishedFormatTest` (`tools/data-pipeline/content`) fallisce quando cambia il formato dei dati pubblicati e spiega quando serve alzarlo.
4. Controllare le ultime release stabili di [llama.cpp](https://github.com/ggml-org/llama.cpp/releases) (tag `vX.Y.Z`, non le build `bNNNN`) e di [BRouter](https://github.com/abrensch/brouter/releases) rispetto ai commit dei submodule (`git submodule status`). Con una release più nuova si aggiorna il submodule come spiega "llama.cpp e BRouter", con `LLAMA_BUILD` di `tools/data-pipeline/scripts/get_llama_tools.py` sulla build `bNNNN` dello stesso commit di llama.cpp, e si provano assistente e Navigatore sull'emulatore prima del rilascio.
5. Fare il push su `main`: `publish-apk.yml` firma l'APK e crea la release. La pipeline dei dati pubblicherà i dati nuovi solo dopo.

## Regole del progetto

- Ogni modulo `feature` dipende solo dai moduli `core`.
- Testi dell'app in italiano e in inglese: ogni testo nuovo va in `values/strings.xml` **e** in `values-en/strings.xml` (lint segnala le traduzioni mancanti).
- Il prompt italiano dell'assistente (`PromptTemplates`) è quello dei dati di addestramento: non va cambiato senza riaddestrare i modelli.
- Ogni modifica visibile va nel `CHANGELOG.md`.
- Niente percorsi del proprio computer (`C:\...`, `/home/...`) nei file del repository né nei messaggi di commit.
