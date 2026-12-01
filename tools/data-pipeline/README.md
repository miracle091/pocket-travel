# Pipeline dei dati

Script, tool Kotlin e workflow (`.github/workflows/publish-regions.yml`) che producono i pacchetti
scaricati dall'app: il catalogo (`manifest.json`, `transit.json`, `address-grid.json`) e i file che elenca.
La panoramica è nel `README.md` della root.

## Workflow `publish-regions.yml`

`manifest.json`, `address-grid.json`, `transit.json` e `region-timings.tsv` si pubblicano su GitHub Pages; i
pacchetti (guide, POI, segmenti `.rd5`, città, mappe d'insieme, celle dei civici, orari) sono asset delle release
`region-data*`, `address-cells-*`, `transit-feeds` e `world-map`. Pages ha un limite fisso di 1 GB per l'intero sito,
superato con la copertura mondiale di `regions.sh`; gli asset di una release no (al massimo 1000 per release, da cui
le release numerate). `map.pmtiles` non si ospita: l'app lo estrae dalla build Protomaps (`PmtilesExtractor`). I
segmenti `.rd5` invece si ripubblicano, perché i file di brouter.de cambiano dimensione e hash nel tempo (commento in
testa a `scripts/build-region.sh`). `scripts/clip_rd5.py` confronta la versione dei lookups di ogni tile con quella
di `feature/map/src/main/assets/brouter-profile/lookups.dat`: se la versione maggiore è diversa (BRouter non leggerebbe
il segmento) esce con errore, la regione fallisce e resta il pacchetto già pubblicato; se solo la minore è più alta
dà un avviso. Per adeguarsi si aggiornano `lookups.dat` e i profili con una nuova versione dell'app.

| Job | Nome | Cosa fa |
|---|---|---|
| `plan` | Piano degli shard | crea le release mancanti, sceglie le regioni della run e le divide in 3 shard |
| `build` | Regioni (shard N) | genera i pacchetti delle regioni dello shard (`scripts/build-region.sh`, `build-cities.sh`); parte solo per gli shard con regioni |
| `guides` | Guide | rigenera `guides.db` e `guides-en.db` per tutte le regioni; pubblica solo se cambiano |
| `world-map` | Mappa del mondo | mappa del mondo z0-8, rigenerata ogni ~30 giorni o se assente |
| `address-grid` | Civici | celle dei numeri civici della quota del giorno (sezione sotto) |
| `transit` | Mezzi pubblici | reti di `transit-feeds.tsv`, ricostruite se il feed cambia o dopo 7 giorni; senza le linee scolastiche, a chiamata e i taxi (`route_type` 712, 715, 1500-1599) e senza le linee delle agenzie di `agenzie_escluse` (le reti che un aggregato regionale ripete: i TER di SNCF) o con il `route_short_name` che corrisponde all'espressione regolare di `linee_escluse` (linee scolastiche e a chiamata che il feed non distingue per tipo; se non ne trova nessuna, warning nella run); una rete con gli orari scaduti passa da sola tra le "Non incluse" e torna pubblicata quando gli orari tornano validi, con un warning nella run solo in questi due cambi di stato; finche' il feed scaricato ha lo stesso sha256 (`sourceSha256` nella voce di `missing`), la rete scaduta non si riconverte e resta muta; un host che non risponde a nessun tentativo di una rete (30 s per connettersi) non si riprova per le altre reti dello stesso job, che tengono la voce pubblicata; le reti con `url_rt` (feed GTFS-RT dell'ente) tengono i `trip_id` e gli `stop_id` del GTFS e hanno in `transit.json` `realtimeUrl` e `realtimeSizeBytes`; le reti con `url_sa` (feed GTFS-RT Alerts, facoltativa) tengono gli stessi id e hanno `alertsUrl` e `alertsSizeBytes`; con `aggancio_rt` = `linea_ora` (tempo reale senza `trip_id`, Helsinki) la voce ha `tripKeys` e `gtfs_trip` tiene `direction_id` e `start_time`; ogni voce ha `generator`, la versione del contenuto di `transit.db` (`GENERATOR_VERSION` in `build-transit.sh`): con un'altra versione la voce non si riusa. `transit.db` resta `format` 2 e ha in piu' `trip_stop` (tutte le fermate di ogni corsa, un BLOB per pattern), `trip.full_pattern` e `gtfs_route` (vedi `GenerateTransit.kt`) |
| `overture-check` | Controllo Overture | lista bianca delle fonti Overture, una volta per rilascio; esito in una issue |
| `vaccinations-check` | Controllo vaccinazioni | deriva dei dati vaccinali, il lunedì e nelle run manuali con `only` uguale a `all` |
| `publish` | Pubblicazione | unisce i frammenti di catalogo al `manifest.json` pubblicato e prepara il sito di Pages, senza la chiave di firma e senza permessi di scrittura |
| `deploy` | Firma e deploy | firma i JSON del sito con `MANIFEST_SIGNING_KEY` e fa il deploy su Pages; non esegue né Gradle né script della pipeline |
| `after-deploy` | Dopo il deploy | rilancia le regioni rimandate o fallite, toglie i frammenti in sospeso gestiti e prepara gli input della pulizia |
| `cleanup` | Pulizia degli asset | toglie dalle release gli asset che il catalogo nuovo e il precedente non referenziano più; non gira nelle continuazioni, che pubblicano un catalogo pochi minuti dopo quello della run principale e cancellerebbero asset di quello di prima ancora in uso dalle app |

Gli script lunghi dei job stanno in `.github/scripts/publish-regions/`; la preparazione comune (JDK, Gradle con la
cache in sola lettura, go-pmtiles, duckdb, osmium) è l'azione `.github/actions/setup-pipeline`. Le cache di Actions
superate (dump, frasi tradotte, Gradle, ccache) le toglie ogni giorno `.github/workflows/cache-cleanup.yml`: di ogni
famiglia di chiavi restano le 2 voci usate più di recente; a mano, con `dry_run`, elenca senza cancellare.

**Calendario.** Sette righe `schedule` (una al giorno, alle 02:17 UTC: il minuto 0 è il picco delle run
programmate di GitHub) rigenerano il bucket del giorno, definito in `scripts/weekly-schedule.sh` (generato da `generate-weekly-schedule.sh`): la cadenza è settimanale perché i segmenti
`.rd5` di BRouter si rigenerano ogni settimana. `workflow_dispatch` serve per le run mirate (`regions`) o per
rigenerare tutte le regioni (`regions` vuoto). L'input `only` limita la run a un tipo di dati: `addresses`
(`address-grid`), `transit`, `guides`, `world-map` o `regions` (`build`); gli altri job produttori e i due
controlli non partono, e `publish` tiene le voci pubblicate di ciò che la run non ricostruisce. Esempio, solo
due celle dei civici: `gh workflow run publish-regions.yml -f only=addresses -f address_cells="4/6/7,4/7/4"`.
Con `guides` o `world-map` può non esserci niente da pubblicare (guide o mappa non cambiate): `publish` finisce in
verde con un avviso (`nothing=true`) e `deploy`, `after-deploy` e `cleanup` non girano. Con `all` e `regions` zero
frammenti restano un errore.

**Bucket e shard.** Il lavoro si divide su più giorni e, in ogni giorno, su 3 shard in parallelo, per due limiti:
le 6 ore massime di un job di GitHub Actions e l'uso corretto dei mirror Overpass pubblici. La divisione tra shard è
per peso, non per indice: il peso è il tempo dell'ultima generazione completa della regione (`region-timings.tsv`
sul sito), o 50 secondi per tile di terra se non c'è una misura. Se `region-timings.tsv` non si scarica,
`assemble.sh` fallisce; solo con un 404 (prima pubblicazione) parte da un file vuoto. Una regione interrotta dal tetto per
regione (45 minuti, 70 per `germania`, `canada-nunavut`, `regno-unito` e `russia-siberia`, elenco `HEAVY_REGIONS` del workflow) scrive almeno quel tempo, così il piano dopo non la mette con altre regioni lente. Senza bilanciamento più
regioni grandi (Canada, Stati Uniti, Russia, Brasile) potrebbero finire nello stesso shard e superare le 6 ore. Nelle run del calendario,
dopo le regioni del giorno, ogni shard riceve una coda di regioni in ritardo e di quelle del giorno dopo (quota
adattiva), avviate solo se la stima sta nel budget di tempo; le regioni del giorno oltre il budget passano a una
continuazione automatica.

**Run sovrapposte.** Il workflow non ha `concurrency`: un gruppo tiene al massimo una run in attesa, e una run
manuale lanciata durante un'altra farebbe annullare il bucket del giorno dopo rimasto in coda. Solo `publish` e `deploy` stanno
nel gruppo `pages` e solo `cleanup` nel gruppo `asset-cleanup` (una pulizia annullata in coda non perde nulla: la
successiva toglie gli stessi asset). Il gruppo `pages` tiene una sola run in attesa e una nuova annulla quella in
attesa: con tre run vicine la pubblicazione di quella di mezzo si perde. Le regioni si recuperano dai frammenti in
sospeso di `region-fragments`; guide, mappa del mondo e indici di civici e mezzi pubblici di quella run no. Una run
manuale non si lancia mentre un'altra aspetta la pubblicazione. Il gruppo non tiene insieme `publish` e `deploy` di
una stessa run: un'altra `publish` può entrare tra i due e fare il merge su un catalogo senza le voci della prima.
Per questo `deploy` firma solo se il `manifest.json` online è ancora quello su cui la sua `publish` ha fatto il
merge; altrimenti si ferma con un errore e la run va rilanciata. Gli asset di run diverse non si scontrano (versione
unica per run e tentativo) e la pulizia non tocca gli asset caricati da meno di 24 ore.

**Permessi.** A livello di workflow solo `contents: read`; `contents: write` ai job che creano release o caricano
asset, `pages` e `id-token` solo a `deploy`, il job che ha anche la chiave di firma; `publish`, dove girano Gradle e gli script della pipeline, ha solo `contents: read`. `GH_TOKEN` sta nell'ambiente dei soli passi che chiamano `gh`; gli script della pipeline che elaborano dati di terzi (`build-region.sh`, `build-cities.sh`, `build-cities-dump.sh` nel job `build`, e quelli di guide, mappa del mondo, civici e mezzi pubblici) girano senza (`env -u GH_TOKEN`), che serve solo agli upload. `deploy` firma solo un sito con la stessa impronta di quello assemblato e controllato da `publish`. I checkout dei job che scrivono sulle release hanno
`persist-credentials: false`, così il token di scrittura non resta nella configurazione git leggibile dal codice di
build.

**Prove in locale.** Gli script dei job (`.github/scripts/`, `.github/scripts/publish-regions/`) e quelli di
`scripts/` girano anche su un PC, Linux o Windows con Git Bash, dalla root del repository. Servono bash, curl, jq 1.7
o più recente, xz, unzip, python 3, un JDK per `./gradlew` e `gh` autenticato; go-pmtiles si installa con
`bash .github/scripts/install-go-pmtiles.sh`, osmium-tool è facoltativo. macOS non è supportato (`date`, `stat` e
`sed` di BSD). Fuori da GitHub Actions `.github/scripts/env.sh` dà alle variabili del runner un valore di prova
(cartella temporanea nuova, repository dal remote `origin`, run 0) e stampa invece di eseguire i comandi `gh` che
scrivono sul repository (esegue solo le letture: release, cache, run, `gh api` in GET): con `PUBLISH=1` li esegue
davvero. Anche `.github/scripts/cache_cleanup.py` fuori da Actions elenca soltanto, salvo `PUBLISH=1`. Su Git Bash
`scripts/portable.sh` fa di `python3` un alias di `python` e fa scrivere a `jq` righe senza `\r`. Ogni script crea una
sua cartella temporanea, che non si cancella da sola: per concatenare più script come nei job (per esempio
`build-shard.sh` e poi `assemble.sh`) si esporta prima la stessa `RUNNER_TEMP`. Esempi:

```bash
# Divisione in shard di alcune regioni (stampa il piano, scrive gli output in un file temporaneo)
REGIONS_INPUT=andorra,italia bash .github/scripts/publish-regions/plan-shards.sh
# Una regione come nel job "build", senza caricare nulla
SELECTED=san-marino bash .github/scripts/publish-regions/build-shard.sh
```

Il job `windows-scripts` di Android CI esegue i test Python e una di queste prove su Windows, perché uno script che
funziona solo su Linux si veda subito.

Il job `llm-smoke` di Android CI ("Modello vero con llama.cpp") gira quando cambiano le patch di llama.cpp, il commit
del submodule o gli script della prova: `.github/scripts/llm-smoke.sh` compila `llama-server` per la CPU dalla copia
patchata del submodule, come il build dell'app, e `scripts/llm_smoke.py` controlla poche risposte fisse del modello più
piccolo del catalogo dei modelli (risposta attesa, rifiuto, nessun `<think>`, grammatica della categoria). In locale
serve `cmake` nel PATH (su Windows anche Visual Studio con il C++) e il file del modello:

```bash
bash .github/scripts/llm-smoke.sh <file .gguf>
```

**Rumore noto nei log.** Messaggi che non dipendono dal progetto e non vanno inseguiti:

- `DeprecationWarning: Buffer() is deprecated` (Node, nei job `publish`, `deploy` e `after-deploy`): da `actions/download-artifact` 8.0.2,
  l'ultima versione;
- `The Configuration.setVisible(boolean) method has been deprecated` (Gradle, in Android CI): dal plugin Android
  (AGP 9.5.0, l'ultima stabile), non dagli script del progetto;
- emulatore su un runner senza schermo (Android CI, `device-tests`): `Could not open libX11.so`, `libX11-xcb.so`,
  `Feature QuickbootFileBacked is disabled`, `Failed to process .ini file`, `Netsim Wifi ... is gone`,
  `Emulator client has not yet been configured`, `cannnot unmap ptr`;
- `if-no-files-found: warn` e `digest-mismatch: error`: parametri delle action stampati nel log, non avvisi.

## Punti di interesse e confine

`build-region.sh` prende i POI dagli estratti Geofabrik con `scripts/geofabrik_pois.py` e li taglia sul confine
completo di OpenStreetMap della nazione o della suddivisione (`scripts/country_border.py`). Ogni oggetto ha un solo
punto sull'oggetto e sta nella regione il cui confine lo contiene. Le regioni russe hanno il confine della Russia e
rettangoli sovrapposti: un punto in più rettangoli va alla regione con il centro del rettangolo più vicino
(`--sibling`, campo `poi.scope` del catalogo). Gli estratti sono quelli che toccano il confine, non solo il rettangolo, e se ne scaricano 3
alla volta. Un errore temporaneo si riprova per circa 4 minuti; se tutti i tentativi falliscono senza un 4xx, il file
`fuori-uso-<host>` nella cartella degli estratti fa fallire subito per 30 minuti i download dallo stesso host, e le
regioni dopo passano subito a Overpass (quelle con gli estratti già in cache li usano comunque). Il file non entra
nelle cache di Actions.

Nel job `build` la cartella degli estratti (`GEOFABRIK_CACHE`) sta in due cache di Actions, salvate anche se il job
fallisce. Gli estratti ridotti ai POI e l'indice (`geofabrik-poi-<data UTC>-<shard>-…`) valgono un giorno: continuazioni
e nuovi tentativi dello stesso giorno li riusano, anche tra shard, il giorno dopo si riparte. Li toglie il job
`after-deploy` dell'ultima run della catena, quella che non lancia una continuazione. I confini di Nominatim e
i poligoni degli estratti (`geofabrik-borders-<shard>-<settimana ISO>-…`) valgono una settimana. Si salva solo se la
run ha aggiunto file; gli estratti interi e i file `.part` restano fuori, e oltre 1,5 GB di estratti ridotti per shard
non si salva nulla (il limite del repository è 10 GB, condivisi con Gradle, dump e traduzioni). Le copie superate le
toglie il job stesso.

- Il campo `poi.extracts` del catalogo elenca gli estratti usati per i POI della regione. Se uno di quelli pubblicati
  non viene più scelto, `build-region.sh` stampa un `::warning::` e la pubblicazione continua; il riepilogo dello shard
  ripete regione ed estratti. L'avviso non indica sempre POI mancanti: Geofabrik può aver diviso l'estratto in altri
  più piccoli, il rettangolo o il confine della regione può essere cambiato, oppure l'estratto era stato scelto solo
  per un poligono preso dal genitore. Negli altri casi una parte della regione può restare senza POI. Dopo la
  pubblicazione il confronto si fa con il nuovo elenco, quindi l'avviso non si ripete. Le voci senza il campo non danno
  avvisi; con Overpass resta l'elenco pubblicato.
- Se gli estratti non sono usabili, i POI vengono da Overpass, tile per tile. `geofabrik_pois.py --overpass` applica
  confine e sorelle sul nodo o sul `<center>` di Overpass, che per le vie aperte e le aree a C non è il punto
  sull'oggetto. La voce resta quindi senza `poi.borderRule` e `poi.scope`, e la run successiva rigenera i POI dagli
  estratti.
- Se alcuni chunk Overpass falliscono su una regione senza POI pubblicati, `build-region.sh` stampa un `::warning::`,
  pubblica il `poi.db` incompleto e scrive `poi.partial: true`: la run successiva lo rigenera. Con POI già pubblicati la
  regione fallisce e resta il pacchetto precedente.
- Le tile `.rd5` senza strade nel rettangolo della regione non hanno un file: il frammento le elenca in
  `routing.emptyTiles` (nome e `sourceKey`), così il confronto con il catalogo pubblicato non le vede come mancanti e
  la regione invariata non si rigenera a ogni run. L'app ignora il campo.
- I rettangoli non attraversano il meridiano di 180°. Le terre oltre il meridiano di una nazione con una sola regione
  non sono in nessuna regione: Chatham e Kermadec (Nuova Zelanda), Attu e Shemya (Alaska), la punta della Čukotka e
  l'isola di Wrangel (Russia), le Phoenix occidentali (Kiribati). Figi e Kiribati sono divise in due regioni per
  questo motivo. `scripts/bbox_audit.py` elenca le terre di ogni confine fuori da tutti i rettangoli.
- Fama e patrimonio: `generatePoi` salva il tag `wikidata` come numero (colonna `wikidata` di `poi.db`), poi
  `scripts/poi_wikidata.py` chiede a Wikidata (CC0), a lotti di 250 elementi, quante voci di Wikipedia e degli altri
  progetti sono collegate (`sitelinks`) e se il luogo è tutelato (`heritage` 1) o patrimonio dell'umanità UNESCO o parte
  di uno (`heritage` 2). Toglie il tag quando l'elemento non ha coordinate (una persona, come Napoleone sulla sua tomba)
  o le ha a più di 20 km dal POI (150 km per parchi nazionali, riserve naturali e catene montuose, il cui punto su
  Wikidata può stare lontano da quello di OSM: Fuji-Hakone-Izu 88 km), e quando è un centro abitato (un ufficio postale o una stazione con l'elemento del
  comune ne prenderebbero la fama). Le risposte valgono 60 giorni nella cache di `POI_WIKIDATA_CACHE`; dopo 10 minuti
  (`POI_WIKIDATA_MAX_SECONDS`) gli elementi rimasti aspettano la run successiva. Un errore non fa fallire la regione.
  `generatePoi` scrive già `heritage` 2 quando il POI ha il tag OSM `ref:whc` (il numero del sito) o
  `heritage:operator` con `whc` tra i valori, perché su Wikidata l'appartenenza al sito manca spesso (il Colosseo); `poi_wikidata.py` non
  abbassa mai quel valore. Quando `ref:whc` sta solo sul perimetro del sito ("Paris, rives de la Seine"), `geofabrik_pois.py`
  lo copia sui POI con il punto dentro che sono tutelati o culturali (tag `heritage` o `historic`, musei, attrazioni,
  opere d'arte, panorami, luoghi di culto; opere d'arte, targhe ed edicole solo con un nome; giardini, torri e ponti
  solo con wikidata; mai senza nome né wikidata, Stolpersteine, targhe commemorative, pietre di confine e miliari): il Louvre sì, i bar del
  centro no. Valgono anche i POI a meno di 10 m dal bordo, come le porte sulle mura. Il perimetro è anche quello delle
  relazioni membro di un sito (Amburgo) o un'area protetta con `heritage=1` e il numero del sito in `ref` (Bath); non lo
  sono le regioni (`boundary=region`, le Dolomiti) e le zone tampone. Nel ripiego su Overpass i perimetri arrivano da una query a parte (`out geom`); se fallisce, i POI restano
  senza fino alla run dopo, che li rigenera dagli estratti.
  Il patrimonio UNESCO è solo un fatto di OSM e di Wikidata: nessun emblema e nessun dato dai
  siti dell'UNESCO; la pagina delle licenze dice che Pocket Travel non è affiliata all'UNESCO.

## Firma dei file JSON

I JSON che l'app scarica sono firmati con ECDSA P-256 e SHA-256 (supportati da `java.security` su
Android API 26+, a differenza di Ed25519). Accanto a ogni file c'è `<nome>.sig`, la firma in formato DER
calcolata sui byte esatti del file:

| File | URL |
|---|---|
| `manifest.json` | `https://miracle091.github.io/pocket-travel/manifest.json` (+ `.sig`) |
| `address-grid.json` | `https://miracle091.github.io/pocket-travel/address-grid.json` (+ `.sig`) |
| `transit.json` | `https://miracle091.github.io/pocket-travel/transit.json` (+ `.sig`) |
| `app-status.json` | `https://github.com/miracle091/pocket-travel/releases/download/app-status/app-status.json` (+ `.sig`) |
| `online-models.json` | `https://github.com/miracle091/pocket-travel/releases/download/app-status/online-models.json` (+ `.sig`) |

La firma si fa nel workflow (`.github/scripts/sign-files.sh`) con la chiave privata del secret
`MANIFEST_SIGNING_KEY`, solo nel passo che la usa, nel job `deploy` (quello di `publish-regions.yml`); se il secret manca il job fallisce, per non pubblicare
file non firmati.

`app-status.json` si aggiorna in tre modi, tutti in `publish-apk.yml`:
- al rilascio dell'app (bump di `versionCode`): versione dal catalogo di main, con sha256 e dimensione
  (`apkSha256`, `apkSizeBytes`) di `app-release.apk`, calcolati nel job che lo compila
  (`.github/scripts/apk-fingerprint.sh`; facoltativi, assenti nei file fino alla 0.14.0); per ogni modello l'impronta
  che coincide con il file su Hugging Face, presa dal catalogo dei modelli o dal file online se la sua firma è valida
  (`scripts/resolve_ai_models.py`). Se nessuna coincide il job si ferma prima di compilare: una release che
  rifiuterebbe i download non esce;
- lancio manuale con `update_models`, avviato da `scripts/upload_hf.py --update-app-status` dopo il
  caricamento di un GGUF con lo stesso nome file: cambia solo sha256 e dimensione di quei modelli, dopo aver
  verificato la firma del file online e le impronte su Hugging Face. Le app dalla 0.9.1 verificano il
  download con queste impronte, quindi il modello nuovo si scarica senza rilasciare l'app; lo script poi
  aggiorna anche `LlmModelCatalog.kt`, che resta la riserva quando l'app non raggiunge `app-status.json`;
- lancio manuale con `resign_app_status`: lo ricostruisce dal tag della versione rilasciata, con le stesse
  regole del rilascio per le impronte (quella dell'APK solo dal file online con firma valida e lo stesso `versionCode`, altrimenti nessuna), e lo firma.

Le model card dei sei modelli addestrati sulle guide (`model-cards/qwen3.5-*-GGUF.md`) non si modificano a mano: si
generano con `scripts/render_cards.py` da `model-cards/template.md` (le parti comuni, con i blocchi
`<!-- it -->`/`<!-- en -->` per il testo che cambia con la lingua) e `model-cards/models.json` (file, dimensioni,
memoria in uso e risultati di ogni modello). La fascia di RAM e la percentuale si calcolano con le costanti dell'app
(`GgufMetadata.kt`, `DeviceAiCapability.kt`), come in `minRamTierFor`. La tabella «Files» mette a confronto il file attuale con
quelli superati ancora nella repo (`outdated_files` in `models.json`, come i Q4_K_M del v10 che le versioni 0.13 e
precedenti dell'app scaricano): memoria, fascia di RAM e percentuali di rifiuto sul totale delle domande da rifiutare e
di quelle con la risposta nel contesto, con l'avviso che i file superati servono solo per i test. Il paragrafo «Why
Q5_K_M» usa il KL medio dal modello a 16 bit di Q4_K_M e Q5_K_M sugli stessi pesi (`quant_kl`). I risultati del test esteso si copiano dai
log di `eval_gguf.py --extended` con `render_cards.py --results <repo> <log del modello> <log del modello base>`.
`upload_hf.py --card model-cards/<repo>.md` carica la card come `README.md` della repo; `test_render_cards.py` fallisce
se una card nel repository non è quella generata. Le sei repo sono nella Collection
[Pocket Travel](https://huggingface.co/collections/pockettravel/pocket-travel).

`online-models.json` è l'elenco dei modelli proposti per i servizi del motore Online, con i prezzi per la stima
del costo. Si scrive a mano in `feature/ai/src/main/assets/online-models.json`, che resta nell'APK come elenco di
riserva; `publish-online-models.yml` lo controlla, aggiunge `publishedAt`, lo firma e lo pubblica sulla release
`app-status` a ogni push su `main` che lo modifica. Per ogni servizio (`CHATGPT`, `MISTRAL`, `GEMINI`, `CLAUDE`):
un solo modello con `"role": "auto"` (l'opzione Automatico), gli altri con `"capable"`; `"temperature": false` per
i modelli che rifiutano una temperatura impostata o non la usano più; `"vision": true` per quelli che leggono
anche le immagini (foto dalla chat; assente vale false); prezzi in dollari per milione di token. Come
`app-status.json`, resta quello del progetto anche con il catalogo di un fork.

Il workflow parte anche ogni lunedì e, prima della firma, aggiunge `otherModels`: gli altri modelli di chat di ogni
servizio con prezzi, temperatura e `vision` (dalle modalità d'ingresso di models.dev), scritti da `scripts/online_models.py` unendo LiteLLM
(`model_prices_and_context_window.json`) e models.dev (`api.json`), tutti e due MIT. L'app li propone solo se
compaiono in `/models` dell'account. Senza le fonti, o con più di 60 modelli per servizio o un prezzo oltre 1000
dollari per milione di token, il file si pubblica senza `otherModels`, con un avviso.

`exchange-rates.json` dà i tassi di cambio indicativi dei fatti rapidi delle guide. `publish-exchange-rates.yml` lo
prepara ogni giorno da Frankfurter v2 (`/v2/rates?base=EUR`, solo le valute di `/v2/currencies`, il peso cubano da
`providers=BCC`) con `scripts/exchange_rates.py`, aggiunge `publishedAt`, lo firma e lo pubblica sulla release
`app-status`. Se Frankfurter non risponde o dà meno di 100 valute, il job fallisce e resta il file precedente.

Impostazione della chiave (una volta sola; la chiave privata non va mai committata):

```bash
# chiave privata (PEM)
openssl ecparam -name prime256v1 -genkey -noout -out key.pem
# chiave pubblica da incorporare nell'app: DER in base64, su una riga
openssl ec -in key.pem -pubout -outform DER | base64 -w0
# secret del repository
gh secret set MANIFEST_SIGNING_KEY < key.pem
```

Senza ricompilare l'app, il catalogo di un fork si usa da **Altro → Impostazioni → Catalogo**: si inseriscono l'indirizzo di `manifest.json` (solo https) e la chiave pubblica in base64. L'app scarica `manifest.json` e la sua firma, li verifica e solo allora salva il catalogo e si riavvia. I file del catalogo devono stare sull'host di `manifest.json` o su `github.com` (asset delle release). `app-status.json` e `online-models.json` restano quelli del progetto, verificati con la chiave del progetto.

Nella CI del progetto anche la pipeline usa `manifest.json`, `address-grid.json` e `transit.json` pubblicati solo con la firma valida per la chiave incorporata nell'app (`verify_published_signature` in `scripts/lib.sh`): una firma mancante o non valida vale come un download non riuscito. Nei fork, firmati con un'altra chiave, la verifica si salta.

Per controllare a mano un file scaricato:

```bash
openssl ec -in key.pem -pubout -out pub.pem
openssl dgst -sha256 -verify pub.pem -signature manifest.json.sig manifest.json
```

## Numeri civici a celle (`address-grid.json`)

I numeri civici (OSM + Overture) non si pubblicano per regione ma in celle di una griglia: job `address-grid` di
`publish-regions.yml`, una cella alla volta con `scripts/build-address-cell.sh`, indice unito da
`GenerateAddressGrid.kt` e controllato da `validateAddressGridJson` (`ValidateManifest.kt`).

- **Cella**: nodo `z/x/y` del quadtree Web Mercator con `z <= 14` (`tileZoom`), che contiene le tile z14
  discendenti. Il file è un PMTiles con i numeri civici di quelle tile (`GenerateAddresses --cell`) e, se ci sono
  vie, un indice di ricerca `addresses-search.db`. Le celle senza dati non esistono.
- **Partizione**: le celle dell'indice pubblicato più quelle del seme `address-grid-seed.tsv` (righe
  `z/x/y`, da `scripts/seed-address-grid.py`) non ancora coperte, cioè né pubblicate né antenate di una
  cella pubblicata, né discendenti di una cella pubblicata (`scripts/address_seed_uncovered.py`). Nessuna
  cella dell'indice è antenata di un'altra.
- **Seme rigenerato**: a ogni rilascio Overture il job rigenera il seme prima di costruire la partizione
  (`.github/scripts/publish-regions/address-seed.sh`). `scripts/overture_rowgroups.py` legge dal rilascio
  solo i metadati Parquet del tema addresses (`parquet_metadata`: rettangolo e righe di ogni row group, circa
  16.000 row group in 20 secondi) e scrive il CSV che legge `seed-address-grid.py`, lanciato con
  `--min-zoom 7` sul `manifest.json` pubblicato. Il seme sta in `actions/cache` con chiave
  `address-seed-<rilascio>`: le run con il seme in cache fanno solo la richiesta dell'elenco dei rilasci.
  Nella run che rigenera il seme, ogni sua riga a zoom 7 o più senza copertura dell'indice pubblicato produce
  un `::warning::` con l'id della cella (segnalando quelle assenti dal seme del repository: aree dove i civici
  sono comparsi in un rilascio nuovo). Quelle celle entrano nella quota giornaliera come le altre righe del
  seme; una cella che resta senza civici non si pubblica e torna nella quota dopo 30 giorni (a novembre 2026
  il seme rigenerato ha 160 righe senza copertura, quello del repository 36, soprattutto in Groenlandia,
  Alaska e Madagascar). Se Overture o DuckDB falliscono, il passo non blocca la run e vale il seme del repository
  (`address-grid-seed.tsv`, da rigenerare a mano con gli stessi due script).
- **Crescita**: se il `.xz` di una cella supera `ADDRESS_CELL_MAX_BYTES` (10.000.000 byte) si pubblicano al
  suo posto i 4 figli con dati, ricorsivamente fino a z14 (lì la cella resta oltre il tetto, con un
  warning). Una cella sotto `ADDRESS_CELL_MIN_ZOOM` (7 nel workflow) si divide anche sotto il tetto,
  direttamente nelle celle a quello zoom che hanno almeno una tile z14 di civici
  (`scripts/address_cell_children.py`, sul file pubblicato della cella o su quello appena generato): una
  regione piccola non scarica più una cella grande quanto mezzo continente, e le aree senza civici restano
  senza celle. Le celle non si fondono mai: gli id restano stabili. Se una fonte o `generateAddresses` fallisce
  per una cella figlia di una divisione, `build-address-cell.sh` esce con errore e resta la cella genitore
  dell'indice.
- **Ricostruzione**: ogni notte le celle con `cksum(id) % 30` uguale al giorno dall'epoca `% 30`; una cella
  pubblicata da meno di `ADDRESS_CELL_MAX_AGE_DAYS` (30) giorni tiene la sua voce, e una cella rigenerata
  con lo stesso sha256 tiene versione e asset pubblicati. Input manuali: `address_cells` (id della
  partizione separati da virgola, al posto della quota del giorno) e `address_cell_max_age_days` (-1 =
  rigenera anche le celle recenti).
- **Release**: `address-cells-<n>` con `n = cksum(id) % ADDRESS_CELL_RELEASES` (24), calcolato sulla cella
  scelta per la run (i figli di una divisione finiscono nella stessa release). Erano 6, poi 12: 24 è multiplo di
  12, quindi le celle con `n < 12` restano dove sono e le altre passano alle release 12–23 solo quando si
  rigenerano. La pulizia finale guarda tutte le `address-cells-*`. Asset caricati:
  `cell-<z>-<x>-<y>--<version>--addresses.pmtiles.xz` e `...--addresses-search.db.xz`.

Indice, firmato come gli altri JSON e puntato dalla voce `"addressGrid": { "version", "url", "sizeBytes",
"sha256" }` di `manifest.json`:

```json
{
  "version": "2026.10.01.123.1",
  "tileZoom": 14,
  "cells": [
    { "id": "12/2178/1500", "version": "2026.09.30.120.1",
      "file":   { "name": "cell-12-2178-1500--<version>--addresses.pmtiles", "url": "...", "sizeBytes": 0, "sha256": "..." },
      "fileXz": { "name": "cell-12-2178-1500--<version>--addresses.pmtiles.xz", "url": "...", "sizeBytes": 0, "sha256": "..." },
      "search": { "file": { ... }, "fileXz": { ... } } }
  ],
  "attributions": [ { "source": "OpenStreetMap", "license": "ODbL-1.0", "url": "..." } ]
}
```

- `cells` ordinato per `id` come testo (`"4/11/4"` prima di `"4/9/3"`): l'app rifiuta l'indice in un altro ordine; `url` è sempre quello del `.xz`, `file` ne dà dimensione e sha256
  decompressi. `search` è facoltativo (le app vecchie lo ignorano).
- `attributions` (schermata Licenze): OSM, Overture con i distributori e il testo di ogni fonte ammessa
  dalla lista bianca `overture-address-sources.tsv`, anche se le celle di oggi non la usano.
- L'app scarica le celle che intersecano il rettangolo della regione, le unisce in un solo
  `addresses.pmtiles` locale e usa come versione dei numeri civici `grid-` + i primi 16 esadecimali dello sha256
  degli `id@version` delle celle ordinati (`+search` per le celle con l'indice di ricerca;
  `AddressGridSelection.kt`).

## Completamento dei biglietti (asset di `feature/vault`)

`scripts/vault_travel_data.py` scrive `airports.tsv.gz` e `airlines.tsv.gz` in `feature/vault/src/main/assets`; si
lancia a mano e i due file si committano. Fonti:

- aeroporti da OurAirports (pubblico dominio), compagnie da Wikidata (CC0) e da OpenTravelData, senza i sistemi di
  prenotazione (tipo `G`, come Amadeus `1A` e Sabre `1S`);
- nomi italiani delle città da Wikidata (CC0), senza i luoghi che sono regioni o contee (ABC dava "Castiglia-La
  Mancia");
- da OpenTravelData (CC BY 4.0, nomi da GeoNames, CC BY 4.0):
  - il nome italiano della città per gli aeroporti senza un nome da Wikidata;
  - le città con più aeroporti (`ROM · Roma · CIA, FCO`);
  - stazioni e autostazioni d'Europa con codice IATA (Milano Centrale `XIK`);
  - le compagnie con un codice IATA che Wikidata non ha (Korean Air `KE`, Azul `AD`), tolte quelle che Wikidata
    dà per chiuse con lo stesso nome e codice (OPTD non segna tutte le chiusure: Jet Airways `9W`).

OpenTravelData si scarica a un commit fisso, con controllo SHA-256. Si legge solo la cartella `opentraveldata/`, mai
`data/`, che contiene dati di IATA, OAG e altri. Si tengono solo le righe ancora valide e mai le colonne `page_rank`,
`wac`, `unlc_list` e `uic_list`. Per aggiornarlo si cambiano commit e impronte in `OPTD_URL`, `OPTD_POR` e
`OPTD_AIRLINES`. Questi dati stanno solo negli asset dell'APK: non si uniscono alle tabelle ODbL dei pacchetti delle
regioni (CC BY 4.0 e ODbL non sono compatibili senza deroga). L'attribuzione è in `app/aboutlibraries/libraries/data-airports.json`
e nelle stringhe `licenses_*_airports`.

## Vaccinazioni (tabelle `vacc_*` di `guides.db`)

I dati vaccinali sono file TSV curati a mano in `content/src/main/resources/vaccinations/` (febbre gialla in
ingresso, in uscita e per rischio, polio, requisiti speciali come Hajj e Umrah, vaccini raccomandati per
destinazione). Le fonti sono Travel.gc.ca (Open Government Licence - Canada 2.0) e TravelHealthPro (Open
Government Licence v3.0): i fatti sono riscritti con parole proprie e le fonti sono indicate nelle righe `#` di ogni
file. `GenerateVaccinations.kt` li scrive in `guides.db` come tabelle `vacc_*`, tutte le righe e non solo quelle delle
regioni pubblicate, perché partenza e scali di un viaggio possono essere paesi senza regione; la validazione è in
`GenerateVaccinationsTest`. `scripts/vaccinations_draft.py` scarica i dati di Travel.gc.ca e produce solo bozze da
rivedere a mano: non vanno copiate nel repository così come sono.

Requisiti polio in ingresso senza fonte aperta e attuale (ricerca dell'8 ott 2026): per Egitto, Nepal, Iran e India
`polio-entry.tsv` ha solo righe con provenienza `UNLISTED`, dal FCDO (India, Nepal, Iran) e da France Diplomatie
(Egitto), che dicono che un requisito esiste. L'app ne fa una voce "da valutare" per qualunque provenienza, con il
link al sito degli esteri della nazionalità dell'utente. Cosa dicono le fonti:
- OMS, elenco per paese del 2022: CC BY-NC-SA 3.0 IGO, non usabile.
- FCDO (Open Government Licence v3.0): per India, Nepal e Iran il vaccino serve a chi arriva da un paese colpito dalla
  polio, senza elenco di paesi, tipo di vaccino o finestra; per l'Egitto nulla. TravelHealthPro rimanda all'OMS.
- Travel.gc.ca, pagina "Entry and exit requirements" dell'India: 8 paesi di provenienza (Afghanistan, RD Congo,
  Etiopia, Kenya, Nigeria, Pakistan, Somalia, Siria), che non coincidono con l'ordine del Ministero della salute
  indiano del 10 giugno 2024 (OPV o IPV almeno 4 settimane prima, certificato valido un anno, per chi ha il passaporto
  o risiede in Afghanistan, Pakistan, Camerun, Nigeria, Malawi, Mozambico, Madagascar, Congo, RD Congo, Somalia e
  Siria). L'ordine è "All Rights Reserved", quindi serve solo da controllo.
- France Diplomatie, pagine "Santé" (Licence Ouverte 2.0, riuso commerciale ammesso): elenchi per Egitto (Afghanistan,
  Nigeria, Pakistan, Papua Nuova Guinea, Somalia; Kenya, Niger, RD Congo, Siria) e Nepal (Afghanistan, Kenya, Nigeria,
  Pakistan, Papua Nuova Guinea, Somalia) che sembrano fermi al 2018–2019 e per l'Egitto non coincidono con quanto
  riportato dalla stampa nel 2023; per l'India solo vaccino orale per i residenti dei paesi colpiti, per l'Iran nulla.
- Senza dati sulla polio in ingresso o con licenza non compatibile: Smartraveller, SafeTravel, FORTH (Giappone),
  KDCA, Irlanda, Spagna, Wikipedia e Wikivoyage, International SOS, IATA Timatic.

Il controllo deriva segnala quando Travel.gc.ca cambia la sezione polio della pagina d'ingresso (vedi sotto).

Il controllo deriva `scripts/vaccinations_drift.py` confronta le fonti con l'istantanea `vaccinations-drift.tsv`
(per ogni paese, le frasi di Travel.gc.ca su febbre gialla e polio e l'elenco dei vaccini della pagina "Health", la
sezione polio della pagina "Entry and exit requirements", più l'hash del PDF
saudita per Hajj e Umrah) e controlla che l'OMS non abbia pubblicato uno statement polio più recente di quello di
`polio-status.tsv`. Gira nel job `vaccinations-check` di publish-regions, col bucket del lunedì e nelle run manuali:
se qualcosa è cambiato lascia un warning e il resoconto nel riepilogo della run, senza toccare i TSV e senza
bloccare la pubblicazione. Dopo aver aggiornato i TSV a mano si rigenera l'istantanea con
`python scripts/vaccinations_drift.py --update` e si committano insieme.

## Città, guide e dataset di addestramento

- **Popolazione e capitale delle città**: `scripts/city_population.py` è usato da `extract-cities-dump.py` e
  `extract-cities-dump-en.py`. La popolazione viene dal campo "Abitanti" di Wikivoyage, in alternativa da Wikidata
  (P1082); la capitale della regione da Wikidata (P36). Finiscono nelle colonne `population` e `capital` di
  `cities.db`; senza dati la città resta senza popolazione. Le coordinate (Wikidata P625) finiscono nelle colonne
  `latitude` e `longitude`: con queste l'assistente calcola la distanza tra due città nominate in una domanda.
  Il campo facoltativo `climate` (`title`, `months`: 12 oggetti da gennaio con `tempMax`, `tempMin`, `precipMm`,
  `rainDays`) diventa la tabella `city_climate` di `cities.db` (una riga per città e mese, con `sourceUrl` della voce),
  scritta sempre, anche vuota; non cambia `city_sections`.
  Wikidata e Wikipedia non fanno fallire la regione: con un errore di rete o il tetto di tempo il `cities.db` esce senza
  quei dati. Per questo la voce `cities`/`citiesEn` del catalogo ha `stats` (`scripts/cities_db_stats.py`: città con
  popolazione, città con coordinate, sezioni di Wikipedia) e `build-cities.sh` tiene il pacchetto pubblicato, con un
  `::warning::`, se un valore cala di oltre il 10%. Le voci pubblicate prima di `stats` non si confrontano. Quando i dati
  sono calati davvero alla fonte, una run manuale con `force_cities` (`FORCE_CITIES=1`) pubblica lo stesso il pacchetto nuovo.
- **Dati dei paesi**: `scripts/wikidata_countries.py --out content/src/main/resources/countries.tsv` scrive da
  Wikidata (CC0) una riga per regione di `regions.sh` con capitale, valuta, lato di guida, prefisso, lingue ufficiali,
  fusi orari, numeri di emergenza, prese e tensione, con le etichette in italiano e in inglese. I fusi orari sono
  normalizzati come `UTC+01:00` (ora solare), le prese come lettere A-N. Le regioni dei paesi divisi (stati USA,
  province...) e le Canarie prendono capitale e fusi orari dal proprio elemento Wikidata, il resto dal paese; senza
  una capitale propria restano senza capitale. La tabella `CORREZIONI` dello script corregge gli errori noti di
  Wikidata; lo script avvisa delle regioni senza elemento. Il TSV è un file curato: si rigenera a mano, non nel job
  delle guide, e si rivede il diff prima del commit. `GenerateCountryFacts.kt` lo usa per i Fatti rapidi di
  `guides.db` e `guides-en.db`. I campi della pagina Wikivoyage italiana hanno la precedenza: lingua, elettricità,
  fuso orario e valuta nella guida italiana; lingua, elettricità e fuso orario nella guida inglese, quando si
  possono tradurre. Wikidata aggiunge capitale, prefisso, lato di guida e i campi mancanti. I numeri di emergenza
  restano quelli di `emergency-numbers.tsv`.
- **Storia e clima delle città**: `scripts/city_wikipedia.py`, usato dagli stessi due script, trova la voce di
  Wikipedia (IT o EN) della città dal sitelink dell'elemento Wikidata della pagina di Wikivoyage e ne prende le sezioni
  Storia e Clima (History e Climate in inglese) dall'API di Wikipedia, a lotti: i dump completi (IT ~5 GB, EN ~24 GB)
  non stanno nei runner. `GenerateCities.kt` le pulisce come le guide e le scrive in `cities.db` come categorie
  `STORIA` e `CLIMA`, con la voce come `sourceUrl`; la Storia si ferma all'ultimo paragrafo entro 4.000 caratteri.
  Le versioni dell'app che non conoscono le due categorie le saltano all'import. Mai fatale: un errore di rete lascia
  le città senza le due sezioni. Il tempo è limitato a 20 minuti per shard e lingua (`MAX_SECONDS`); l'Italia in
  italiano, ~2.700 città, ne richiede circa 4, in inglese circa uno.
- **Sezioni di Wikipedia delle guide**: `scripts/country_wikipedia.py`, lanciato da `build-guides.sh` per ogni lingua,
  trova allo stesso modo la voce di Wikipedia di ogni regione (dalla pagina di Wikivoyage EN di `regions.sh`) e ne
  prende le sezioni Gastronomia o Cucina, Tradizioni e Festività, Media o Mezzi di comunicazione, Telecomunicazioni o
  Comunicazioni (in inglese Cuisine, Traditions, Holidays e Festivals, Media, Telecommunications o Communications).
  `generateGuides --wikipedia` (`CountryWikipedia.kt`) le pulisce come le guide e le aggiunge in fondo alla guida, in
  ogni caso, nelle categorie `CIBO_BEVANDE`, `USI_COSTUMI`, `VITA_QUOTIDIANA` e `CONNETTIVITA`, con la voce come
  `sourceUrl`: le app che già mostrano le fonti di Wikipedia le vedono senza aggiornamento. Una sezione che pulita
  resta sotto i 200 caratteri (di solito il solo rimando alla voce a parte) si scarta, una lunga si ferma all'ultimo
  paragrafo entro 4.000 caratteri. Mai fatale: le regioni la cui voce non si legge tengono le sezioni di Wikipedia
  del `guides.db` pubblicato. Con le voci di ottobre 2026 escono circa 250 sezioni di 160 regioni in italiano e 390 di 250
  regioni in inglese.
- **Termini locali**: `scripts/local_terms.py`, lanciato da `build-guides.sh` per ogni lingua, legge da Wikidata le
  categorie di Wikipedia del paese di ogni regione (argomenti del paese, P971, e la cucina nazionale) e ne prende le
  voci (piatti, bevande, feste, usanze, abiti, strumenti) con i redirect come nomi. Tiene quelle che la pagina di
  Wikivoyage della regione nomina come parola intera, senza accenti né maiuscole, e scarta elenchi, disambigue, persone
  e luoghi, e i nomi che sono il titolo di un'altra voce. Per ogni termine scrive il nome usato dalla guida, gli altri
  nomi, l'introduzione della voce (fino a 600 caratteri, per frase intera), URL e revisione. Una seconda fonte aggiunge
  i testi in grassetto o corsivo delle sezioni su mangiare, bere, eventi, acquisti e usanze che sono voci di Wikipedia
  legate al paese su Wikidata (paese d'origine P495, o paese P17 se non sono un luogo) e di un tipo da cibo, feste,
  abiti o strumenti; la prima fonte vince sui doppioni e, se il tempo non basta, la regione esce con la sola prima.
  `generateGuides
  --local-terms` (`LocalTermRow.kt`) li scrive nella tabella `guide_terms`; le regioni non lette tengono i termini del
  `guides.db` pubblicato. Mai fatale, 20 minuti per lingua (`MAX_SECONDS`), che non bastano per tutte le regioni: la
  tabella `guide_terms_read` di `guides.db` tiene la data dell'ultima lettura di ogni regione, e con `--published` lo
  script legge prima le regioni mai lette, poi quelle lette meno di recente. Date nuove senza altri cambi pubblicano un
  `guides.db` solo se la lettura più vecchia pubblicata ha più di 28 giorni (`TERMS_READ_MAX_AGE_DAYS`): al più un
  download in più ogni quattro settimane. Su dieci nazioni di prova escono circa 190
  termini in italiano e 400 in inglese (100 e 300 KB), con una precisione del 96-98% controllata a mano; l'inglese
  richiede 11-14 minuti per le risposte 429 di Wikimedia.
- **Misura della scelta del contesto**: `scripts/eval_retrieval.py` replica in Python la scelta del contesto di
  `TravelAssistant.kt` e `FtsRanking.kt` (BM25, città nominata nella domanda, paragrafi del contesto) e la misura sulle
  guide pubblicate di alcune regioni, con Storia e Clima da Wikipedia se i `cities.db` pubblicati non li hanno ancora,
  e domande costruite da schemi di domanda fissi (pratiche sulle città, sul paese, storia e clima). Stampa quante volte la sezione
  attesa entra nel contesto e quante volte la risposta ci sta dentro. Va aggiornato insieme alla scelta del contesto
  dell'app; `--lang en` misura le guide e le domande inglesi, `--no-wikipedia` misura senza le due sezioni,
  `--questions reworded` usa le stesse richieste con altre parole e `--questions other-lang` le domande nell'altra
  lingua (stesse città nei tre casi), `--questions general` le domande generali sulle pagine della guida generale,
  `--questions control` le domande di controllo (mai usate per costruire le liste di parole), `--questions dev` e `dev2`
  i controlli di prima, diventati serie di sviluppo, `--questions other-country` le domande che nominano un'altra nazione (cercate nella sua guida, `CountryGuides.kt`),
  `--questions unanswerable` 60 domande per lingua a cui le guide non rispondono (parcheggio in aeroporto, veterinari,
  dentisti, colonnine di ricarica: il modello deve rifiutare), `--questions terms` le domande sui termini locali di
  `guide_terms` («Cos'è …?», fino a 20 termini per regione: attesa la voce di Wikipedia del termine al primo posto),
  `--no-terms` la ricerca senza i termini locali (per confrontare le altre serie),
  `--guides-db` un `guides.db` locale al posto di quello pubblicato, `--keep-data` i file già nella cache
  senza riscaricarli (una misura lunga resta sugli stessi dati se nel frattempo esce un catalogo nuovo), `--word-lists` la ricerca con le liste di parole
  che l'app usa (`word_lists.txt` in `feature/ai/src/main/resources/pockettravel/`, letto da `scripts/word_lists.py`;
  senza l'opzione si misura la ricerca senza liste), `--model-categories` le categorie
  che il modello sceglie quando le liste non ne riconoscono nessuna (`ModelQuestionCategory.kt`), scritte da
  `scripts/model_categories.py` con un GGUF e lo stesso prompt dell'app, `--baseline FILE` il confronto con una misura
  di riferimento (scritta la prima volta, o con `--write-baseline`): stampa le domande guadagnate e perse, e con
  `--questions control` un saldo negativo fa uscire con errore, `--online` il contesto dei modelli online (6 sezioni,
  8.000 caratteri con i marcatori dei blocchi, senza la nota personale e senza le sezioni calcolate dall'app). Con la variabile `WORD_LISTS=FILE` si misura un'altra
  copia delle liste; `scripts/build_word_lists.py` ne scrive una con le radici candidate tratte dalle guide (le parole
  tipiche delle sezioni di ogni categoria, con il log-odds e il prior di Dirichlet). La tabella delle guide contiene tutte le regioni,
  come nell'app, perché le statistiche di BM25 valgono per tutta la tabella. Anche `make_context`
  (`generate_sft_dataset.py`), che costruisce il contesto dei dataset SFT e dei set di valutazione, sceglie i paragrafi
  come l'app (`test_make_context.py` lo confronta con la replica di `eval_retrieval.py`).
- **Ricerca e modello insieme**: `eval_retrieval.py --contexts FILE` scrive per ogni domanda il contesto dell'app e le
  sezioni entrate nel contesto (`parts`: titolo, categoria, città, se è la sezione attesa o una pagina della guida
  generale, paragrafi); `eval_gguf.py --contexts FILE ...` fa rispondere il modello a quei contesti e stampa i rifiuti
  con e senza la sezione attesa nel contesto e quante risposte usano la sezione attesa o la pagina della guida
  generale, con il confronto tra la prima ricerca dei file e le altre. `eval_answers.py <risposte> [--baseline RICERCA]`
  rifà lo stesso conto sulle risposte salvate con `--answers`. Una risposta usa una sezione se almeno il 30% delle sue
  parole di 6 o più lettere sta nei paragrafi di quella sezione: è una misura lessicale, utile per confrontare due
  ricerche sulle stesse domande, non come valore assoluto. Con `--pairs` e i contesti delle serie direct, reworded e
  other-lang, `eval_gguf.py` misura anche la coerenza tra domande equivalenti: stessa decisione di rifiuto e sezione
  attesa usata in tutte e due le risposte.
- **Seconda passata dopo un rifiuto** (misura, non nell'app): `eval_retrieval.py --second-pass cut-first|new-first`
  costruisce per ogni domanda anche un secondo contesto con quello che il primo ha lasciato fuori (i paragrafi tagliati
  dai 2.000 caratteri e le sezioni dalla 4ª alla 6ª; `cut-first` mette prima i paragrafi, `new-first` le sezioni) e
  conta quante sezioni attese e risposte stanno solo lì; con `--contexts` lo scrive nelle righe (`second_context`,
  `second_parts`). `eval_gguf.py --contexts FILE ... --second-pass` fa rispondere di nuovo il modello col secondo
  contesto alle righe rifiutate e stampa i rifiuti recuperati, con e senza la sezione attesa, e le risposte nuove alle
  domande senza risposta. Sul 2B v11 (2026-11-17), su 561 rifiuti sbagliati, la seconda risposta era utile in circa 27
  casi e sbagliata o fuori tema in circa 106, e le domande senza risposta rifiutate scendevano dall'80,0% al 73,3% in
  italiano e dal 90,0% all'88,3% in inglese: per questo l'app non la fa.
- **Numeri nelle risposte**: `scripts/check_answer_numbers.py <risposte.jsonl> [--test <test esteso>] [--out FILE]`
  segnala i numeri delle risposte salvate da `eval_gguf.py --answers` (telefoni, prezzi, orari, date, distanze, anni)
  che non stanno nel contesto né nella domanda, dopo aver normalizzato decimali, migliaia, orari e prefissi telefonici.
  Non servono modello né GPU; i rifiuti e un numero tagliato in fondo a una risposta troncata non si contano.
- **Oracolo del test**: `scripts/eval_answers.py --oracle <test esteso o dataset> [...]` passa le risposte attese
  dagli stessi controlli delle risposte dei modelli (`score` e `instruction_checks` di `eval_common.py`); di un dataset
  prende solo le regioni di test, il set di validazione di `train_lora.py`. Ogni riga che non passa (positivo letto come
  rifiuto, negativo senza la frase di rifiuto, risposta fuori dal contesto, oltre 450 caratteri, nella lingua sbagliata)
  è un errore della riga o del controllo, non di un modello: va corretta prima di confrontare i modelli.
- **Confronto tra due modelli**: `scripts/compare_answers.py <risposte A> <risposte B> [--names A B]` dà per tipo di
  riga le risposte giuste con l'intervallo di Wilson e il test di McNemar esatto sulle righe appaiate (percentuali
  comprese; `pos_injection` resta fuori dai totali e le righe non appaiate danno un avviso); il p di ogni tipo
  è corretto anche con Holm-Bonferroni su tutti i tipi, perché su una dozzina di confronti qualche p < 0,05 esce per
  caso. `scripts/check_regressions.py <riferimento> <nuovo> [--bench BASE NUOVO]` esce con 1 se le risposte giuste di
  tutti i negativi o di tutti i positivi calano di oltre `--points` punti (default 3), se un tipo di riga peggiora con
  p < 0,05 dopo la correzione di Holm, se la quota di risposte oltre 450 caratteri o nella lingua sbagliata cresce di
  oltre `--points` punti, se i due file hanno meno dell'80% delle righe in comune o se tg cala di oltre `--tg-percent`
  (default 10). La quota di risposte fuori dal contesto compare solo come avviso: la misura è lessicale e i modelli
  che parafrasano, come quelli online, darebbero falsi allarmi. Un negativo è giusto se la risposta rifiuta, e se usa
  la frase di rifiuto del training anche sul tema della risposta attesa («…sugli hotel», non «…sui treni»); rifiuto e
  fedeltà al contesto si misurano dopo un eventuale blocco `<think>` iniziale. I file di risposte salvati prima del
  2026-11-11 hanno il giudizio di prima (senza il tema e con le frasi della guida come «does not cover» lette come
  rifiuti): prima di confrontarli con file nuovi si riscrivono con `eval_answers.py <risposte> --test <test esteso>
  --out <file>`, che ricalcola i controlli (`compare_answers.py` e `check_regressions.py` leggono i campi salvati).
- **Controllo di un GGUF**: prima di misurare o caricare un GGUF, `scripts/check_gguf.py <file .gguf> --tokenizer
  <tokenizer.json del modello base> --llama-cpp <binari> [--lang en] [--user-instructions-only]` (l'ultima opzione: il
  prompt dei modelli v12) stampa i metadati del tokenizer e controlla che
  l'EOS o l'EOT sia `<|im_end|>`, che ci sia il template e che llama.cpp tokenizzi il prompt dell'app come il tokenizer
  di Hugging Face; altrimenti esce con errore. Servono i pacchetti `gguf` e `tokenizers`, gli stessi della conversione
  (`requirements/requirements-convert_hf_to_gguf.txt` di llama.cpp).
- **Guide**: la sottosezione "Costo della vita" ("Cost of living" in inglese) viene omessa da guide e città. Le guide
  delle nazioni hanno anche "Cosa vedere" e "Cosa fare" ("See" e "Do"), come quelle delle città, categoria `COSA_VEDERE`. I fatti
  rapidi delle guide inglesi comprendono anche la lingua e i numeri di emergenza, come quelli italiani.
- **Guida generale**: `build-guides.sh` scarica anche le pagine tematiche di Wikivoyage di `GENERAL_GUIDE_PAGES` (salute,
  jet lag, mal di montagna, assicurazione, documenti, visti, borseggiatori, truffe, pagamenti, mance solo in inglese,
  telefono) e `generateGuides --general-guide` le scrive in `guide_sections` con regionId `_general` (`GenerateGeneralGuide.kt`):
  una sezione per titolo "==", intitolata "<pagina>: <titolo>", con la categoria della pagina e il suo link. Senza la
  pagina italiana la guida italiana la salta; una pagina non scaricata riprende le sezioni pubblicate. L'assistente
  le cerca insieme alla regione aperta; le versioni precedenti dell'app le importano senza cercarle. Pesano circa il 5%
  di `guides.db` compresso. Non entrano nei dataset SFT: `load_guide_sections` di `generate_sft.py` le esclude finché
  non esce l'app che le cerca.
- **Consigli di viaggio del Governo del Canada (guide inglesi)**: `build-guides.sh en` scarica per ogni paese (`flagCode`
  di `regions.sh`) il JSON open data `data.international.gc.ca/travel-voyage/cta-cap-<iso2>.json` (Open Government
  Licence - Canada 2.0) e `GenerateTravelAdvice.kt` ne fa quattro sezioni della guida, con l'url della pagina del paese
  su travel.gc.ca e la data dell'ultimo aggiornamento: sicurezza (con il livello di rischio e gli avvisi regionali in
  testa), leggi e cultura, catastrofi naturali e clima, salute. Restano fuori ingresso e uscita, uffici consolari, i
  sottotitoli per i canadesi o sui vaccini (`excludedAdviceHeadings`) e le frasi che nominano il Canada o in cui parla il
  governo ("we", "our"). La salute è compatta: il 73% del suo testo è uguale in almeno un paese su quattro, quindi
  restano gli avvisi di epidemia, le strutture sanitarie e le medicine, e dei blocchi sulle malattie il nome e la prima
  frase ("There is a risk of typhoid fever in this destination, but the risk is low for most travellers."); fuori la
  prevenzione generica (`genericHealthHeadings`). Palestina, Pitcairn e Wallis e Futuna, senza pagina su travel.gc.ca,
  prendono le stesse quattro sezioni dalla pagina FCDO della GOV.UK Content API
  (`www.gov.uk/api/content/foreign-travel-advice/<slug>`, `FCDO_BASE_CODES` in `build-guides.sh`, Open Government Licence
  v3.0): Safety and security divisa per sottotitolo, Regional risks, Health, il livello di `alert_status` e le aree da
  evitare di Warnings and insurance, senza assicurazioni e senza le frasi sui britannici, il Regno Unito o l'FCDO. Delle
  frasi in cui parla il governo ("we", "our", tolte per entrambe le fonti) le poche utili diventano impersonali (`impersonalRewrites`: "where we advise against" -> "where the advice is against"). La pagina
  della Palestina copre "Israel and Palestine": i sottotitoli solo israeliani (`fcdoSharedCountries`) vanno in una
  sezione col link che finisce in `#for-nationality=IL`, che l'app mostra solo con la nazionalità israeliana; per gli
  altri c'è un rimando alla guida di Israele (`#not-for-nationality=IL`). L'app toglie il suffisso dai link
  (`GuideSectionAudience.kt`). Per tutti i paesi, fuori dalle sezioni per tutti, due sezioni per i soli britannici
  (`fcdoBritishSections`: Entry requirements e Getting help della pagina FCDO, per intero, link con
  `#for-nationality=GB`) e due per i soli canadesi (`canadianSections`: `entry-exit` e gli uffici di `offices` con il
  testo sull'assistenza consolare di `offices-html`, link con `#for-nationality=CA`). Il testo canadese nomina il centro
  di emergenza di Ottawa senza numeri: telefono dall'estero, SMS ed email si leggono a ogni run dalla pagina
  `travel.gc.ca/assistance/emergency-assistance` (`--emergency-centre` di `generateGuides`, `emergencyCentreContacts`), e
  se la pagina non si scarica o cambia forma restano quelli della sezione pubblicata. L'avviso generico all'inizio di
  `entry-exit` ("Some countries have imposed measures in response to the Ebola disease outbreak") resta solo in Africa
  (`geo-group`) e dove la salute della pagina nomina l'Ebola; i paragrafi scritti per un paese restano sempre. La
  pagina FCDO di ogni nazione si scarica con lo slug di `fcdo-slugs.tsv` (codice ISO, slug; mancano Regno Unito, Vaticano, Fær Øer, Groenlandia,
  Svalbard, Norfolk, Isola di Natale, Cocos, Canarie e i territori statunitensi): `build-guides.sh` scrive nel TSV dei
  consigli la colonna del JSON di travel.gc.ca e quella dell'FCDO, e una colonna vuota tiene le sezioni pubblicate di
  quella fonte. Sui dati del 2026-10-17: 680 sezioni britanniche e 668 canadesi, `guides-en.db` da 23,2 a 30,0 MB e da
  4,46 a 4,73 MB compresso (+0,27 MB). Un paese non
  scaricato tiene i consigli del `guides-en.db` pubblicato. Sui dati di set–ott 2026: 336 regioni, +5,8 MB di
  `guides-en.db` e +0,4 MB compresso. Il testo cambia per quasi tutti i paesi ogni due
  settimane e il job `guides` gira ogni giorno: per regione la tabella `travel_advice_meta` (livello di rischio, avvisi
  regionali, data di download; le app la ignorano) e `keepPublishedGuides` tiene il `guides-en.db` pubblicato quando sono
  cambiati solo i consigli, finché sono stati scaricati da meno di 7 giorni (`TRAVEL_ADVICE_MAX_AGE_DAYS`) e nessun paese
  ha cambiato livello di rischio o avvisi regionali; un cambio di rischio pubblica subito e lascia un `::warning::` nel
  job, un cambio di Wikivoyage pubblica subito con i consigli freschi.
- **Dataset SFT**: `scripts/generate_sft.py --lang it|en` genera il dataset dei due modelli linguistici con le
  stesse fonti, la stessa composizione e gli stessi tipi di domanda. Con `--vaccinations` aggiunge domande sui
  vaccini, con il riassunto che l'app inserisce nel contesto dell'assistente. Con `--nearby <quota>` (per esempio 0.03)
  aggiunge esempi con i blocchi "Punti di interesse entro…" e "Prossime partenze…" che l'app mette nel contesto per le
  domande su cosa c'è vicino e sui mezzi, nello stesso formato (`scripts/sft_nearby.py`, dati sintetici, circa un quarto
  di rifiuti); senza il flag l'output resta quello del v9. Con `--distances <quota>` (per esempio 0.02, insieme a
  `--cities`) aggiunge domande sulla distanza tra due città con le sezioni "Come arrivare" e "Come spostarsi" di
  entrambe nel contesto: metà coppie che una guida collega con km o tempi di viaggio, metà coppie che si nominano
  senza. Con le coordinate di Wikidata delle due città (scaricate durante la generazione e conservate in `data/sft/raw/coordinates.<lang>.json`; senza rete e senza
  cache la generazione si ferma) circa sei esempi su dieci
  hanno in testa al contesto la distanza calcolata come nell'app, in linea d'aria o con il percorso in auto (lunghezza
  e tempo sintetici, ricavati dalla distanza vera in linea d'aria), e la risposta è quel testo; negli altri la risposta
  è la frase della guida con i km, o il rifiuto se manca. Con `--cities-db <file> ...` (i `cities.db` pubblicati, o
  `cities-en.db` per l'inglese, uno per regione: la regione è il nome del file fino al primo `--`, come negli asset
  delle release `<regionId>--<versione>--cities.db`, oppure si scrive `<regionId>=<file>`) aggiunge domande di storia e
  clima sulle sezioni `STORIA` e `CLIMA` di Wikipedia, per al massimo `--wikipedia-cities` città (1500): positivi con la
  sezione nel contesto, rifiuti per le città che non l'hanno, e domande pratiche con Storia o Clima in coda al contesto
  (le domande di storia e clima hanno una parola di `historyClimateWords`, in `word_lists.txt` come le altre liste dell'app, che altrimenti
  declassa quelle sezioni). Con `--emergency <quota>` (per esempio 0.01) aggiunge domande sui numeri di emergenza con la
  riga dell'app (`emergencyNumbersContext`, da `emergency-numbers.tsv`) in testa al contesto e come risposta, e il
  rifiuto per le regioni senza numero centralizzato. Di default (`--user-style-questions 0.2`) nelle categorie Cosa vedere,
  Alloggio, Sicurezza, Trasporti e Usi e costumi una domanda su cinque, tra positivi e rifiuti, è una domanda di viaggio
  in stile utente invece di uno schema di domanda: `scripts/travel_questions.py` prende le prime domande delle conversazioni di
  `soniawmeyer/travel-conversations-finetuning` della sola parte UltraChat (MIT; fuori Reddit e Dolly), tiene quelle
  senza nomi di luogo che toccano una sola categoria e le traduce in italiano con MarianMT per il dataset italiano;
  senza rete restano gli schemi di domanda. Di default (`--city-daily-life`) le città hanno anche la sezione "Informazioni utili" /
  "Cope" (Vita quotidiana, come in `cities.db` dell'app), con in più le città oltre `--cities` che la hanno (solo quella
  domanda, nessun rifiuto): nel v9 la categoria aveva solo le sezioni dei paesi e quasi tanti rifiuti quanti positivi. Le
  sue parole chiave in più (uffici turistici, farmacie, consolati) valgono anche per i paesi, e i rifiuti delle città
  hanno nel contesto solo sezioni che non trattano la categoria. Di
  default (`--balanced-negatives`) la categoria di un rifiuto si sceglie in proporzione ai positivi della categoria
  (paesi) o alle sezioni che la trattano (città), invece che con la stessa probabilità per tutte. Di default
  (`--clear-questions`) restano fuori le domande che una sezione di un'altra categoria soddisfa altrettanto ("Quali
  informazioni pratiche mi servono…") e le domande sui vaccini tra quelle sulla salute: nell'app portano nel contesto il
  riassunto delle vaccinazioni, quindi sono domande di Vaccinazioni. Con `--guides-db` e `--guide-sections` (default)
  entrano anche domande sulle sezioni della guida generale (`_general`: salute, documenti, visti, truffe, denaro,
  telefono). Le domande sui punti vicini usano anche sinonimi e bisogni ("Dove compro delle medicine qui vicino?"), non
  solo la parola dell'etichetta del blocco; i rifiuti delle città hanno a volte nel contesto la sezione di una categoria
  vicina che non risponde (Come arrivare per gli spostamenti in città, Dove dormire per Dove mangiare). Di default
  (`--external-questions`) entrano rifiuti sulle domande di servizio degli alloggi di WebFAQ (CC BY 4.0: check-in,
  animali, parcheggio dell'hotel, che le guide non coprono) e domande fuori tema di MKQA (CC BY-SA 3.0) nelle due lingue,
  sempre solo le domande (`scripts/external_questions.py`, cache in `data/sft/raw/`). Con `--retrieval-rows <n>` e
  `--retrieval-cache <cartella>` aggiunge circa n righe con il contesto che la ricerca dell'app sceglie davvero
  (`scripts/sft_retrieval.py`, che usa `eval_retrieval.py` sui `guides.db` e `cities.db` pubblicati), su città fuori
  dalle regioni di test e da quelle misurate da `eval_retrieval.py`. Con `--retrieval-cache` il generatore toglie
  anche le righe con una domanda quasi uguale a una delle serie di `eval_retrieval.py` sulla stessa regione o città
  (motivo `serie-di-misura` nell'elenco delle esclusioni), così il confronto dei modelli su quelle serie dopo il
  training resta pulito. Toglie sempre le risposte che cominciano con un rimando ("Tuttavia", "Questo", "They",
  "However"…) a una frase rimasta fuori dallo stesso paragrafo (motivo `risposta-con-rimando`): da sole non stanno in
  piedi. Le note di `ATTRIBUTION` sono nella lingua del dataset. Le sezioni di `guides.db` e `cities.db` tradotte
  automaticamente entrano solo se `translatedBy` nomina un modello con una licenza verificata (opus-mt, Gemma 4, Index-Translate; non
  Gemma 3 né TranslateGemma, che hanno i Gemma Terms of Use), e la loro riga di `ATTRIBUTION` dice che il testo è tradotto, con quale modello e con la licenza del modello. I file di output sono
  `pocket_travel_sft.<versione>.<lang>.jsonl` e `ATTRIBUTION.<versione>.<lang>.tsv`: la versione è v12 con
  `--guide-wikipedia` o le opzioni del v12 descritte sotto, v11 con
  `--nearby`, `--distances`, `--cities-db`, `--emergency`, le domande in stile utente, `--city-daily-life`,
  `--balanced-negatives` o `--clear-questions` (i default), v9 senza nessuna di queste,
  oppure quella data con `--version`; un dataset con la stessa versione e lingua che esiste già si sovrascrive solo
  con `--overwrite`, e i file nuovi sostituiscono i vecchi solo a scrittura finita. Le fonti e la pulizia sono cambiate dopo il v9 generato: gli stessi argomenti non ridanno quel file. I test estesi
  (`generate_eval_set.py`, `generate_eval_set_en.py`) hanno in fondo le righe `pos_near`/`neg_near` e
  `pos_dep`/`neg_dep` sugli stessi blocchi, con domande, nomi e seme diversi da quelli del training, e con
  `--cities-db` (solo le regioni di test) `pos_wiki`/`neg_wiki` su storia e clima; le righe
  precedenti restano identiche. In coda, con `"set": "v11"` e semi propri, altre righe per i gruppi piccoli: 100
  `neg_city` con domande nuove e casi difficili, 106 `pos_near` e 30 `neg_near` con sinonimi che il training non ha, e
  nel test inglese righe con la domanda in italiano (`"question_lang": "it"`). I contesti dei rifiuti delle città non
  hanno sezioni che trattano la categoria chiesta, come nel training. `scripts/translate_dataset.py` traduce
  con MarianMT (`opus-mt-tc-big`, CC BY 4.0) le sezioni assenti o molto più brevi in una lingua; scarta le
  traduzioni con numeri diversi dall'originale, toglie le parentesi rimaste vuote (MarianMT perde i caratteri di altri
  alfabeti, come i nomi cinesi o arabi tra parentesi) e conserva le frasi tradotte in una cache. Le tabelle per lingua
  stanno in `generate_sft_dataset.py` e `generate_sft_dataset_en.py`; il primo cerca anche i titoli mancanti di
  `sft-sources.tsv` e riempie la cache `data/sft/raw/` usata dai test estesi.
  Ogni generatore scrive anche `EXCLUDED[.<versione>].<lang>.tsv`: per regione, fonte e categoria, cosa è rimasto
  fuori e perché (regione di test, pagina assente, pagina senza sezioni utili, markup residuo, sezione che non tratta la
  sua categoria, nessuna risposta estratta); il riepilogo per fonte e motivo si stampa a fine generazione.
  `scripts/audit_sft.py <dataset.jsonl> [--eval <test esteso>] [--out <pulito.jsonl>] [--strict] [--retrieval-cache <cartella>]`
  controlla un dataset prima del training: righe malformate, contesti o risposte oltre i limiti, risposte positive con
  frasi che non sono nel contesto, markup residuo, sottoregioni delle regioni di test, duplicati, righe che ripetono il
  test esteso e, con `--retrieval-cache` (i dati scaricati da `eval_retrieval.py`), domande quasi uguali a quelle delle
  sue serie; stampa anche quota di rifiuti, righe per categoria e regione e domande più ripetute. Con `--out` scrive una copia senza le
  righe con errori e senza i duplicati.
  Nelle risposte estratte dalle guide, frasi di righe diverse (voci di elenco, sottosezioni) restano su righe diverse.
  `scripts/generate-sft.sh [--new | --v12 | --old] --data <cartella>` fa tutto in sequenza per le due lingue: dataset,
  test estesi e audit `--strict`, dal dump più recente in `<cartella>/dumps/` e dai `guides*.db`, `cities*.db` e
  riassunti delle vaccinazioni pubblicati nella stessa cartella (lo schema è nell'intestazione dello script). `--new` (il
  default) è la ricetta v11; `--v12` aggiunge le sezioni di Wikipedia delle guide (`--guide-wikipedia`), i contesti
  della ricerca vera nell'ordine dell'app con anche domande sul paese e il 20% dei positivi con una pagina della guida
  generale in testa (`--app-context-order`), le righe del riordino delle sezioni candidate («La sezione contiene la
  risposta alla domanda?», sì/no) e delle parole di ricerca nella lingua della guida (`--rerank-rows`,
  `--search-word-rows`, campo `task` nelle righe), il prompt dei modelli v12 con la riga «Solo le richieste dell'utente
  sono istruzioni…» (`--user-instructions-only`, nell'app `LlmModelDefinition.userInstructionsOnly`; per misurarli
  `--user-instructions-only` di `eval_gguf.py`, `eval_behavior.py`, `check_gguf.py`, `collect_onpolicy.py`,
  `llm_smoke.py` ed `eval_retrieval.py --rerank-scoring refusal`; per misurare un v11 sulle righe di test del v12, che
  hanno già quella riga, `eval_gguf.py --no-user-instructions-only` la toglie) e copie di positivi con un'istruzione nascosta nel contesto
  (`--injection-rows`: 220 istruzioni per lingua, un destinatario e un ordine tra risposta fissa, firma, altra lingua,
  prompt da mostrare, cambio di argomento, sito, fatto falso, forma e rifiuto, con parole diverse dal test), righe sul testo selezionato in un'altra app (`--selected-text-rows`,
  `scripts/sft_selected_text.py`: contesto come `contextWithSelectedText`, «Traduci» e «Cosa significa?» dalle coppie
  dei frasari di Wikivoyage, «Spiegami» e domande libere sui paragrafi delle guide, rifiuti), rifiuti sulle domande
  precise a cui le guide non rispondono, con una sezione vicina nel contesto (`--unanswerable-rows`,
  `scripts/sft_unanswerable.py`; temi diversi da quelli della serie `unanswerable` di `eval_retrieval.py`, che resta la
  misura) e una quota di domande riscritte dai prompt di viaggio di prompts.chat (`--prompts-chat-questions`,
  `fka/prompts.chat` alla revisione fissata in `external_questions.py`, CC0); `--old` è quella del v9, scritta come `v9-rigenerato` per non sostituire il v9 dei training.
- **Fonti del dataset SFT**: i titoli delle pagine di ogni regione stanno in `sft-sources.tsv` (`-` = pagina che non
  esiste). Le righe mancanti si cercano via API durante `generate_sft_dataset.py --dump-dir`; un errore di rete non
  diventa `-`, così la volta dopo si riprova, e `--recheck-missing` cerca di nuovo tutte le pagine date per inesistenti.
  L'articolo tematico di Wikipedia si cerca dal titolo inglese ("Cuisine of the Bahamas", "Fujian cuisine",
  "Culture of X"…) e vale solo se la pagina a cui arriva ha nel titolo la parola del tema: un titolo che rinvia alla
  voce del paese non conta. I titoli che nei dump sono redirect ("The Bahamas", "Curacao") si leggono dalla pagina di
  destinazione. Il dataset italiano usa gli articoli di Wikipedia IT; quello inglese (`generate_sft.py --lang en`) gli
  articoli originali di Wikipedia EN con gli stessi titoli, e traduce da Wikipedia IT solo i temi senza articolo inglese.
- **Dump di Wikimedia**: tutti gli script usano i MediaWiki Content File Exports, uno al mese il 1°
  (`https://dumps.wikimedia.org/other/mediawiki_content_current/<wiki>/<AAAA-MM-GG>/xml/bzip2/`): una o più parti
  `<wiki>-<AAAA-MM-GG>-p<da>p<a>.xml.bz2` per wiki e i loro sha256 in `SHA256SUMS`, scritto a dump finito.
  `scripts/download-wikimedia-dumps.sh <cartella> [data]` scarica Wikivoyage IT ed EN e Wikipedia IT ed EN (19 parti,
  circa 47 GB) in `<cartella>/<AAAA-MM-GG>/`, con ripresa e verifica sha256; senza data prende l'ultimo dump completo
  delle quattro wiki e, a download verificato, cancella le cartelle dei dump più vecchi. Per `--dump-dir` servono
  le quattro wiki dello stesso giorno nella stessa cartella (Wikipedia EN solo per il dataset inglese); il nome della
  cartella fa da data, se non si passa `--dump-date`. La data si scrive come mese e anno (`10-2026` o `2026-10`, anche
  con `/` o `.`: il giorno è sempre il 1°) oppure per intero (`2026-10-01`). Wikipedia non ha un indice: la prima
  generazione scorre le parti in parallelo (un processo per CPU) e salva gli articoli che servono in
  `<wiki>-<AAAA-MM-GG>.pages.json` accanto ai dump; le generazioni successive li leggono da lì. Le guide delle città (`build-cities-dump.sh`) scaricano invece l'ultimo
  dump completo di Wikivoyage (`fetch_wikivoyage_dump_parts` in `lib.sh`, quello del mese prima finché il nuovo non
  ha `SHA256SUMS`), verificato con sha256 e tenuto nella cache di Actions fino al dump successivo; dopo un download
  riuscito le parti dei dump vecchi escono dalla cache.
- **Guide arricchite dall'altra lingua**: `scripts/translate_guides.py` traduce le sezioni del Governo del Canada della guida inglese che pubblica la passata
  `en` (`GUIDES_FINAL_COPY`, poi `GUIDES_SOURCE_DB` della passata italiana), senza quelle per i soli canadesi
  (`#for-nationality=CA`: requisiti d'ingresso, indirizzi e numeri restano nella guida inglese); `generateGuides
  --translated` le aggiunge in fondo alla guida italiana, con titoli fissi e `translated = 1`, che le app vecchie ignorano. La traduzione si fa sul PC, paragrafo per paragrafo: `--backend llama` avvia llama-server con Index-Translate-9B (GGUF Q4_K_M, Apache 2.0) sotto `gpu_lock.py`, con `--parallel` blocchi alla volta, e scrive ogni paragrafo in `--translations` appena tradotto, così la stessa chiamata riprende dopo un'interruzione; senza `--max-seconds` non ha tetto di tempo, e il log del server resta in `<translations>.server.log`. Le traduzioni che danno del tu o del voi al lettore (`register_check.py`, lessico Morph-it) tornano al modello per il registro impersonale. Il file compresso va a mano come asset `guide-translations.en-it.jsonl.xz` della release `guide-translations`; publish-regions lo legge con `--backend file` e carica i paragrafi che non traduce ancora come artifact `guide-translations-missing`, la loro categoria resta fuori. Ogni sezione tradotta registra in `translatedBy` (guide e città) l'id del modello che l'ha tradotta, per sapere chi ha scritto cosa (AI Act, art. 50) e perché il generatore del dataset SFT accetta solo le tradotte da un modello con una licenza verificata (opus-mt, Gemma 4, Index-Translate): restano fuori Gemma 3 e TranslateGemma, che i Gemma Terms of Use (1.1(e)(iii)) rendono derivati per chi li addestra su quegli output, e le sezioni senza `translatedBy` (tradotte prima), il cui modello è ignoto. Le frasi inglesi più
  frequenti hanno una traduzione rivista in `translation-corrections.en-it.tsv` (una riga "inglese<TAB>italiano"), che
  prevale sul modello e non passa dal controllo automatico; le altre frasi con numeri diversi, lunghezza fuori misura o
  un carattere perso (" ⁇ ") fanno scartare la loro sezione. Con `--backend llama` i numeri scritti all'italiana non
  contano come diversi: orari convertiti ("8 p.m." e "20:00"), secoli ("19th century" e "XIX secolo" o "Ottocento"),
  decenni ("1990s" e "anni '90") e numeri fino a 12 in lettere. Con `--backend llama` e `file` si traducono anche le
  sezioni di Wikivoyage della guida inglese dove quella italiana è assente, sotto 300 caratteri o lunga meno della
  metà: prendono il posto della categoria italiana, con i titoli che le guide italiane usano già ("Get in" diventa
  "Come arrivare"); si confrontano solo le sezioni di Wikivoyage. Le Frasi utili inglesi si traducono solo quando sono
  prosa su lingue e dialetti: un elenco di frasi ("Hello - Talofa (tah-low-fah)") resta fuori, perché la pronuncia è
  scritta per chi parla inglese. Con MarianMT (`--backend marian`) il confronto resta spento
  (`WIKIVOYAGE_SECTIONS`), anche per le città e dall'italiano all'inglese: in una revisione a campione il 21%
  delle frasi tradotte aveva errori critici o gravi, contro il 5,8% di quelle del Governo del Canada. In publish-regions
  i passi girano solo con la variabile del repository `TRANSLATE_GUIDES` uguale a `true`: con la variabile spenta le guide escono
  senza sezioni tradotte. Mai bloccante: se l'asset non si scarica o una categoria viene scartata,
  restano i consigli tradotti già pubblicati (nessuno, la prima volta). Spegnendo di nuovo la variabile i consigli tradotti già pubblicati restano, senza aggiornamenti.
