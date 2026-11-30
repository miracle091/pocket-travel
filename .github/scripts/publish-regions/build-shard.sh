#!/usr/bin/env bash
# Job "build" di publish-regions.yml: genera i pacchetti delle regioni di uno shard (build-region.sh, build-cities.sh),
# li carica sulle release "region-data-rNN" / "region-data-car-rNN" e lascia in $RUNNER_TEMP/fragments i frammenti di
# catalogo, i tempi per regione (timings-<shard>.tsv), le regioni fallite (failed-<shard>.txt) e quelle rimandate per
# il budget (deferred-<shard>.txt): ogni riga si aggiunge ai file appena succede, quindi resta anche se lo script esce
# a meta'. Scrive has_fragments=true|false in $GITHUB_OUTPUT, anche in uscita anticipata (trap EXIT).
# Ambiente: SHARD, SELECTED e EXTRA (output del job "plan" per lo shard), JOB_START, TIME_BUDGET_MINUTES,
# REGION_TIMEOUT_MINUTES (tetto di build-region.sh e di ogni build-cities.sh), HEAVY_REGIONS e
# HEAVY_REGION_TIMEOUT_MINUTES (regioni che superano spesso il tetto e il loro tetto di build-region.sh),
# TRANSLATE_TOTAL_MINUTES, PAGES_BASE_URL, GITHUB_REPOSITORY, GITHUB_RUN_NUMBER,
# GITHUB_RUN_ATTEMPT, GH_TOKEN; per gli script della pipeline POI_MAX_AGE_DAYS, WIKIVOYAGE_DUMP_CACHE,
# CITY_FACTS_CACHE, RD5_RANGE_CACHE, GEOFABRIK_CACHE, TRANSLATE_MAX_SECONDS. GH_TOKEN serve solo agli upload: gli script
# della pipeline, che elaborano dati di terzi e non chiamano gh, girano senza (env -u GH_TOKEN).
set -euo pipefail
source .github/scripts/env.sh
# Fuori dal workflow, gli stessi valori; le regioni da costruire sono SELECTED (regionId separati da virgola).
: "${SHARD:=0}" "${SELECTED:=}" "${EXTRA:=}" "${JOB_START:=$(date +%s)}" "${TIME_BUDGET_MINUTES:=270}" "${REGION_TIMEOUT_MINUTES:=45}"
: "${HEAVY_REGIONS:=germania canada-nunavut regno-unito russia-siberia}" "${HEAVY_REGION_TIMEOUT_MINUTES:=70}"
: "${TRANSLATE_TOTAL_MINUTES:=40}" "${POI_MAX_AGE_DAYS:=6}"
export POI_MAX_AGE_DAYS
source tools/data-pipeline/scripts/regions.sh
# shellcheck source=tools/data-pipeline/scripts/lib.sh
source tools/data-pipeline/scripts/lib.sh
# Tetto comune di traduzione delle citta' per l'intero shard (translate_overlay in lib.sh).
TRANSLATE_DEADLINE=$(( $(date +%s) + TRANSLATE_TOTAL_MINUTES * 60 ))
export TRANSLATE_DEADLINE

# Il job "build" non parte per gli shard vuoti (la matrice li esclude): questo ramo serve alle prove in locale.
if [ -z "$SELECTED" ] && [ -z "$EXTRA" ]; then
  echo "-- shard $SHARD vuoto, nulla da fare"
  echo "has_fragments=false" >> "$GITHUB_OUTPUT"
  exit 0
fi

