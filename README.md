<div align="center">
  <img src="docs/images/icon.svg" width="128" alt="Icona di Pocket Travel: una tasca con una bussola" />
  <h1>Pocket Travel</h1>
  <p><strong>Una bussola in tasca per ogni viaggio.</strong></p>
  <p>Guida, mappa, Navigatore, assistente IA e documenti, anche senza internet. Nessun server, nessun account, nessun dato raccolto.</p>
  <p>
    <a href="README.md"><strong>Italiano</strong></a> | <a href="README.en.md">English</a>
  </p>
  <p>
    <a href="https://github.com/miracle091/pocket-travel/releases/latest"><img src="https://img.shields.io/github/v/tag/miracle091/pocket-travel?filter=v*&sort=semver&style=flat-square&logo=github&label=versione" alt="Versione" /></a>
    <a href="https://github.com/miracle091/pocket-travel/actions/workflows/android-ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/miracle091/pocket-travel/android-ci.yml?branch=main&style=flat-square&logo=github-actions&label=build" alt="Stato della build" /></a>
    <a href="#installazione"><img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0 o successivo" /></a>
    <a href="https://kotlinlang.org"><img src="https://img.shields.io/badge/kotlin-2.4-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin" /></a>
    <a href="https://developer.android.com/compose"><img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" /></a>
    <a href="LICENSE"><img src="https://img.shields.io/badge/licenza-MIT-blue?style=flat-square" alt="Licenza MIT" /></a>
    <a href="CONTRIBUTING.md"><img src="https://img.shields.io/badge/contributi-benvenuti-brightgreen?style=flat-square" alt="Contributi benvenuti" /></a>
  </p>
  <p>
    <img src="docs/images/guide.png" width="200" alt="Guida di San Marino con i filtri per argomento, il meteo nelle vicinanze, i numeri di emergenza e l'ambasciata del proprio paese più vicina" />
    <img src="docs/images/map.png" width="200" alt="Mappa offline di San Marino con i punti di interesse e il pulsante dei filtri con il numero delle categorie nascoste" />
    <img src="docs/images/route.png" width="200" alt="Navigatore con il percorso a piedi fino al Palazzo Pubblico di San Marino: la stella dei preferiti, Aggiungi tappa, i modi fino ai mezzi pubblici, tempo, distanza, Altri percorsi e il pulsante per partire" />
  </p>
</div>

---

## Indice

