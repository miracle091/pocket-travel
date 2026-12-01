# Stile dei testi

Regole per tutti i testi di Pocket Travel: interfaccia dell'app (italiano e inglese), README, CHANGELOG, `docs/`,
wiki, model card e commenti nel codice. L'obiettivo è un testo **chiaro e formale**: preciso, completo, senza
toni colloquiali.

## Regole comuni

- Frasi complete e brevi, una informazione per frase; il soggetto e il verbo all'inizio.
- Un solo termine per ogni concetto, sempre lo stesso (vedi "Terminologia"); niente sinonimi per variare.
- Nessuna espressione colloquiale, esclamazione, emoji, ironia o abbreviazione informale ("ok", "tipo", "roba",
  "ecc." nei testi dell'interfaccia). Fanno eccezione per le emoji `README.md`, `README.en.md`, `CONTRIBUTING.md`
  e `CONTRIBUTING.en.md`: una sola emoji all'inizio di titoli, passi numerati, elenchi puntati brevi, righe della
  tabella delle funzioni e badge, mai dentro una frase.
- Numeri, unità e date nel formato della lingua: in italiano "2,8 milioni", "4–6 settimane", "3 ott 2026"; in
  inglese "2.8 million", "4 to 6 weeks", "Oct 3, 2026".
- Nessun punto finale nei testi dell'interfaccia, di una frase (etichette, pulsanti, titoli, avvisi) o di più frasi
  (spiegazioni, note delle Licenze): il punto separa le frasi, l'ultima resta senza. Lo stesso vale per i testi
  composti nel codice.
- Maiuscola solo all'inizio della frase e nei nomi propri (sentence case, anche in inglese): "Fonti ufficiali",
  "Official sources", non "Official Sources".
- Nessun punto esclamativo; nei testi dell'interfaccia al massimo un segno di due punti per frase, mai dopo
  un'etichetta, e il punto (non la virgola) tra due frasi indipendenti.
- Il carattere `…` solo per le operazioni in corso e per un testo da completare in un campo ("Inizia con sk-…"), mai
  nei pulsanti. Percorsi nell'app con " → ": "Altro → Impostazioni".
- Spazio tra numero e simbolo ("1,3 GB", "50 km"); nelle stringhe con unità fisse lo spazio non separabile (`\u00A0`).
  Le dimensioni dei file si formattano con `Formatter.formatShortFileSize`.
- Lunghezze massime indicative in italiano: scheda 12 caratteri, pulsante 20, titolo 40, descrizione di
  un'impostazione 120, titolo di una notifica 30 e testo 40, descrizione per TalkBack 125; il corpo di un dialogo due
  frasi. Le spiegazioni sulla privacy possono superarle.
- Descrizioni per TalkBack: lo scopo dell'azione, senza il tipo di controllo e senza "Attiva per".

## Tratti tipici dei testi generati da un'IA

Valgono in italiano e in inglese, per ogni tipo di testo. Un tratto isolato non è un errore: lo diventa quando si ripete o si somma ad altri.

- Nessun aggettivo che afferma invece di mostrare ("fondamentale", "cruciale", "innovativo", "completo", "robusto";
  in inglese "crucial", "seamless", "robust", "comprehensive"): si scrive il fatto che lo giustifica, oppure si
  toglie.
- Verbi come "ottimizzare", "migliorare" e "potenziare" (in inglese "optimize", "enhance", "leverage") solo con
  l'oggetto e la misura: "dimezza il tempo di apertura della guida", non "ottimizza le prestazioni".
- Al massimo un connettivo formale per paragrafo ("inoltre", "tuttavia", "pertanto", "di conseguenza"; in inglese
  "moreover", "furthermore"); quando il legame tra le frasi è evidente, nessuno.
- Nessuna antitesi costruita ("non solo X, ma anche Y", "non è un semplice X: è Y"; in inglese "not just X, it's
  Y"): si scrive direttamente Y.
- Nessuna serie di tre elementi per abitudine (aggettivi, esempi, vantaggi): restano solo quelli che servono.
- Nessuna importanza gonfiata ("rappresenta un passo importante", "svolge un ruolo chiave"): si scrive che cosa fa.
- Nessuna frase che annuncia o riassume ("Ecco come", "In sintesi", "In conclusione") e nessuna domanda retorica in
  apertura.
- Nessuna lineetta lunga (—) per gli incisi: si usano i due punti, le parentesi o una frase nuova.
- Nessun elenco puntato con titoletti in grassetto per un contenuto che sta in una o due frasi.

Le regole riprendono, adattate al registro formale di questo progetto, i cataloghi di
[avoid-ai-writing](https://github.com/conorbronsdon/avoid-ai-writing) e del suo adattamento italiano
[avoid-ai-writing-multilingual](https://github.com/jurigis/avoid-ai-writing-multilingual) (licenza MIT).

## Interfaccia in italiano

Registro formale senza "Lei": la formalità viene dal lessico e dalle frasi complete, non dal pronome. È il registro
delle app di sistema Android in italiano.

- Pulsanti e istruzioni brevi all'imperativo di seconda persona singolare, con l'articolo davanti all'oggetto:
  "Scarica", "Scegli il paese", "Apri la guida". Mai "OK", "Sì" o "No" quando esiste un verbo.
- Titoli dei passi della configurazione iniziale all'imperativo ("Scegli i modi di spostarsi"), non come domande;
  fanno eccezione il primo e l'ultimo, che sono sostantivi ("Configurazione iniziale").
- Altre etichette, titoli e stati come sostantivi o forme impersonali: "Paese di partenza", "Download in corso",
  "Nessun certificato richiesto nei dati dell'app". Anche gli interruttori: "Bambino di età inferiore a 1 anno", non
  una domanda.
- Spiegazioni, avvisi ed errori in forma impersonale, o con la cosa di cui si parla come soggetto: "La guida si
  aggiorna da sola" invece di "Non devi aggiornare la guida". Nessun "noi" o "nostro"; "tuo" e "tua" solo quando
  servono a distinguere, e nell'etichetta "La tua posizione". Mai la prima persona dell'utente ("Avvisami").
- Titoli di conferma all'infinito con il punto di domanda ("Eliminare il modello IA?"); il pulsante di conferma usa
  lo stesso verbo, l'altro è "Annulla".
- Errori: cosa è successo, la causa se è nota, cosa fare. "<Operazione> non riuscita" per le operazioni con un nome,
  altrimenti "Impossibile" e l'infinito; "Riprova più tardi" solo se non c'è un'azione più precisa. Un codice tecnico
  va in fondo, tra parentesi.
- Stati vuoti: "Nessun documento salvato" e una frase che dice come riempirli, prima l'obiettivo e poi il comando con
  la sua etichetta ("Per salvare passaporti e biglietti, tocca Aggiungi").
- Operazioni in corso: "<Operazione> in corso…".
- Nessuna promessa ("Presto disponibile"). Le frasi con "mai" o "sempre" su dati e privacy solo se il codice le
  garantisce.
- Apostrofi e accenti corretti ("perché", "è", "qual è"); in `strings.xml` l'apostrofo si scrive `\'` e le
  virgolette sono tipografiche (“ ”), anche in inglese.
- Un nome inserito nel testo (paese, luogo, rete, documento) non segue una preposizione o un verbo che vorrebbero
  l'articolo ("di Nepal", "Chiama Consolato italiano"): va tra parentesi o dopo i due punti, come "Scarica (Nepal)" e
  "Partenza: Italia, destinazione: Nepal". Restano diretti i numeri di telefono e i nomi di prodotti e siti.

## Interfaccia in inglese

- Stesso contenuto e stesso registro dell'italiano, non una traduzione parola per parola.
- Pulsanti all'imperativo ("Download", "Choose the country"), etichette come sostantivi.
- "You" è ammesso nelle spiegazioni; mai "we", "our", "please" o "sorry".
- Nessuna contrazione negativa: "could not", "does not", "is not".
- "And" nelle etichette; "&" solo dove il testo intero non entra.
- Inglese britannico o americano: americano ("color", "center"), in modo uniforme.

## Documentazione (README, CHANGELOG, docs, wiki, model card)

- Registro formale e impersonale: "Si lancia con", "Il comando genera"; seconda persona solo nelle istruzioni
  passo per passo.
- Prima il risultato o la regola, poi il perché; niente racconto cronologico di come ci si è arrivati.
- Nomi di file, comandi e codici tra backtick; collegamenti con testo descrittivo, mai "qui".

## Commenti nel codice

- In italiano, come il resto del codice, al presente e in forma impersonale: cosa fa il codice e perché, non
  la storia delle modifiche ("prima faceva...") se non serve a capire una scelta ancora valida.
- Brevi: una o due righe vicino al codice che spiegano; KDoc/docstring per le funzioni pubbliche.
- Nessun riferimento a file che chi legge il repository non può aprire (piani privati, percorsi locali).

## Testi da non modificare

Alcuni testi sono anche il formato su cui sono addestrati i modelli dell'assistente: cambiarli peggiorerebbe le
risposte finché i modelli non vengono riaddestrati. Restano come sono, salvo errori veri:

- i prompt in `PromptTemplates.kt` (non quelli di `OnlinePromptTemplates.kt`, che vanno ai servizi esterni);
- le etichette del contesto in `TravelAssistant.kt` ("Nota personale", "Personal note");
- le etichette delle categorie dei luoghi in `core/ui` (`poi_*`, per esempio "Restaurants & bars"), usate nel
  contesto dei luoghi vicini: per questo in inglese mantengono "&";
- il riassunto delle vaccinazioni in `VaccinationSummary.kt`;
- le etichette dei fatti rapidi generate dalla pipeline (`GenerateGuideContent.kt`, `GenerateEmergencyNumbers.kt`)
  e i testi dei dataset in `tools/data-pipeline/scripts/`.

## Terminologia

| Concetto | Italiano | Inglese |
|---|---|---|
| Paese o territorio scaricabile | nazione (elenco), regione (unità che si scarica) | country, region |
| Rettangolo di una regione scaricato al posto della regione intera | zona | zone |
| Regione principale di una nazione con gli arcipelaghi lontani in regioni a parte | nome della nazione ("Portogallo"); "Río Muni" in Guinea Equatoriale | country name ("Portugal"); "Río Muni" in Equatorial Guinea |
| Rettangolo geografico di una regione, di una zona o di un estratto ("riquadro" è solo dell'interfaccia) | rettangolo | bounding box |
| Scheda della barra con l'elenco delle nazioni | Nazioni | Countries |
| Pagina con le schede Guida, Mappa, Navigatore, IA | pagina della regione | region page |
| Pianificatore e navigazione, nella barra e nella pagina della regione | Navigatore | Navigator |
| Scheda della barra con documenti e note | Documenti | Documents |
| Guida di una regione non ancora scaricata | anteprima | preview |
| Riquadro che spiega una funzione la prima volta che si apre una schermata | suggerimento | hint |
| Testo di Wikivoyage di una nazione | guida | guide |
| Testo di Wikivoyage di una città | guida della città | city guide |
| Indicazioni durante il viaggio | navigazione | navigation |
| Voce della barra o della pagina della regione (Nazioni, Guida, IA...) | scheda | tab |
| Riquadro con un contenuto (meteo, punto di interesse...) | riquadro | card |
| Parte scaricabile di una regione (mappa, guide, mezzi pubblici...) | contenuto | content |
| Assistente, con il modello sul dispositivo o online | assistente | assistant |
| Testo dalla voce, sul dispositivo, nel campo dell'assistente | riconoscimento vocale | voice recognition |
| Dire la domanda al posto di scriverla | dettare (Detta la domanda) | dictate (Dictate the question) |
| Domande e risposte di seguito con l'assistente | conversazione | conversation |
| Voce del menù di selezione e di Condividi che manda un testo all'assistente | Chiedi all'assistente | Ask the assistant |
| Elenco delle conversazioni salvate (solo con il motore Sul dispositivo) | cronologia | history |
| Campo che cerca le parole nelle conversazioni della cronologia | Cerca nelle conversazioni (mai "Filtra") | Search the conversations |
| Pulsante che azzera il campo di ricerca (diverso da "Elimina", che cancella le conversazioni) | Svuota la ricerca | Clear the search |
| Ricerca senza conversazioni trovate | Nessun risultato | No results |
| Dove la ricerca ha trovato le parole, sopra il risultato | Nella risposta, Nel titolo, Nella domanda | In the answer, In the title, In the question |
| Dove gira l'assistente | motore (Sul dispositivo, Online; mai "offline" o "locale" per il modello) | engine (On device, Online) |
| Modello scaricabile | modello (modello IA) | model (AI model) |
| Gruppo di dispositivi per RAM che decide i modelli proposti | fascia di RAM | RAM tier |
| Gruppi della lista dei modelli: come li pubblicano gli autori, addestrati dal progetto | Ufficiali, Addestrati sulle guide | Official, Trained on the guides |
| Chiave personale per il motore Online | chiave API | API key |
| Fornitore del motore Online (ChatGPT, Mistral...) | servizio | service |
| File in più che serve al modello sul dispositivo per leggere le foto (mmproj) | file per le foto | photo file |
| Interruttore che lascia mandare le foto al motore Online | Invia le foto al servizio | Send photos to the service |
| Pulsante e voci per aggiungere o togliere la foto della domanda al motore Online | Allega una foto; Scegli dalla galleria; Scatta una foto; Rimuovi la foto | Attach a photo; Choose from gallery; Take a photo; Remove the photo |
| Interruttore che lascia mandare al motore Online nota, posizione, partenza e nazionalità | Invia dati personali al servizio | Send personal data to the service |
| Richieste gratuite al giorno per ogni modello di un servizio (Gemini: 20) | quota giornaliera (mai "quota" da sola per il credito) | daily quota |
| Richieste al minuto o all'ora finite secondo le intestazioni del servizio, distinte dalla quota giornaliera | limite di richieste | request limit |
| Modello proposto più economico di quello di Automatico | Più leggero | Lighter |
| Bolla della conversazione scritta dall'app, non dal modello (quota, cambio di modello, /model) | messaggio dell'app | app message |
| Menu sopra il campo della domanda che compare scrivendo "/" | menu dei comandi | command menu |
| Modelli di chat di un servizio fuori dai proposti, che l'account può usare | altri modelli del servizio | other models of the service |
| Gruppi dei servizi del motore Online, per uso delle domande | Domande non conservate; Domande conservate contro gli abusi; Addestramento nel piano gratuito | Questions not kept; Questions kept for abuse checks; Training on the free plan |
| Pagina del servizio su conservazione e uso delle domande | Impegni sulla privacy | Privacy commitments |
| Codice dell'account che alcuni servizi vogliono nell'indirizzo (Cloudflare, Infomaniak, Alibaba) | ID dell'account; ID del prodotto; ID del workspace (il nome usato dal servizio) | Account ID; Product ID; Workspace ID |
| Dati EXIF della foto (data, luogo, modello del telefono), tolti prima dell'invio | dati della foto (mai "EXIF" nell'interfaccia) | photo details |
| Testo delle guide che dà ordini al modello invece di informare, tolto prima dell'invio al motore Online | istruzione nascosta (mai "prompt injection") | hidden instruction |
| Controllo della risposta del motore Online su link, numeri, lingua e istruzioni nascoste copiate | controllo sulla risposta | answer check |
| Segno dopo link e telefoni della risposta online che non vengono dalle guide | (non dalle guide, da verificare) | (not from the guides, check it) |
| Evento reale in corso (terremoto, alluvione, allerta meteo...) letto dalle fonti online | allerta, allerte (mai "avviso", "allarme" o "notifica") | alert, alerts |
| Riquadro della guida con le allerte della regione | Allerte in corso | Active alerts |
| Riquadro della guida della città con le medie del mese dalla tabella climatica di Wikipedia | Medie mensili, con Tutti i mesi; fonte: Wikipedia, tabella climatica | Monthly averages, with All months; source: Wikipedia, climate table |
| Riquadro in cima alla risposta dell'assistente quando la domanda parla di un pericolo per la vita | riquadro di emergenza (titolo: Emergenza? Chiama subito) | emergency card (title: Emergency? Call now) |
| Frase sotto ogni allerta | Informazioni non ufficiali e non in tempo reale: segui sempre le direttive delle autorità locali | Unofficial and not in real time: always follow the instructions of the local authorities |
| Fonte e ora delle allerte | Fonte: %1$s · aggiornate alle %2$s; senza rete: Ultime allerte scaricate alle %1$s | Source: %1$s · updated at %2$s; offline: Last alerts downloaded at %1$s |
| Ora delle allerte di un altro giorno | Fonte: %1$s · aggiornate il %2$s; senza rete: Ultime allerte scaricate il %1$s | Source: %1$s · updated on %2$s; offline: Last alerts downloaded on %1$s |
| Ora di emissione di un'allerta (Meteoalarm) | Emessa alle %1$s (altro giorno: Emessa il %1$s) | Issued at %1$s (other day: Issued on %1$s) |
| Fonte delle allerte meteo europee | Fonte: %1$s tramite EUMETNET – MeteoAlarm (%1$s è il servizio meteorologico nazionale) | Source: %1$s via EUMETNET – MeteoAlarm |
| Frase sotto le allerte di Meteoalarm, chiesta dai suoi termini | Sono possibili ritardi tra questa app e il sito www.meteoalarm.org. Per le informazioni più aggiornate pubblicate dai servizi meteorologici e idrologici nazionali partecipanti si rimanda a www.meteoalarm.org | Time delays between this app and the www.meteoalarm.org website are possible. For the most up-to-date awareness information as published by the participating National Meteorological and Hydrological Services, please refer to www.meteoalarm.org |
| Pulsante che mostra tutte le allerte di un riquadro | Mostra tutte (%1$d) | Show all (%1$d) |
| Allerta meteo di Meteoalarm, riscritta dal titolo inglese | Allerta gialla (arancione, rossa) per vento, neve e ghiaccio, temporali, nebbia, temperature alte, temperature basse, mareggiate, incendi boschivi, valanghe, pioggia, alluvioni, pioggia e alluvioni | Yellow (Orange, Red) wind, snow and ice, thunderstorm, fog, high temperature, low temperature, coastal event, forest fire, avalanche, rain, flood, rain and flood warning |
| Catastrofi di GDACS e terremoti di USGS, riscritti dal testo inglese | Terremoto in %1$s, Terremoto di magnitudo %1$s, Ciclone tropicale %1$s, Alluvione in %1$s, Eruzione vulcanica: %1$s, Incendi boschivi in %1$s, Siccità in %1$s; depressione tropicale, tempesta tropicale, uragano o tifone, vento fino a %1$d km/h; Magnitudo %1$s, profondità %2$s km; Area colpita: %1$s ettari | Earthquake in %1$s, Magnitude %1$s earthquake, Tropical cyclone %1$s, Flood in %1$s, Volcanic eruption: %1$s, Forest fires in %1$s, Drought in %1$s; tropical depression, tropical storm, hurricane or typhoon, wind up to %1$d km/h; Magnitude %1$s, depth %2$s km; Area affected: %1$s ha |
| Luogo di un terremoto (rosa dei 16 venti) | 52 km a ovest-nordovest di Malfa, Italia | 52 km west-northwest of Malfa, Italy |
| Tipo di un'allerta dei servizi nazionali (NWS, ECCC, JMA, centri tsunami), riscritta dal nome inglese | Allerta per %1$s, Allerta preventiva per %1$s, Attenzione: %1$s, Comunicato: %1$s, Previsione: %1$s, Minaccia di %1$s, Allerta di pericolo per %1$s, Allerta speciale per %1$s | %1$s warning, watch, advisory, statement, outlook, threat, urgent warning, emergency warning |
| Pericolo di un'allerta dei servizi nazionali (esempi; elenco completo in `core/ui` `alerts_national_*`) | tempesta invernale, alluvioni improvvise, correnti di risacca, pericolo di incendi, piogge intense, frane, caldo | winter storm, flash flood, rip current, fire danger, heavy rain, landslide, heat |
| Vulcano di GeoNet | Allerta vulcanica di livello %2$d: %1$s | Volcanic alert level %2$d: %1$s |
| Fonte di un servizio nazionale nel riquadro delle allerte | Fonte: %1$s, titoli tradotti; Fonte dei dati: Environment and Climate Change Canada, titoli tradotti; Fonte: GeoNet (Earth Sciences New Zealand), CC BY 3.0 NZ, testo modificato; Fonte: sito web della Japan Meteorological Agency (testo modificato) | Source: %1$s; Data Source: Environment and Climate Change Canada; Source: GeoNet (Earth Sciences New Zealand), CC BY 3.0 NZ, text modified; Source: Japan Meteorological Agency website (edited) |
| Interruttore delle notifiche delle allerte in Impostazioni | Notifiche delle allerte; Con la rete, circa ogni ora: allerte arancioni, rosse e tsunami nelle regioni installate | Alert notifications; With a connection, about every hour: orange and red alerts and tsunamis in the installed regions |
| Avviso nella guida quando il consiglio di viaggio è cambiato dopo il pacchetto | Consigli di viaggio aggiornati il %1$s, con il pulsante Apri | Travel advice updated on %1$s, with the Open button |
| Allerta tradotta o riassunta dall'assistente | Riassunto dall'assistente, testo originale qui sotto | Summarized by the assistant, original text below |
| Azione che condivide un modello o i contenuti di una regione con un altro telefono, senza internet | Invia a un altro telefono | Send to another phone |
| Azione che installa un modello o i contenuti ricevuti come file | Importa da file | Import from file |
| File ricevuto che non corrisponde a niente del catalogo | Questo file non è nel catalogo di Pocket Travel | This file is not in the Pocket Travel catalog |
| Importazione da file fallita per un motivo diverso da spazio, file danneggiato o file sconosciuto | Importazione non riuscita | Import failed |
| File ricevuto alterato o incompleto (sha256 diverso) | File danneggiato: chiedi di inviarlo di nuovo | Damaged file: ask for it to be sent again |
| Codice di 64 cifre esadecimali calcolato dal contenuto di un file (APK, modello, mappa), nella wiki e nei testi tecnici | impronta (impronta sha256) | SHA-256 hash (hash nelle ripetizioni; mai "fingerprint", che è l'impronta digitale) |
| File firmato già verificato che l'app tiene sul dispositivo e rilegge con l'ETag | copia salvata | saved copy (mai "cached copy") |
| Parola della lingua del posto spiegata da una voce di Wikipedia | termine locale (nel foglio: Da Wikipedia) | local term (in the sheet: From Wikipedia) |
| Pulsanti della lettura ad alta voce della risposta | Ascolta, Ferma | Listen, Stop |
| Impostazione che permette ad Ascolta le voci che mandano il testo in rete | Voci online per Ascolta | Online voices for Listen |
| Notifica mentre l'assistente risponde, e il suo canale | Risposta dell'assistente in corso, con Ferma; canale: Risposte dell'assistente | Assistant answer in progress, with Stop; channel: Assistant answers |
| Voce di Pocket Travel nel menù del testo selezionato e in Condividi | Chiedi all'assistente | Ask the assistant |
| Widget della schermata Home | Emergenza, Scorciatoie | Emergency, Shortcuts |
| Foglio al lancio dopo una chiusura inattesa | L'app si è chiusa in modo inatteso, con Condividi il rapporto e Apri una segnalazione su GitHub | The app closed unexpectedly, with Share the report and Report on GitHub |
| Proposta dopo una chiusura per memoria | Il modello %1$s richiede più RAM di questo dispositivo. Scarica %2$s | The %1$s model needs more RAM than this device has. Download %2$s |
| Errori del motore Online | Credito del servizio esaurito. Ricarica l'account su %1$s; Servizio occupato. Riprova tra poco; La risposta si è interrotta. Riprova; La quota giornaliera di %1$s è finita: torna alle %2$s; Limite di richieste di %1$s raggiunto: torna alle %2$s; Il piano gratuito di %2$s non include %1$s | The service credit has run out. Top up your account on %1$s; The service is busy. Try again shortly; The answer was cut off. Try again; The daily quota for %1$s has run out: it resets at %2$s; Request limit for %1$s reached: it resets at %2$s; The %2$s free plan does not include %1$s |
| Titolo quando una pagina non si apre nell'app | Nessuna connessione (dispositivo offline), Pagina non disponibile (negli altri casi) | No connection (device offline), Page not available (otherwise) |
| Telefono o tablet dell'utente | dispositivo | device |
| Colori presi dal sistema (colore dinamico, da Android 12) al posto di quelli dell'app | colori del sistema | system colors |
| Dove si trova l'utente | posizione | location |
| Percorso calcolato | percorso | route |
| Percorso mostrato prima di "Avvia" (sempre con "del percorso") | anteprima del percorso | route preview |
| Elenco delle manovre del percorso | svolte | turns |
| Pulsante di un punto di interesse che apre il Navigatore verso il posto | Percorso | Directions |
| Partenza e arrivo di un biglietto (solo nei biglietti) | tratta | route |
| Partenza, scali e destinazione nelle vaccinazioni | viaggio | trip |
| Dati e fonti su cui l'app basa un esito (mai "nostri") | dati dell'app, fonti dell'app | the app's data, the app's sources |
| Contenuto con strade e sentieri per calcolare i percorsi | rete stradale | road network |
| Rete stradale con tutte le strade e i sentieri | rete stradale completa | full road network |
| Rete stradale con le sole strade percorribili in auto | rete stradale solo auto | car-only road network |
| Contenuto con i numeri civici | numeri civici | house numbers |
| Contenuto con linee e fermate | mezzi pubblici | public transport |
| Partenze dalle fermate | orari dei mezzi pubblici | public transport timetables |
| Reti scaricate che il catalogo sposta tra le "Non incluse" (orari scaduti, licenza) | orari non più aggiornati | timetables no longer updated |
| Rete scaricata che il catalogo toglie del tutto, di solito perché un'altra la sostituisce | rete sostituita | replaced network |
| Ritardi e soppressioni dal feed dell'ente, solo con la rete | in tempo reale | real time |
| Minuti dopo l'orario programmato ("+3 min"; nelle partenze successive "10:50 +3") | ritardo (in ritardo di 3 minuti) | delay (3 minutes late) |
| Minuti prima dell'orario programmato (nelle partenze successive "11:20 −2") | in anticipo | early |
| Corsa che non parte (nelle partenze successive "11:50 soppressa", minuscolo) | soppressa | canceled |
| Avviso dell'ente su linee, fermate o corse (deviazioni, lavori, scioperi), distinto dall'allerta meteo | avviso di servizio, avvisi di servizio | service alert, service alerts |
| Le fermate di una corsa in ordine, aperte dal tocco su una partenza | corsa (Mostra la corsa) | trip (Show the trip) |
| Itinerario da un punto all'altro con i mezzi pubblici, anche con cambi (RAPTOR, `journeys` nel codice) | viaggio con i mezzi pubblici | public transport journey (mai "trip", che è la corsa) |
| Pulsante della corsa che apre il Navigatore a piedi verso la fermata, per prendere quella corsa | Raggiungi la fermata | Walk to the stop |
| Cosa evitare in un percorso: chip dell'anteprima del percorso e voce delle Impostazioni con i valori di partenza | Opzioni, Opzioni di percorso; «Evita i pedaggi», «Evita le autostrade», «Evita le strade sterrate», «Evita le strade trafficate», «Evita i traghetti» | Options, Route options; "Avoid tolls", "Avoid motorways", "Avoid unpaved roads", "Avoid busy roads", "Avoid ferries" |
| Punto tra partenza e arrivo da cui il percorso passa, nell'anteprima del percorso e durante la navigazione | tappa; «Aggiungi tappa», «Salta la tappa», «Tappa raggiunta» | waypoint; "Add waypoint", "Skip waypoint", "Waypoint reached" |
| Ora dell'ultimo download del tempo reale | Aggiornato alle 14:05 | Updated at 14:05 |
| Pulsante che scarica di nuovo il tempo reale | Aggiorna i ritardi | Refresh delays |
| Impostazioni di Android che possono limitare la rete dell'app (i nomi di Android; minuscoli dentro una frase) | Risparmio dati; Risparmio energetico | Data Saver; Battery Saver |
| Pulsante sotto una risposta dell'assistente con le previsioni più vecchie di 10 minuti | Aggiorna le previsioni | Refresh the forecast |
| Aggiornamento automatico fermo dopo un quarto d'ora senza tocchi | in pausa | paused |
| Contenuto con negozi, ristoranti, musei... (e la sua aggiunta) | punti di interesse (punti di interesse extra) | points of interest (extra points of interest) |
| Contenuto con le guide di Wikivoyage delle città | guide delle città | city guides |
| Mappa con meno dettagli e meno spazio occupato | mappa leggera | light map |
| Categorie della mappa da mostrare o nascondere | filtri | filters |
| Come ci si sposta (A piedi, Bici, Auto...), anche nel selettore del Navigatore | modo (mai "mezzo") | travel mode |
| Opzione di accessibilità | in sedia a rotelle | wheelchair |
| Accessibilità dal tag OSM `wheelchair`, nel riquadro di treno, metro, autobus e traghetto | stazione | station |
| Accessibilità dal GTFS della rete (`wheelchair_boarding`) | fermata dei mezzi | public transport stop |
| Fermata segnata con la stella, in cima a «Fermate vicine» | fermata preferita | favorite stop |
| Destinazione salvata con la stella nel Navigatore, con un nome libero | preferito (Salva tra i preferiti) | favorite (Save to favorites) |
| Destinazione scelta tenendo premuto sulla mappa, e il pulsante che apre il Navigatore | Punto sulla mappa, Naviga qui | Point on the map, Navigate here |
| Voce del menù Condividi che manda coordinate o un link di mappe al Navigatore | Navigatore | Navigator |
| Link di mappe accorciato (maps.app.goo.gl), che senza rete non si legge | link abbreviato | shortened link |
| Categoria della guida con i dati essenziali | Fatti rapidi | Quick facts |
| Mappa a bassa risoluzione installata da sola | mappa d'insieme | overview map |
| Mappa per scegliere la nazione | mappa delle nazioni | country map |
| Mappa online a bassa risoluzione | mappa del mondo | world map |
| Dove si vuole arrivare (Navigatore, vaccinazioni, assistente) | destinazione (mai "meta") | destination |
| JSON firmati dei dati scaricabili, pubblicati dal progetto | catalogo ufficiale | official catalog |
| Catalogo di altri, scelto in Impostazioni → Catalogo | catalogo personalizzato | custom catalog |
| Catalogo letto con `-PpocketTravel.manifestUrl`, solo in debug e senza firme | catalogo di debug | debug catalog |
| Riga di una nazione scaricata mentre si legge il catalogo, con la rete (l'elenco viene dalla copia salvata) e senza | Controllo degli aggiornamenti…, Controllo del catalogo… | Checking for updates…, Checking the catalog… |
| Testo di travel.gc.ca e del FCDO nelle guide inglesi | consigli di viaggio | travel advice |
| Pagina web di un sito esterno (ministero, servizio sanitario) | pagina (mai "scheda") | page |
| Da dove viene il testo mostrato (guida, vaccinazioni) | Fonti | Sources |
| Siti di ambasciate, ministeri e OMS da controllare di persona, solo online | Fonti ufficiali (mai solo "Fonti") | Official sources |
| Sezione tradotta da un'altra lingua | tradotta automaticamente | machine-translated |
| Schermata delle licenze | Licenze | Licenses |
| Proposte sotto un campo mentre si scrive (aeroporti, compagnie) | completamento | autocomplete |
| Spazio cifrato con la biometria per i documenti | cassaforte | vault |
| Cancellare dati dal dispositivo | eliminare | delete |
| Togliere un elemento da un elenco o da una selezione | rimuovere | remove |
| Stato di una sezione apribile, letto da TalkBack | espanso, compresso | expanded, collapsed |
| Voce di Altro che mostra di nuovo la configurazione iniziale ("guida" è il testo di Wikivoyage) | Introduzione | Introduction |
| Note di viaggio cifrate, fuori dalla cassaforte | Note | Notes |
| Paese di cui l'utente ha il passaporto | nazionalità | nationality |
| Schermata con lo spazio occupato dai contenuti | Spazio di archiviazione | Storage |
| Schermata in Altro con gli aggiornamenti di app, nazioni, guide e modello IA | Aggiornamenti | Updates |
| Pulsante che scarica la versione nuova dell'app (con la dimensione) | Aggiorna | Update |
| Pulsante che installa l'aggiornamento dell'app scaricato | Installa | Install |
| Permesso di sistema per installare gli aggiornamenti dell'app (nome di Android) | Installa app sconosciute | Install unknown apps |
| Rete che Android segna come a consumo (dati mobili, hotspot di un altro telefono) | rete a consumo | metered connection |
| Collegamento alle note della release dell'app su GitHub, nella sezione App di Aggiornamenti | Novità della versione | What's new |
| Ora dell'ultimo controllo riuscito, sotto "Controlla gli aggiornamenti" | Ultimo controllo: … | Last checked: … |
| Punti di interesse tolti per mancanza di spazio, da scaricare di nuovo | punti di interesse da riscaricare | points of interest to download again |
| Livello di una vaccinazione non obbligatoria (altrove "consigliato" resta) | raccomandata | recommended |
| Scalo aereo nelle regole delle vaccinazioni | scalo | stopover |
| Domande proposte sotto l'ultima risposta dell'assistente, su argomenti della guida che la risposta non ha citato | domande suggerite ("Firenze: dove si mangia?") | suggested questions ("Florence: where can I eat?") |
| Sito del progetto su GitHub Pages | sito | website |
| Pagina principale del sito in una lingua | home | home page |
| Istruzioni per chi usa l'app, sul sito ("guida" da sola è il testo di Wikivoyage) | guida all'uso | user guide |
| Pagina del sito con le risposte alle domande più comuni | domande frequenti | FAQ |
| Pagina del sito su dati personali e funzioni senza rete | Privacy e uso offline | Privacy and offline use |
| Pagina del sito sull'origine dei dati e le loro licenze | Fonti e licenze | Sources and licenses |
| Sezione del sito che spiega il perché delle scelte del progetto | Scelte tecniche | Technical choices |
| Pagina del sito con le regioni e il loro stato (pubblicata o mancante) | Regioni pubblicate | Published regions |
| Pulsante del sito e badge dei README che aggiungono l'app a Obtainium | Installa con Obtainium | Install with Obtainium |
| Collegamento al filmato intero dell'app, sotto le animazioni | Video completo | Full video |

"Paese" resta per i paesi del mondo che non si scaricano: nazionalità, partenza e destinazione delle vaccinazioni
("Paese di partenza", "del tuo paese").