OUTPUT_ROOT="$RUNNER_TEMP/regions-out"
# Pages ospita solo manifest.json + index.html + bandiere (pochi KB, mai vicino al
# limite di 1GB). poi.db e i .rd5 (il grosso dei dati) vivono invece sugli asset
# della release "region-data": a differenza di Pages, che sostituisce l'intero sito ad
# ogni deploy, gli asset di una release non spariscono mai da soli - vedi il commento in
# testa a assemble-site.sh per il problema che questo risolve (sito cumulativo sopra
# 1GB con 254 regioni).
RELEASE_BASE_URL_PREFIX="https://github.com/$GITHUB_REPOSITORY/releases/download"
PUBLISHED_MANIFEST_URL="$PAGES_BASE_URL/manifest.json"
# Data + numero e tentativo della run (YYYY.MM.DD.<run>.<tentativo>): con la sola data una
# seconda run nello stesso giorno ricaricherebbe con --clobber asset con lo stesso nome (e byte
# diversi) gia' referenziati dal `manifest.json` online. Gli script leggono la data dai nomi degli
# asset ignorando il suffisso (vedi POI_DATE in build-region.sh).
VERSION="$(date -u +%Y.%m.%d).$GITHUB_RUN_NUMBER.$GITHUB_RUN_ATTEMPT"
mkdir -p "$OUTPUT_ROOT" "$RUNNER_TEMP/fragments"
# has_fragments anche se lo script esce a meta' (errore sotto "set -e", per esempio disco pieno): con un file in
# fragments/ (frammenti, tempi, regioni rimandate o fallite) l'artifact dello shard va caricato. Lo stato d'uscita non cambia.
write_has_fragments() {
  set +e
  if [ -n "$(find "$RUNNER_TEMP/fragments" -maxdepth 1 -type f -print -quit 2> /dev/null)" ]; then
    echo "has_fragments=true" >> "$GITHUB_OUTPUT"
  else
    echo "has_fragments=false" >> "$GITHUB_OUTPUT"
  fi
  return 0
}
trap write_has_fragments EXIT

# `manifest.json` pubblicato scaricato per shard e passato come file locale a
# build-region.sh e build-cities.sh (fetch_published_manifest in lib.sh),
# invece di due download per regione. Stessa semantica degli script: non scaricabile =
# errore, 404 = prima pubblicazione (si lascia l'URL, gli script vedono lo stesso 404).
PUBLISHED_MANIFEST_FILE="$RUNNER_TEMP/published-manifest.json"
PUBLISHED_MANIFEST_HTTP="$(fetch_published_manifest "$PUBLISHED_MANIFEST_URL" "$PUBLISHED_MANIFEST_FILE")"
if [ "$PUBLISHED_MANIFEST_HTTP" = "200" ]; then
  PUBLISHED_MANIFEST_URL="$PUBLISHED_MANIFEST_FILE"
elif [ "$PUBLISHED_MANIFEST_HTTP" != "404" ]; then
  echo "ERRORE: manifest.json pubblicato non scaricabile da $PUBLISHED_MANIFEST_URL (HTTP ${PUBLISHED_MANIFEST_HTTP:-000})" >&2
  exit 1
fi
# Il catalogo si riscarica prima di ogni regione (nello stesso file): le regioni durano ore e, se nel frattempo un'altra
# run pubblica una versione piu' nuova di una regione e la pulizia toglie gli asset vecchi, un frammento invariato o
# incrementale ricopierebbe URL che non esistono piu'. Costo: circa 3,7 MB (0,6 MB compressi) e meno di un secondo per
# regione, qualche decina di regioni per shard. Come all'avvio: 200 sostituisce la copia, 404 torna alla prima
# pubblicazione; ogni altro esito (rete, firma) tiene la copia di prima con un avviso. Il file si sostituisce con mv,
# mai a meta' (la copia si scarica a parte).
refresh_published_manifest() {
  local fresh="$PUBLISHED_MANIFEST_FILE.new" http
  http="$(fetch_published_manifest "$PAGES_BASE_URL/manifest.json" "$fresh")" || http=""
  case "$http" in
    200)
      mv "$fresh" "$PUBLISHED_MANIFEST_FILE"
      PUBLISHED_MANIFEST_URL="$PUBLISHED_MANIFEST_FILE"
      PUBLISHED_MANIFEST_HTTP=200
      ;;
    404)
      rm -f "$fresh"
      PUBLISHED_MANIFEST_URL="$PAGES_BASE_URL/manifest.json"
      PUBLISHED_MANIFEST_HTTP=404
      ;;
    *)
      rm -f "$fresh"
      echo "::warning::manifest.json pubblicato non riscaricato (HTTP ${http:-000}): tengo la copia di prima"
      ;;
  esac
}