- [Installazione](#installazione)
- [Funzioni](#funzioni)
- [Perché Pocket Travel](#perché-pocket-travel)
- [Assistente IA](#assistente-ia)
- [Schermate](#schermate)
- [Dati e privacy](#dati-e-privacy)
- [Aiuto e contributi](#aiuto-e-contributi)
- [Per chi sviluppa](#per-chi-sviluppa)
- [Licenza](#licenza)

## Installazione

Pocket Travel funziona su **Android 8.0 o successivo** ed è distribuita solo su GitHub.

1. 📥 Scarica `app-release.apk` dall'[ultima versione](https://github.com/miracle091/pocket-travel/releases/latest) e installalo.
2. ⚙️ Al primo avvio scegli lingua, modi di spostarsi e nazionalità.
3. 🌍 Scarica le nazioni del viaggio, meglio con il Wi-Fi e prima di partire: poi tutto funziona offline.

> **Nota.** Senza la rete stradale il Navigatore non calcola i percorsi: si aggiunge dai Contenuti della nazione, come i numeri civici e i mezzi pubblici.

L'app segnala le nuove versioni con una notifica; le novità sono nel [CHANGELOG](CHANGELOG.md).

Per installare gli aggiornamenti in automatico si può usare [Obtainium](https://github.com/ImranR98/Obtainium): si aggiunge l'app con l'indirizzo `https://github.com/miracle091/pocket-travel` e si attiva «Verifica l'etichetta 'Latest'», perché lo stesso repository pubblica anche i dati delle nazioni.

## Funzioni

| | Funzione | Cosa fa |
|---|---|---|
| 📖 | **Guida** | Cosa vedere, dove mangiare, come muoversi e sicurezza per ogni nazione e città; fatti rapidi, numeri di emergenza, ambasciate, meteo a 7 giorni |
| 💉 | **Vaccinazioni** | Obbligatorie, raccomandate e da valutare con il medico, calcolate offline da partenza, scali e paesi visitati |
| 🗺️ | **Mappa** | Ristoranti, hotel, farmacie, bancomat e molto altro, con orari e contatti, filtrati per modo di spostarsi |
| 🧭 | **Navigatore** | Percorsi a piedi, in bici e in auto, anche tra nazioni, con la navigazione passo passo anche a schermo spento |
| 🚌 | **Mezzi pubblici** | Partenze delle tre ore successive in fermate e stazioni, per le reti con dati aperti di 32 nazioni, per lo più europee, e di Stati Uniti, Canada, Australia, Nuova Zelanda e Giappone; le fermate entro 500 metri con le prossime partenze; con la rete, ritardi e corse soppresse in tempo reale e avvisi di servizio dove l'ente li pubblica; toccando una partenza si vedono tutte le fermate della corsa |
| 🤖 | **Assistente IA** | Risposte brevi sulla guida scaricata e sulle note, anche senza internet |
| 🔐 | **Documenti e note** | Passaporto e biglietti cifrati, sbloccabili con impronta o volto; note di viaggio cifrate |
| 🏛️ | **Fonti ufficiali** | Ministero degli esteri del proprio paese, OMS e CDC |

Le 366 regioni sono aggiornate ogni settimana e i loro contenuti si scaricano separatamente; la mappa leggera e la rete stradale solo auto occupano circa il 40% in meno. Interfaccia, guide e assistente sono in italiano e in inglese.

## Perché Pocket Travel

| Situazione | Con un'app online | Con Pocket Travel |
|---|---|---|
| **Trovare una farmacia senza rete** | La mappa non carica | Mappa e punti di interesse offline |
| **Arrivare a un indirizzo senza roaming** | Nessun percorso | Navigatore offline, anche tra nazioni |
| **Prendere l'autobus** | App locale, spesso solo online | Partenze nel riquadro della fermata, con i ritardi quando c'è rete |
| **Fare una domanda sulla città** | Ricerca sul web | Assistente IA sul dispositivo, anche in aereo |
| **Proteggere i propri dati** | Account e dati sul server | Nessun account, tutto resta sul dispositivo |

## Assistente IA

L'assistente risponde in al massimo tre frasi solo con ciò che trova nella guida e nelle note, e lo dice quando la guida non basta. Il motore si sceglie in **Impostazioni → Assistente IA**.

La domanda si può anche dettare con il microfono nel campo, da Android 12, con entrambi i motori. Il riconoscimento vocale avviene sul dispositivo, anche senza internet, con il pacchetto della lingua del telefono: l'app riceve solo il testo, che resta nel campo da correggere prima dell'invio. "Ascolta" sotto ogni risposta la legge ad alta voce con una voce installata sul dispositivo, anche senza internet, e il testo resta sul telefono; solo se si attiva «Voci online per Ascolta» nelle Impostazioni, la sintesi vocale può usare una voce online, che riceve il testo della risposta.

**Chiedi all'assistente** funziona anche dentro altre app: il testo selezionato (voce nel menu di selezione) o condiviso con Condividi apre un foglio di Pocket Travel sopra quell'app, con il testo modificabile (al massimo 1000 caratteri), tre domande pronte («Cosa significa?», «Traduci», «Spiega») e il campo della domanda. Usa il motore scelto nelle Impostazioni e l'ultima regione aperta; con il motore Online la domanda e il testo selezionato vanno al servizio scelto. Domande e risposte del foglio non entrano nella cronologia. Sul dispositivo il modello risponde solo dal testo selezionato; online si usa anche la guida dell'ultima regione, ma non la posizione né le vaccinazioni.

Due widget per la schermata Home (Jetpack Glance) leggono solo dati già sul telefono e funzionano anche in modo aereo: «Emergenza» mostra l'ultima regione aperta, i numeri di emergenza (che si toccano per aprire il telefono con il numero già digitato, senza chiamare) e l'ambasciata o il consolato della propria nazionalità; «Scorciatoie» apre Assistente, Navigatore e Documenti (la cassaforte chiede ancora lo sblocco biometrico). Non mostrano nulla di documenti, note o posizione.

### 📱 Sul dispositivo (offline)

Il modello gira sul dispositivo e nessun dato ne esce. Le conversazioni si salvano nella cronologia, cifrate sul dispositivo: si apre con la biometria forte (impronta o volto) e si elimina dalle Impostazioni. Servono almeno 3 GB di RAM; l'app propone il modello adatto alla RAM e alla lingua dell'app (da 8 a 12 GB il 2B, più rapido) e lo aggiorna quando migliora. Nella tabella, con la RAM del dispositivo si può scegliere anche il modello della riga successiva (con 3 GB quello da 4 GB, con 4 GB quello da 6 GB, con 6 GB quello da 8 GB): l'app avvisa che il modello richiede più RAM e che l'app può rallentare o chiudersi.

| RAM | Addestrato sulle guide (italiano) | Addestrato sulle guide (inglese) | Ufficiale |
|---|---|---|---|
| 4 GB | [Pocket Travel 0.8B](tools/data-pipeline/model-cards/qwen3.5-0.8b-travel-it-GGUF.md) – 0,55 GB | [Pocket Travel 0.8B](tools/data-pipeline/model-cards/qwen3.5-0.8b-travel-en-GGUF.md) – 0,55 GB | [Qwen3.5 0.8B](https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF) – 0,56 GB |
| 6 GB | [Pocket Travel 2B](tools/data-pipeline/model-cards/qwen3.5-2b-travel-it-GGUF.md) – 1,36 GB | [Pocket Travel 2B](tools/data-pipeline/model-cards/qwen3.5-2b-travel-en-GGUF.md) – 1,36 GB | [Qwen3.5 2B](https://huggingface.co/unsloth/Qwen3.5-2B-GGUF) – 1,34 GB |
| 8 GB o più | [Pocket Travel 4B](tools/data-pipeline/model-cards/qwen3.5-4b-travel-it-GGUF.md) – 3,06 GB | [Pocket Travel 4B](tools/data-pipeline/model-cards/qwen3.5-4b-travel-en-GGUF.md) – 3,06 GB | [Qwen3 4B Instruct 2507](https://huggingface.co/unsloth/Qwen3-4B-Instruct-2507-GGUF) – 2,55 GB |

I sei modelli addestrati sulle guide sono anche nella [collezione Pocket Travel](https://huggingface.co/collections/pockettravel/pocket-travel) su Hugging Face.

<a id="online-con-la-tua-chiave-api"></a>

### ☁️ Online (con una chiave API personale)

L'assistente usa un servizio di IA con la chiave API personale dell'utente, salvata cifrata sul dispositivo e inviata solo a quel servizio. La domanda va al servizio con i testi più pertinenti delle guide scaricate, e la risposta cita la sezione usata. La nota personale, la posizione, la partenza e la nazionalità partono solo con **Invia dati personali al servizio** acceso (spento all'inizio). Con i modelli che leggono le immagini si può allegare una foto alla domanda, dalla galleria o dalla fotocamera, per leggere cartelli, menù e biglietti: parte solo con **Invia le foto al servizio** acceso per quel servizio o dopo «Invia» nell'avviso alla prima foto, e prima dell'invio l'app toglie posizione, data e gli altri dati della foto. L'uso si paga sull'account del servizio. Nell'app si sceglie il servizio, si incolla la chiave e si tocca **Salva la chiave**; **Crea la chiave su …** apre la pagina giusta.

I modelli proposti per ogni servizio, con il costo stimato di 100 domande, vengono da un elenco firmato che l'app scarica all'apertura dell'assistente con il motore Online: l'elenco cambia senza aggiornare l'app. Con la chiave salvata l'app nasconde i modelli che l'account non può usare. Modelli attuali:

| Servizio | Modello automatico | Più accurato |
|---|---|---|
| [ChatGPT (OpenAI)](https://platform.openai.com/api-keys) | `gpt-6-luna` | `gpt-5.6-terra` |
| [Mistral AI](https://console.mistral.ai/api-keys) | `mistral-small-latest` | `mistral-large-latest` |
| [Gemini (Google)](https://aistudio.google.com/apikey) | `gemini-3.5-flash-lite` | `gemini-3.6-flash`, `gemini-4-argon` |
| [Claude (Anthropic)](https://platform.claude.com/settings/keys) | `claude-haiku-5-5` | `claude-sonnet-5-5` |
| [Regolo.ai](https://dashboard.regolo.ai/) | `mistral-small-4-119b` | `qwen3.8-27b` |
| [Scaleway](https://console.scaleway.com/iam/api-keys) | `mistral-small-3.2-24b-instruct-2506` | `mistral-medium-3.5-128b` |
| [Inceptron](https://console.inceptron.io/dashboard/account) | `zai-org/GLM-5.3-Flash` | `zai-org/GLM-5.3` |
| [Fireworks AI](https://app.fireworks.ai/settings/users/api-keys) | `accounts/fireworks/models/glm-5p3-flash` | `accounts/fireworks/models/glm-5p3` |
| [DeepInfra](https://deepinfra.com/dash/keys) | `mistralai/Mistral-Small-3.2-24B-Instruct-2506` | `zai-org/GLM-5.3` |
| [Groq](https://console.groq.com/keys) | `openai/gpt-oss-120b` | – |
| [OpenRouter](https://openrouter.ai/keys) | `openai/gpt-6-luna` | `anthropic/claude-sonnet-5.5` |
| [Z.ai (GLM)](https://z.ai/manage-apikey/apikey-list) | `glm-5.3-flash` | `glm-5.3` |
| [Alibaba Cloud (Qwen)](https://modelstudio.console.alibabacloud.com/eu-central-1?tab=dashboard#/api-key) | `qwen3.8-flash` | `qwen3.8-max` |
| [Cloudflare Workers AI](https://dash.cloudflare.com/?to=/:account/ai/workers-ai) | `@cf/google/gemma-4-26b-a4b-it` | `@cf/qwen/qwen3.8-27b` |
| [Infomaniak](https://manager.infomaniak.com/v3/ng/products/cloud/ai-tools) | `mistralai/Mistral-Small-4-119B-2603` | `Qwen/Qwen3.5-397B-A17B-FP8` |

Nell'app i servizi sono divisi in base a cosa fanno delle domande: **Domande non conservate**, **Domande conservate contro gli abusi** (fino a 55 giorni per Gemini, 30 per gli altri) e **Addestramento nel piano gratuito** (Mistral AI). **Impegni sulla privacy** apre la pagina del servizio scelto. OpenRouter passa la domanda solo ai fornitori che non la conservano; con le impostazioni normali dell'account ammette anche quelli che la conservano contro gli abusi, esclusi scegliendo «ZDR only» nelle impostazioni sulla privacy di OpenRouter. Con i modelli di Anthropic e Google, DeepInfra passa la domanda a quei servizi, e valgono le loro regole. Con i modelli Max di Alibaba Cloud la domanda può essere eseguita fuori dall'Unione europea. Claude si usa solo con una chiave API: un'app di terzi non può usare l'accesso con l'account claude.ai, ma i piani Max, Ultra e Team includono ogni mese crediti API, che si collegano alla Console da claude.ai. Cloudflare, Infomaniak e Alibaba Cloud chiedono anche l'ID dell'account, del prodotto o del workspace.

Per OpenRouter c'è anche `inclusionai/ling-3.2-flash:free` (**Più leggero**), gratuito: è l'unico modello proposto che funziona con una chiave senza credito, che OpenRouter ferma a 0 $ di spesa. Quando finisce la quota giornaliera di un modello (il piano gratuito di Gemini ne concede 20 al giorno per modello), **Automatico** passa la domanda a un altro modello del servizio e lo scrive sopra la risposta; lo stesso se un servizio dice, nelle intestazioni dei limiti di richieste, che al modello non ne restano (il messaggio parla allora di limite di richieste, non di quota giornaliera). I modelli esauriti si ricordano anche dopo un riavvio, finché la chiave API è la stessa e la quota non torna. Con un modello scelto, il messaggio della quota ha i pulsanti per rifare la domanda con un altro modello o con il modello sul dispositivo. `/model` nel campo della domanda elenca i modelli e ne sceglie uno (`/model automatico`, `/model dispositivo` o il nome); scrivendo `/` un menu sopra il campo propone il comando e poi i modelli. Con **Altro modello** l'app propone anche gli altri modelli di chat del servizio che l'account può usare, con il costo stimato: l'elenco si aggiorna ogni settimana dai prezzi di [LiteLLM](https://github.com/BerriAI/litellm) e [models.dev](https://models.dev).

## Schermate

<div align="center">
  <img src="docs/images/regions.png" width="200" alt="Nazioni scaricate e le altre divise per continente, con la ricerca in cima e il pulsante per la mappa delle nazioni" />
  <img src="docs/images/guide.png" width="200" alt="Guida di San Marino con i filtri per argomento, il meteo nelle vicinanze, i numeri di emergenza e l'ambasciata del proprio paese più vicina" />
  <img src="docs/images/map.png" width="200" alt="Mappa offline di San Marino con i punti di interesse e il pulsante dei filtri con il numero delle categorie nascoste" />
  <img src="docs/images/route.png" width="200" alt="Navigatore con il percorso a piedi fino al Palazzo Pubblico di San Marino: la stella dei preferiti, Aggiungi tappa, i modi fino ai mezzi pubblici, tempo, distanza, Altri percorsi e il pulsante per partire" />
</div>

<details>
<summary><strong>Altre schermate</strong></summary>

<div align="center">
  <br/>
  <img src="docs/images/filters.png" width="260" alt="Filtri della mappa divisi in gruppi, ognuno con i suoi interruttori" />
  <img src="docs/images/navigator.png" width="260" alt="Navigatore senza destinazione: la propria posizione e i punti di interesse vicini, con la ricerca «Cerca una destinazione»" />
  <br/>
  <sub>Filtri della mappa e Navigatore senza destinazione</sub>
  <br/><br/>
  <img src="docs/images/missing-routes.png" width="260" alt="Navigatore da San Marino al Monumento alla Libertà di Riga: l'elenco delle nazioni di cui manca la rete stradale, in ordine lungo la strada, con il peso di ciascuna e il pulsante per scaricarle tutte" />
  <img src="docs/images/packages.png" width="260" alt="Contenuti scaricabili per San Marino" />
  <br/>
  <sub>Percorso tra nazioni con la rete stradale mancante e Contenuti di una nazione</sub>
  <br/><br/>
  <img src="docs/images/notes.png" width="260" alt="Documenti con il selettore Documenti e Note, sulle note di viaggio" />
  <img src="docs/images/ai.png" width="260" alt="Assistente IA online: scelta del servizio, con i servizi divisi in base a cosa fanno delle domande (qui il gruppo «Domande non conservate») e il modello automatico di ognuno" />
  <br/>
  <sub>Note di viaggio e scelta del servizio per l'assistente IA online</sub>
</div>

</details>

## Dati e privacy

I dati vengono da progetti aperti: [Wikivoyage](https://it.wikivoyage.org) e [Wikipedia](https://it.wikipedia.org) per le guide, [OpenStreetMap](https://www.openstreetmap.org) e [Overture Maps](https://overturemaps.org) per mappe e numeri civici, [Wikidata](https://www.wikidata.org) per fatti rapidi e ambasciate, Travel.gc.ca, TravelHealthPro e gov.uk per vaccinazioni e consigli di viaggio, [Frankfurter](https://frankfurter.dev) (media di tassi di banche centrali) per i tassi di cambio indicativi, [Open-Meteo](https://open-meteo.com) per il meteo, [GDACS](https://www.gdacs.org), [USGS](https://earthquake.usgs.gov), [Meteoalarm](https://meteoalarm.org), [National Weather Service](https://www.weather.gov) (NOAA), [Environment and Climate Change Canada](https://weather.gc.ca), [GeoNet](https://www.geonet.org.nz) e [Japan Meteorological Agency](https://www.jma.go.jp/jma/indexe.html) per le allerte in corso. Fonti e licenze sono nella [pagina delle licenze](https://miracle091.github.io/pocket-travel/licenses.html).

L'app non ha un server proprio e non raccoglie dati sugli utenti. La posizione resta sul dispositivo; al servizio meteo arriva solo la posizione approssimata, arrotondata a circa 10 km. Le allerte in corso si scaricano per tutto il mondo, per nazione, per stato (Stati Uniti) o per il rettangolo della regione (Canada), mai con la posizione, e il rettangolo si applica comunque sul dispositivo. Con "Notifiche delle allerte" acceso (Altro > Impostazioni, spento di fabbrica) lo stesso controllo gira circa ogni ora anche ad app chiusa. I ritardi e gli avvisi di servizio in tempo reale dei mezzi pubblici si scaricano dal sito dell'ente della rete, che vede l'indirizzo IP come per ogni pagina web, solo con il riquadro di una fermata aperto e mai in background. I link di mappe abbreviati si leggono con la rete solo dopo il consenso: Google, Apple o Mapy riceve il link, il nome dell'app con l'indirizzo del progetto e l'indirizzo IP. Il catalogo dei dati è firmato e l'app rifiuta i file non firmati.

## Aiuto e contributi

<div align="center">

[![Wiki](https://img.shields.io/badge/📖_Wiki-Leggi-blue?style=for-the-badge)](https://github.com/miracle091/pocket-travel/wiki)
[![Segnalazioni](https://img.shields.io/badge/🐛_Segnalazioni-Apri-red?style=for-the-badge)](https://github.com/miracle091/pocket-travel/issues)
[![Contribuire](https://img.shields.io/badge/🤝_Contribuire-Linee_guida-green?style=for-the-badge)](CONTRIBUTING.md)
[![Codice di condotta](https://img.shields.io/badge/📜_Codice_di_condotta-Leggi-purple?style=for-the-badge)](CODE_OF_CONDUCT.md)

</div>

- 🐛 [Segnala un errore](https://github.com/miracle091/pocket-travel/issues/new) con i passi per riprodurlo, la versione dell'app e il dispositivo.
- 🔒 Segnala le vulnerabilità in privato, con un [avviso di sicurezza](https://github.com/miracle091/pocket-travel/security/advisories/new).
- 🗺️ Correggi gli errori nei dati alla fonte (Wikivoyage, OpenStreetMap, Wikidata): arrivano nell'app con l'aggiornamento settimanale.
- 🤝 Per contribuire con codice, traduzioni o nuove reti di mezzi pubblici, segui le [linee guida](CONTRIBUTING.md) e il [codice di condotta](CODE_OF_CONDUCT.md).

## Per chi sviluppa

<details>
<summary><strong>Requisiti, comandi e architettura</strong></summary>

Servono Android Studio con **JDK 17** o successivo e Android 8.0 (API 26); Gradle è incluso. La [guida per sviluppatori](docs/GUIDA.md) spiega come compilare, provare e generare i dati; la [wiki](https://github.com/miracle091/pocket-travel/wiki) il perché delle scelte tecniche.

llama.cpp, BRouter e bergamot-translator sono submodule git in `third-party/`. Dopo il clone si scaricano con `git -c core.longpaths=true submodule update --init --depth 1` e poi `bash third-party/init-bergamot-submodules.sh`, che prende solo i submodule interni di bergamot-translator usati dal build (`--recurse-submodules` li scaricherebbe tutti, centinaia di MB). `core.longpaths` serve su Windows, dove alcuni percorsi di llama.cpp superano i 260 caratteri.

| Comando | Cosa fa |
|---|---|
| `./gradlew :app:installDebug` | Installa la build di debug |
| `./gradlew assembleDebug :app:assembleRelease lint detekt testDebugUnitTest :core:poi:test :core:tiles:test :core:transit-routing:test :tools:data-pipeline:content:test :app:dependencyGuard` | Esegue i controlli della CI |
| `./gradlew :app:installDebug -PpocketTravel.manifestUrl=http://10.0.2.2:8000/manifest.json` | Usa un catalogo di debug, senza controllo delle firme |
| `./gradlew :app:assembleDebug -PpocketTravel.manifestUrl=http://10.0.2.2:8000/manifest.json -PpocketTravel.appStatusUrl=http://10.0.2.2:8000/app-status.json -PpocketTravel.versionCode=16` | Costruisce una build di debug che cerca gli aggiornamenti dell'app nello stesso server: `app-status.json` e, accanto, `app-release.apk`; `versionCode` cambia il numero di versione della build, per provare l'aggiornamento da una build all'altra |
| `bun tools/dev/simulate-route.js 12` | Muove il GPS dell'emulatore lungo il percorso del Navigatore, a 12 m/s; senza bun funziona anche con `node` |
| `bun tools/dev/simulate-route.js 12 --rumore=5 --deviazione=60:80` | Lo stesso, con 5 m di errore del GPS e, dal secondo 60, un'uscita di lato di 80 m dal percorso |

```
┌────────────────────────────────────────────────────────────┐
│                       app (Compose)                        │
│          Nazioni · Navigatore · Documenti · Altro          │
└──────────────────────────────┬─────────────────────────────┘
                               │
┌──────────────────────────────┴─────────────────────────────┐
│                         feature/*                          │
│   guide · map (mappa, Navigatore) · ai · vault · sources   │
│    ai con llama.cpp via JNI (submodule in third-party)     │
└──────────────────────────────┬─────────────────────────────┘
                               │
┌──────────────────────────────┴─────────────────────────────┐
│                           core/*                           │
│      data (Room) · sync (download, firme) · ui · poi       │
│     routing-engine (BRouter, submodule in third-party)     │
│   translate (Bergamot via JNI, submodule in third-party)   │
└──────────────────────────────┬─────────────────────────────┘
                               │ catalogo firmato (ECDSA P-256)
┌──────────────────────────────┴─────────────────────────────┐
│                   GitHub Pages: catalogo                   │
│     GitHub Releases: guide, mappe, punti di interesse,     │
│        rete stradale, numeri civici, mezzi pubblici        │
│                  Hugging Face: modelli IA                  │
└──────────────────────────────┬─────────────────────────────┘
                               │ pubblicati dalla pipeline (i dati ogni notte)
┌──────────────────────────────┴─────────────────────────────┐
│                    tools/data-pipeline                     │
│  OpenStreetMap · Overture · Wikivoyage · Wikidata · GTFS   │
└────────────────────────────────────────────────────────────┘
```

**Tecnologie:** Kotlin 2.4, Jetpack Compose con Material 3, Hilt, Room con ricerca FTS, MapLibre con PMTiles, BRouter, llama.cpp con modelli GGUF, WorkManager e OkHttp, detekt.

Un fork può pubblicare i propri dati firmati e usarli come catalogo personalizzato (**Altro → Impostazioni → Catalogo**): la procedura è in [tools/data-pipeline/README.md](tools/data-pipeline/README.md).

</details>

## Licenza

Codice sotto licenza [MIT](LICENSE) © 2026 miracle091. Software, modelli e dati di terze parti hanno le loro licenze, elencate nella [pagina delle licenze](https://miracle091.github.io/pocket-travel/licenses.html).