# Risolta una volta per l'intero shard (non da ogni build-region.sh, vedi lib.sh): stessa
# build Protomaps per tutte le regioni di questa run, evita fino a 4 richieste HEAD
# identiche ripetute per ogni singola regione dello shard.
PROTOMAPS_DATE_OVERRIDE="$(resolve_protomaps_date)"
export PROTOMAPS_DATE_OVERRIDE
echo "-- build Protomaps: ${PROTOMAPS_DATE_OVERRIDE}.pmtiles"

# Una regione che fallisce (es. query Overpass troppo pesante per un bbox enorme) non
# deve far perdere il lavoro gia' fatto per le regioni precedenti nello stesso shard: con
# "set -e" un fallimento non protetto da if/else interromperebbe subito lo script, e le
# regioni gia' completate non verrebbero pubblicate. L'if/else qui sotto e' una delle eccezioni
# riconosciute da "set -e" (il comando testato in una condizione if non fa terminare lo
# script), quindi si continua con le regioni successive.
FAILED_REGIONS=()
# Motivo di ogni regione fallita (stesso ordine di FAILED_REGIONS), per il riepilogo e per il
# nuovo tentativo nella continuazione (failed-<shard>.txt).
FAILED_REASONS=()
# Una regione fallita si segna subito anche in failed-<shard>.txt (una riga regionId<TAB>motivo): la leggono con
# sort -u continue-deferred.sh, e un'uscita anticipata non la perde. Uso: record_failed <regionId> <motivo>.
record_failed() {
  FAILED_REGIONS+=("$1")
  FAILED_REASONS+=("$2")
  printf '%s\t%s\n' "$1" "$2" >> "$RUNNER_TEMP/fragments/failed-$SHARD.txt"
}
# Regione fallita dopo la build (file mancanti o copie non riuscite): la segna e libera il disco; chi chiama prosegue con
# `continue`. Senza, un errore non protetto sotto "set -e" fermerebbe lo script e le regioni successive non finirebbero
# ne' in failed- ne' in deferred-, quindi la continuazione non le rilancerebbe. Uso: fail_region <regionId> <motivo>.
fail_region() {
  echo "::warning::$1: $2, salto e continuo con le prossime"
  record_failed "$1" "$2"
  rm -rf "${OUTPUT_ROOT:?}/$1"
  echo "::endgroup::"
}
# Estratti Geofabrik usati per i POI pubblicati e non piu' scelti (build-region.sh, righe regionId<TAB>estratti): nel
# riepilogo oltre che come ::warning::, perche' GitHub mostra solo i primi avvisi di ogni passo.
export LOST_EXTRACTS_FILE="$RUNNER_TEMP/lost-extracts.tsv"
: > "$LOST_EXTRACTS_FILE"
IFS=',' read -ra SHARD_REGIONS <<< "$SELECTED"
# Coda della quota adattiva ("id:secondi stimati", vedi il job plan): dopo le regioni del giorno,
# ognuna solo se la sua stima ci sta ancora nel budget; quelle che non ci stanno non si rimandano.
declare -A EXTRA_ESTIMATE=()
EXTRA_REGIONS=()
if [ -n "${EXTRA:-}" ]; then
  IFS=',' read -ra EXTRA_ITEMS <<< "$EXTRA"
  for item in "${EXTRA_ITEMS[@]}"; do
    EXTRA_REGIONS+=("${item%%:*}")
    EXTRA_ESTIMATE[${item%%:*}]="${item##*:}"
  done
fi
EXTRA_DONE=()
EXTRA_SKIPPED=0
declare -A SPEC_BY_ID=()
for spec in "${ALL_REGIONS[@]}"; do SPEC_BY_ID[${spec%%|*}]="$spec"; done
# Budget dall'inizio del job (JOB_START), dump delle citta' compreso. SECONDS conta dall'inizio di
# questo script: il tempo gia' passato prima si toglie dal budget. Almeno una regione parte sempre,
# cosi' ogni continuazione fa qualche progresso.
if ! [[ "$TIME_BUDGET_MINUTES" =~ ^[0-9]+$ ]]; then
  echo "time_budget_minutes non valido: '$TIME_BUDGET_MINUTES' (minuti, intero)" >&2
  exit 1
fi
BUDGET_SECONDS=$((TIME_BUDGET_MINUTES * 60 - ($(date +%s) - JOB_START)))
DEFERRED_REGIONS=()
startedRegions=0

# Citta' delle regioni: un solo passaggio sui dump di Wikivoyage IT ed EN per l'intero shard (build-cities-dump.sh,
# di solito ~6 minuti con le richieste a Wikidata e Wikipedia), in sottofondo mentre parte la prima regione: il primo
# build-cities.sh lo aspetta (wait_cities_dump). Mai fatale: se fallisce le regioni di questa run restano senza citta'
# nuove (build-cities.sh tiene la voce gia' pubblicata; se fallisce o va in timeout lo fa restore_published_entry).
CITIES_REGIONS_TSV="$RUNNER_TEMP/cities-regions.tsv"
: > "$CITIES_REGIONS_TSV"
for spec in "${ALL_REGIONS[@]}"; do
  IFS='|' read -r regionId _displayName _minLon _minLat _maxLon _maxLat wikiTitle _flag _groupName _groupLabel _continent <<< "$spec"
  for r in "${SHARD_REGIONS[@]}" "${EXTRA_REGIONS[@]}"; do
    [ "$r" = "$regionId" ] || continue
    printf '%s\t%s\n' "$regionId" "$wikiTitle" >> "$CITIES_REGIONS_TSV"
    break
  done
done
CITIES_JSONL_DIR="$RUNNER_TEMP/cities-jsonl"
CITIES_DUMP_LOG="$RUNNER_TEMP/cities-dump.log"
mkdir -p "$CITIES_JSONL_DIR"
(
  env -u GH_TOKEN tools/data-pipeline/scripts/build-cities-dump.sh "$CITIES_REGIONS_TSV" "$CITIES_JSONL_DIR" \
    || echo "::warning::dump citta' non generato per questo shard, regioni senza citta' nuove"
  # Citta' in inglese (voce "citiesEn"): dump di Wikivoyage EN, stessa cartella (file .cities-en.jsonl).
  env -u GH_TOKEN tools/data-pipeline/scripts/build-cities-dump.sh "$CITIES_REGIONS_TSV" "$CITIES_JSONL_DIR" en \
    || echo "::warning::dump citta' EN non generato per questo shard, regioni senza citta' inglesi nuove"
) > "$CITIES_DUMP_LOG" 2>&1 &
CITIES_DUMP_PID=$!
# Dopo un build-cities.sh fallito o interrotto dal timeout il frammento di una regione ricostruita da zero non ha la
# voce <chiave> ("cities" o "citiesEn"; build-region.sh non la scrive) e MergeManifests, che sostituisce la regione
# intera, la toglierebbe dal catalogo: la rimette presa dal `manifest.json` pubblicato, se c'e' e se il frammento non
# l'ha gia'. Uso: restore_published_entry <regionId> <outputDir> <chiave>.
restore_published_entry() {
  [ "$PUBLISHED_MANIFEST_HTTP" = "200" ] || return 0
  local fragment="$2/manifest-fragment.json" entry
  [ -f "$fragment" ] || return 0
  if jq -e --arg k "$3" '[(.regions // [])[] | has($k)] | all' "$fragment" > /dev/null; then return 0; fi
  entry="$(jq -c --arg id "$1" --arg k "$3" '[(.regions // [])[] | select(.regionId == $id) | .[$k] // empty][0] // empty' "$PUBLISHED_MANIFEST_FILE")" || return 0
  [ -n "$entry" ] || return 0
  jq -c --argjson entry "$entry" --arg k "$3" '.regions |= map(.[$k] = $entry)' "$fragment" > "$fragment.tmp"     && mv "$fragment.tmp" "$fragment"     && echo "-- $1: citta' non generate, tengo la voce $3 pubblicata"
  return 0
}
# Aspetta il dump delle citta' (solo la prima volta) e ne mostra il log.
wait_cities_dump() {
  [ -n "$CITIES_DUMP_PID" ] || return 0
  local start=$SECONDS
  wait "$CITIES_DUMP_PID" || true
  CITIES_DUMP_PID=""
  echo "-- dump delle citta' dello shard (in sottofondo, atteso $((SECONDS - start)) s):"
  cat "$CITIES_DUMP_LOG"
}

# Prima le regioni del giorno (nell'ordine di regions.sh), poi la coda della quota adattiva.
ORDERED_REGIONS=()
for spec in "${ALL_REGIONS[@]}"; do
  id="${spec%%|*}"
  for r in "${SHARD_REGIONS[@]}"; do [ "$r" = "$id" ] && ORDERED_REGIONS+=("$id") && break; done
done
ORDERED_REGIONS+=("${EXTRA_REGIONS[@]}")
for regionId in "${ORDERED_REGIONS[@]}"; do
  spec="${SPEC_BY_ID[$regionId]:-}"
  [ -n "$spec" ] || continue
  IFS='|' read -r regionId displayName minLon minLat maxLon maxLat _wikiTitle _flag _groupName _groupLabel _continent <<< "$spec"
  if [ -n "${EXTRA_ESTIMATE[$regionId]:-}" ]; then
    if [ $((SECONDS + EXTRA_ESTIMATE[$regionId])) -gt "$BUDGET_SECONDS" ]; then
      EXTRA_SKIPPED=$((EXTRA_SKIPPED + 1))
      continue
    fi
    EXTRA_DONE+=("$regionId")
  elif [ "$startedRegions" -gt 0 ] && [ "$SECONDS" -ge "$BUDGET_SECONDS" ]; then
    DEFERRED_REGIONS+=("$regionId")
    echo "$regionId" >> "$RUNNER_TEMP/fragments/deferred-$SHARD.txt"
    continue
  fi
  startedRegions=$((startedRegions + 1))
  # Tetto di build-region.sh: piu' alto per le regioni pesanti (HEAVY_REGIONS); build-cities.sh resta a REGION_TIMEOUT_MINUTES.
  regionTimeout="$REGION_TIMEOUT_MINUTES"
  case " $HEAVY_REGIONS " in *" $regionId "*) regionTimeout="$HEAVY_REGION_TIMEOUT_MINUTES" ;; esac
  # La prima regione usa la copia scaricata all'avvio.
  [ "$startedRegions" -le 1 ] || refresh_published_manifest

  releaseTag="$(region_release_tag "$regionId")"
  RELEASE_BASE_URL="$RELEASE_BASE_URL_PREFIX/$releaseTag"
  echo "::group::$regionId"
  regionStart=$SECONDS
  regionOut="$OUTPUT_ROOT/$regionId"
  # timeout segnala l'intero gruppo di processi (anche java, python e curl lanciati dallo script).
  if timeout --kill-after=2m "${regionTimeout}m" \
    env -u GH_TOKEN tools/data-pipeline/scripts/build-region.sh "$regionId" "$displayName" "$VERSION" \
    "$minLon" "$minLat" "$maxLon" "$maxLat" "$RELEASE_BASE_URL" "$regionOut" \
    "$PUBLISHED_MANIFEST_URL"; then
    # L'attesa del dump non conta nel tempo della regione (region-timings.tsv pesa gli shard delle prossime run).
    waitStart=$SECONDS
    wait_cities_dump
    regionStart=$((regionStart + SECONDS - waitStart))
    # Citta' (facoltative, mai fatali): aggiunge la voce "cities" al frammento e, se il
    # dump e' stato estratto per questa regione (vedi CITIES_JSONL_DIR sopra) e produce
    # sezioni, lascia cities.db.xz da caricare.
    timeout --kill-after=2m "${REGION_TIMEOUT_MINUTES}m" \
      env -u GH_TOKEN tools/data-pipeline/scripts/build-cities.sh "$regionId" "$VERSION" \
      "$RELEASE_BASE_URL" "$regionOut" "$CITIES_JSONL_DIR" \
      "$PUBLISHED_MANIFEST_URL" || { echo "::warning::citta' di $regionId non generate"; restore_published_entry "$regionId" "$regionOut" cities; }
    timeout --kill-after=2m "${REGION_TIMEOUT_MINUTES}m" \
      env -u GH_TOKEN tools/data-pipeline/scripts/build-cities.sh "$regionId" "$VERSION" \
      "$RELEASE_BASE_URL" "$regionOut" "$CITIES_JSONL_DIR" \
      "$PUBLISHED_MANIFEST_URL" en || { echo "::warning::citta' EN di $regionId non generate"; restore_published_entry "$regionId" "$regionOut" citiesEn; }
    if [ ! -f "$regionOut/manifest-fragment.json" ]; then
      fail_region "$regionId" "frammento di catalogo non prodotto"
      continue
    fi
    if [ -f "$regionOut/.skipped" ]; then
      # Controllo di necessita' in build-region.sh: tile .rd5 attese invariate rispetto
      # al `manifest.json` gia' pubblicato, il frammento e' quello di sempre, niente da
      # ricaricare sulla release (vedi build-region.sh, sezione "2bis").
      echo "-- $regionId invariata: riuso il frammento pubblicato, nessun asset da ricaricare"
    else
      # poi.db.xz, poi-extra.db.xz + segmenti .rd5 (zero o piu' a seconda di quante tile intersecano il
      # bbox) caricati come asset della release, rinominati con un prefisso
      # regionId--version-- per essere univoci nell'intera release (che accumula tutte
      # le regioni). --clobber: un nuovo tentativo di upload qui sotto deve poter
      # sovrascrivere l'asset caricato a meta' dal tentativo fallito (VERSION e' unica per
      # run e tentativo, quindi non tocca mai asset di altre run).
      # In modalita' incrementale (.incremental, vedi build-region.sh sezione 2bis) si
      # caricano solo le tile cambiate, piu' poi.db.xz/poi-extra.db.xz se erano scaduti e sono cambiati,
      # e cities.db.xz se build-cities.sh ne ha prodotto uno nuovo.
      uploads=()
      copyFailed=false
      # I POI, la mappa d'insieme e le citta' si caricano solo compressi (vedi xz_entry
      # in lib.sh, build_preview in build-region.sh).
      for xz in poi.db.xz poi-extra.db.xz preview.pmtiles.xz cities.db.xz cities-en.db.xz; do
        [ -f "$regionOut/$xz" ] || continue
        xzAsset="$regionOut/${regionId}--${VERSION}--$xz"
        cp "$regionOut/$xz" "$xzAsset" || copyFailed=true
        uploads+=("$xzAsset")
      done
      for rd5 in "$regionOut"/*.rd5; do
        [ -e "$rd5" ] || continue
        rd5Asset="$regionOut/${regionId}--${VERSION}--$(basename "$rd5")"
        cp "$rd5" "$rd5Asset" || copyFailed=true
        uploads+=("$rd5Asset")
      done
      # Variante "solo auto" (build-region.sh, cartella car/): sulla release region-data-car-rNN.
      carUploads=()
      for rd5 in "$regionOut"/car/*.rd5; do
        [ -e "$rd5" ] || continue
        carAsset="$regionOut/car/${regionId}--${VERSION}--car-$(basename "$rd5")"
        cp "$rd5" "$carAsset" || copyFailed=true
        carUploads+=("$carAsset")
      done
      if [ "$copyFailed" = true ]; then
        fail_region "$regionId" "copia degli asset fallita"
        continue
      fi
      # Fino a 3 tentativi: l'API a volte risponde "release not found" su una release che
      # esiste (tanzania, run del 2026-09-24). --clobber rende sicuro il ricaricamento.
      # Nessun file (es. la regione ha perso solo i POI extra): cambia solo il manifest.
      uploadOk=true
      [ "${#uploads[@]}" -eq 0 ] || uploadOk=false
      for attempt in 1 2 3; do
        [ "${#uploads[@]}" -gt 0 ] || break
        if gh release upload "$releaseTag" "${uploads[@]}" --repo "$GITHUB_REPOSITORY" --clobber; then
          uploadOk=true
          break
        fi
        if [ "$attempt" -lt 3 ]; then
          echo "-- upload di $regionId fallito (tentativo $attempt/3), riprovo tra $((attempt * 30))s"
          sleep $((attempt * 30))
        fi
      done
      carReleaseTag="${releaseTag/region-data-r/region-data-car-r}"
      for attempt in 1 2 3; do
        [ "$uploadOk" = true ] && [ "${#carUploads[@]}" -gt 0 ] || break
        if gh release upload "$carReleaseTag" "${carUploads[@]}" --repo "$GITHUB_REPOSITORY" --clobber; then
          break
        fi
        if [ "$attempt" -lt 3 ]; then
          echo "-- upload della rete stradale solo auto di $regionId fallito (tentativo $attempt/3), riprovo tra $((attempt * 30))s"
          sleep $((attempt * 30))
        else
          uploadOk=false
        fi
      done
      if [ "$uploadOk" != true ]; then
        echo "::warning::upload asset di $regionId fallito, salto e continuo con le prossime"
        record_failed "$regionId" "upload degli asset fallito"
        rm -rf "$regionOut"
        echo "::endgroup::"
        continue
      fi
    fi
    # Nome unico per regione: piu' regioni condividerebbero altrimenti lo stesso nome di
    # file "manifest-fragment.json" una volta appiattite nella stessa cartella artifact.
    # Copia durevole subito, oltre all'artifact di fine passo: se il job muore dopo (annullato,
    # runner perso) il job "publish" di una run successiva la recupera (selectFragments).
    # Il caricamento non e' fatale: senza, resta il percorso normale dell'artifact.
    if ! cp "$regionOut/manifest-fragment.json" "$regionOut/${VERSION}--${regionId}.json" \
      || ! cp "$regionOut/manifest-fragment.json" "$RUNNER_TEMP/fragments/${regionId}.json"; then
      rm -f "$RUNNER_TEMP/fragments/${regionId}.json"
      fail_region "$regionId" "copia del frammento fallita"
      continue
    fi
    gh release upload region-fragments "$regionOut/${VERSION}--${regionId}.json" --repo "$GITHUB_REPOSITORY" --clobber \
      || echo "::warning::frammento di $regionId non salvato su region-fragments (resta l'artifact di fine passo)"
    # Durata della regione, per bilanciare gli shard delle prossime run (region-timings.tsv).
    # Solo le build complete: non le regioni saltate perche' invariate ne' gli aggiornamenti
    # incrementali, che abbasserebbero la misura (una settimana dopo la regione puo' dover
    # ripartire da zero).
    if [ ! -f "$regionOut/.skipped" ] && [ ! -f "$regionOut/.incremental" ]; then
      printf '%s\t%d\n' "$regionId" "$((SECONDS - regionStart))" >> "$RUNNER_TEMP/fragments/timings-$SHARD.tsv"
    fi
    # File della regione gia' caricati: via dal disco (una copia rinominata per asset li
    # raddoppierebbe), cosi' resta posto per le cache di Geofabrik e dei .rd5 dello shard.
    rm -rf "$regionOut"
  else
    rc=$?
    if [ "$rc" -eq 124 ] || [ "$rc" -eq 137 ]; then
      echo "::warning::regione $regionId oltre ${regionTimeout} min, interrotta: salto e continuo con le prossime"
      reason="oltre ${regionTimeout} min"
      # Almeno il tetto per regione: senza, region-timings.tsv terrebbe il tempo di una run piu' veloce e il piano dopo
      # metterebbe la regione lenta con altre regioni lente nello stesso shard.
      elapsed=$((SECONDS - regionStart))
      timeoutSeconds=$((regionTimeout * 60))
      printf '%s\t%d\n' "$regionId" "$((elapsed > timeoutSeconds ? elapsed : timeoutSeconds))" >> "$RUNNER_TEMP/fragments/timings-$SHARD.tsv"
    else
      echo "::warning::regione $regionId fallita, salto e continuo con le prossime"
      reason="build-region.sh uscito con $rc"
    fi
    record_failed "$regionId" "$reason"
    rm -rf "$regionOut"
  fi
  echo "::endgroup::"
done

wait_cities_dump
# Regioni fallite (failed-<shard>.txt, con il motivo) e rimandate (deferred-<shard>.txt) sono gia' nei file: la prima
# continuazione le rilancia (job "after-deploy").
if [ "${#EXTRA_REGIONS[@]}" -gt 0 ]; then
  echo "-- quota adattiva: ${#EXTRA_DONE[@]} regioni in piu' avviate (${EXTRA_DONE[*]:-nessuna}), $EXTRA_SKIPPED non entrate nel budget"
fi
if [ "${#DEFERRED_REGIONS[@]}" -gt 0 ]; then
  echo "::warning::budget di ${TIME_BUDGET_MINUTES} min superato: ${#DEFERRED_REGIONS[@]} regioni rimandate alla continuazione: ${DEFERRED_REGIONS[*]}"
fi

# Riepilogo nella pagina del job, per non dover cercare i problemi nel log.
{
  echo "### Shard $SHARD"
  if [ "${#FAILED_REGIONS[@]}" -gt 0 ]; then
    echo "Regioni fallite (non pubblicate, riprovate una volta dalla continuazione):"
    for i in "${!FAILED_REGIONS[@]}"; do echo "- ${FAILED_REGIONS[$i]}: ${FAILED_REASONS[$i]}"; done
    echo
  elif [ "${#DEFERRED_REGIONS[@]}" -eq 0 ] && [ ! -s "$LOST_EXTRACTS_FILE" ]; then
    echo "Nessun problema."
  fi
  if [ -s "$LOST_EXTRACTS_FILE" ]; then
    echo "Estratti Geofabrik usati per i POI pubblicati e non più scelti (controllare se altri estratti coprono la stessa zona):"
    while IFS=$'\t' read -r id lost; do echo "- $id: $lost"; done < "$LOST_EXTRACTS_FILE"
    echo
  fi
  if [ "${#DEFERRED_REGIONS[@]}" -gt 0 ]; then
    echo "Regioni rimandate (budget di ${TIME_BUDGET_MINUTES} min superato, rilanciate dalla continuazione): ${DEFERRED_REGIONS[*]}"
  fi
} >> "$GITHUB_STEP_SUMMARY"

fragmentCount="$(find "$RUNNER_TEMP/fragments" -maxdepth 1 -name '*.json' | wc -l)"
if [ "$fragmentCount" -eq 0 ]; then
  # Con regioni rimandate o fallite l'artifact serve comunque, per la continuazione (has_fragments: trap EXIT).
  if [ "${#FAILED_REGIONS[@]}" -eq 0 ] && [ "${#DEFERRED_REGIONS[@]}" -eq 0 ]; then
    # Niente di selezionato (o tutta la quota adattiva scartata dal budget): non e' un errore.
    echo "Nessuna regione da costruire in questo shard: $SELECTED"
    exit 0
  fi
  echo "::error::nessuna regione completata con successo nello shard $SHARD: $SELECTED"
  echo "Nessuna regione completata con successo (vedi le regioni fallite o rimandate sopra)." >> "$GITHUB_STEP_SUMMARY"
  exit 1
fi
if [ "${#FAILED_REGIONS[@]}" -gt 0 ]; then
  echo "::warning::regioni fallite in questo shard (non pubblicate, riprovate una volta dalla continuazione): ${FAILED_REGIONS[*]}"
fi
