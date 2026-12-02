#!/usr/bin/env python3
"""POI di una regione dagli estratti Geofabrik, nello stesso XML che build-region.sh riceve da Overpass.

Uso: geofabrik_pois.py --bbox=minLon,minLat,maxLon,maxLat [--iso=XX] [--border confine.geojson] --out poi.osm.xml --cache DIR
     [--id ID --sibling ID:minLon,minLat,maxLon,maxLat ...] [--user-agent UA] [--index FILE] [--estratti FILE]
     geofabrik_pois.py --bbox=... [--border confine.geojson] [--id ID --sibling ...] --out poi.osm.xml --overpass chunk.osm.xml ...

Con --overpass (ripiego di build-region.sh quando gli estratti non sono usabili) filtra i file XML di Overpass con le
stesse regole del punto 3 sotto, sul nodo o sul <center> (filtra_overpass), senza leggere Geofabrik.

L'indice index-v1.json viene scaricato una volta in --cache e riusato dalle regioni successive; --index (opzione
manuale, build-region.sh non la passa) usa invece un indice locale: utile per provare lo script senza rete
sull'indice o con un indice ritoccato.

1. Sceglie dall'indice di Geofabrik (index-v1.json) gli estratti "foglia" il cui poligono tocca il bbox (e il
   confine di --border, se c'e'), scartando quelli composti (alps, dach, britain-and-ireland...), coperti per lo
   piu' da estratti piu' piccoli. Vale come foglia anche un genitore che i figli coprono solo in minima parte
   (northwestern-fed-district, con il solo kaliningrad), senza gli anelli coperti dai figli.
   Le nazioni che nessuna foglia contiene hanno l'estratto in ESTRATTI_DELLE_NAZIONI (Saint-Pierre e Miquelon
   da openstreetmap.fr).
2. Scarica ogni estratto (DOWNLOADS_IN_PARALLELO alla volta) e lo riduce con "osmium tags-filter" ai soli
   oggetti che la query Overpass chiederebbe (piu' i nodi delle way e i membri delle relazioni, per la geometria). Il file ridotto
   resta in --cache: le regioni successive dello stesso job non riscaricano lo stesso estratto.
3. "osmium export" calcola le geometrie; di ogni oggetto che passa lo stesso filtro della query
   Overpass (filtro_overpass) e il cui punto (punto: il nodo, il centro del rettangolo come "out center" di
   Overpass se cade nell'area, altrimenti un punto sull'oggetto) cade nel bbox si scrive un <node>, o una
   <way>/<relation> con quel punto come <center>. Le relazioni che osmium export non assembla (non multipolygon ne'
   boundary) prendono il centro dai loro membri (relazioni_non_aree). Le multipolygon e boundary che nessun estratto
   assembla come area, perche' stanno in piu' estratti regionali e in ciascuno hanno solo una parte delle vie (Picos de
   Europa, Fuji-Hakone-Izu), si assemblano dall'unione degli estratti ridotti (esporta_relazioni_spezzate). Con --border si scrive solo un oggetto con il
   punto dentro il confine (Confine); con --sibling, solo se il punto spetta alla regione e non a una sorella (vince).
   I POI culturali dentro il perimetro di un sito UNESCO prendono il suo ref:whc (perimetri_unesco); con --overpass
   solo se --perimetri da' i perimetri (perimetri_overpass).

Esce con codice 1 se qualcosa non va (download, osmium): build-region.sh ripiega allora su Overpass.
"""

import argparse
import http.client
import json
import math
import os
import re
import socket
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from xml.etree import ElementTree
from xml.sax.saxutils import quoteattr

INDEX_URL = "https://download.geofabrik.de/index-v1.json"
# Estratti scaricati insieme: da GitHub Actions ogni download va a 0,6-2 MB/s (2026-11), e uno alla volta le regioni
# con molti estratti (50 contee del Regno Unito, i Land tedeschi) superavano i 45 minuti per regione di build-shard.sh.
DOWNLOADS_IN_PARALLELO = 3
# Dopo un download fallito a ogni tentativo per un errore del server, i download dallo stesso host falliscono subito per
# questo tempo (file fuori-uso-<host> in --cache, fuori dalle cache di Actions): con Geofabrik giu' per ore ogni regione
# dello shard aspetterebbe 4 minuti prima di Overpass, cosi' li aspetta una regione ogni mezz'ora.
FUORI_USO_SECONDI = 30 * 60

# Inizio del nome delle relazioni type=associatedStreet che sono piazze: "Place des Vosges", "Piazza San Marco". In
# Francia ogni via e ogni piazza e' una relazione, quasi tutte con wikidata (41.245 nell'Ile-de-France, 2.923 con un nome
# di piazza): per questo il filtro chiede anche wikipedia (14). La stessa lista e' nella query di fetch_overpass_chunk
# in build-region.sh.
PREFISSI_DI_PIAZZA = ("Place", "Piazza", "Piazzale", "Plaza", "Platz", "Square", "Praça", "Plac", "Largo", "Campo")
NOME_DI_PIAZZA = re.compile(rf"^({'|'.join(PREFISSI_DI_PIAZZA)}) ")

# Stessi oggetti della query di fetch_overpass_chunk in build-region.sh, in sintassi di osmium tags-filter
# (qui piu' larghi: il filtro esatto, con name, information e iata, e' filtro_overpass).
TAGS_FILTER = [
    "n/amenity", "n/shop", "n/tourism", "n/leisure", "n/historic",
    "w/amenity=parking,bus_station,hospital,fire_station,monastery,ferry_terminal", "wr/amenity=place_of_worship",
    "w/tourism=information", "nw/office=diplomatic",
    "wr/leisure=park,nature_reserve,water_park,marina,garden", "wr/tourism=theme_park,zoo,museum,gallery,attraction",
    # protect_class=2 e non boundary=protected_area: le aree protette di altre classi (in Italia migliaia di siti
    # Natura 2000) porterebbero nell'estratto ridotto tutti i nodi dei loro confini.
    "wr/historic", "wr/man_made=bridge", "wr/landuse=religious", "wr/boundary=national_park", "wr/protect_class=2",
    "nwr/place=square", "nw/railway=station,halt", "nwr/aeroway=aerodrome",
    # Solo con wikidata (filtro_overpass), che tags-filter non sa unire a un'altra chiave: le biblioteche e le cime sono
    # decine di migliaia, le vie pedonali come area (area=yes) si prendono dalle way con wikidata (sono centinaia di
    # migliaia, contro milioni di vie pedonali), le relazioni di vie solo se il nome comincia come quello di una piazza.
    "wr/amenity=library", "nwr/natural=peak,mountain_range", "w/wikidata", "r/highway=pedestrian", "r/type=site",
    *[f"r/name={prefisso} *" for prefisso in PREFISSI_DI_PIAZZA],
    # Perimetri dei siti UNESCO (perimetri_unesco): 2.847 oggetti con ref:whc nel mondo (2026-10-27).
    "wr/ref:whc",
    # Confini di siti con il numero solo in ref (ref_del_sito): "City of Bath WHS", ref=428.
    "wr/heritage=1",
]
# Poligoni con ref:whc che non sono il sito (ref_del_sito): la regione delle Dolomiti (boundary=region, 4.951 km2
# contro i 1.419 del sito) e le zone tampone (Graz, "Pufferzone", ref:whc=931bis). I confini amministrativi restano:
# quello della Citta' del Vaticano e' il sito 286.
CONFINI_NON_DEL_SITO = {"region", "political"}
ZONA_TAMPONE = re.compile(r"buffer|puffer|tampon|amortigu", re.IGNORECASE)
# Distanza dal bordo del perimetro entro cui un POI e' nel sito: le porte stanno sulle mura (Puerta de la Justicia
# all'Alhambra, Porta dei Rifiuti a Gerusalemme) e il punto nel poligono le mette dentro o fuori a caso.
BORDO_METRI = 10
# POI che un perimetro UNESCO promuove: gia' tutelati o culturali, non ogni bar del centro di Roma o di Venezia.
TURISMO_DEL_PATRIMONIO = {"attraction", "museum", "artwork", "viewpoint"}
# Oggetti minori (opere d'arte, targhe, edicole e croci votive): promossi solo con un nome. Senza erano meta' dei promossi
# (336 opere d'arte a Parigi, 104 edicole a Venezia, quasi tutte anonime).
MINORI = {"tourism": {"artwork"}, "historic": {"memorial", "wayside_shrine", "wayside_cross"}}
# Mai promossi, anche con un nome: le Stolpersteine (30 dei 48 memoriali promossi a Berlino), le targhe, le pietre di
# confine e miliari (44 a Kyoto, lungo il bordo dei siti).
RUMORE = {"memorial": {"stolperstein", "plaque", "blue_plaque", "ghost_bike", "bench"},
          "historic": {"boundary_stone", "milestone"}}
# Promossi solo con wikidata: il Patio de los Arrayanes dell'Alhambra, le torri e i ponti famosi dentro un sito.
DEL_PATRIMONIO_CON_WIKIDATA = {"leisure": {"garden"}, "man_made": {"tower", "bridge"}}
# Sotto questa copertura da parte degli estratti piu' piccoli (copertura) un genitore vale come una foglia
# (scegli_estratti). Indice del 2026-11-30, senza gli estratti di primo livello: northwestern-fed-district 0,03, poi
# australia 0,39, dove il resto del poligono e' quasi tutto mare.
COPERTURA_MINIMA_DEI_FIGLI = 0.15
# Genitore poco coperto che lo resta anche con un poligono prestato, che gli altri distretti coprono in gran parte
# (0,80). Non vale per tutti: con un poligono prestato si scaricherebbero estratti grandi, come germany o us.
POCO_COPERTO_CON_POLIGONO_PRESTATO = "northwestern-fed-district"
# Da questa copertura in su, un anello di un genitore poco coperto vale come coperto dai figli. Indice del 2026-12-01:
# 0,986 per quello di Kaliningrad; il resto dell'anello e' fuori dal confine della regione.
COPERTURA_DI_UN_ANELLO = 0.95
# Paesi che un estratto contiene ma l'indice non elenca: gcc-states ha anche l'Arabia Saudita, quello
# dell'Irlanda l'Irlanda del Nord, quello della Malesia Singapore e Brunei.
PAESI_MANCANTI = {"gcc-states": {"SA"}, "ireland-and-northern-ireland": {"GB"},
                  "malaysia-singapore-brunei": {"SG", "BN"}}
# Nazioni senza un estratto proprio la cui terra non sta in nessuna foglia che tocca il loro bbox: le Isole Vergini
# Britanniche toccano solo us/us-virgin-islands, Trinidad e Tobago solo venezuela, e il taglio sul confine lascerebbe
# un pacchetto vuoto; le isole stanno nel poligono di central-america. San Marino sta tra i poligoni di centro e
# nord-est, senza esserne coperto: solo italy lo contiene (2,1 GB, oltre i 45 minuti per regione a 0,4 MB/s; 1,6 MB
# da openstreetmap.fr). Saint-Pierre e Miquelon sta solo in canada (6,5 GB; la
# foglia newfoundland-and-labrador ne ha un solo oggetto): un URL completo indica l'estratto giornaliero di
# openstreetmap.fr (stessi dati OpenStreetMap, 1,5 MB).
ESTRATTI_DELLE_NAZIONI = {
    "VG": "central-america", "TT": "central-america",
    "SM": "https://download.openstreetmap.fr/extracts/europe/san_marino-latest.osm.pbf",
    "PM": "https://download.openstreetmap.fr/extracts/north-america/saint_pierre_et_miquelon-latest.osm.pbf",
}
NODE_KEYS = ("amenity", "shop", "tourism", "leisure", "historic")
# Musei e monumenti come aree o relazioni (Tour Eiffel, Louvre), solo con un nome: query di build-region.sh.
WR_TOURISM_NAMED = {"museum", "gallery", "attraction"}
WR_HISTORIC_NAMED = {"castle", "monument", "ruins", "archaeological_site", "fort", "city_gate"}
WAY_AMENITY = {"parking", "bus_station", "hospital", "fire_station", "monastery", "ferry_terminal"}


def filtro_overpass(kind, tags):
    """True se la query Overpass di build-region.sh restituirebbe l'oggetto (kind: node, way, relation). Ponti,
    giardini, piazze (anche pedonali e come relazione di vie), complessi religiosi, siti, biblioteche come area, catene
    montuose e gli altri valori di historic solo con wikidata, le cime anche con wikipedia (in Italia 13.830 con wikidata,
    3.566 con anche wikipedia): famosi, non le migliaia di ponticelli e giardinetti."""
    if "name" in tags and "wikidata" in tags and (
            tags.get("natural") == "mountain_range" or (tags.get("natural") == "peak" and "wikipedia" in tags) or
            (kind in ("way", "relation") and tags.get("amenity") == "library") or
            (kind == "way" and tags.get("highway") == "pedestrian" and tags.get("area") == "yes") or
            (kind == "relation" and (
                (tags.get("highway") == "pedestrian" and tags.get("type", "multipolygon") == "multipolygon") or
                tags.get("type") == "site" or
                (tags.get("type") == "associatedStreet" and "wikipedia" in tags and NOME_DI_PIAZZA.match(tags["name"]))))):
        return True
    if kind == "node" and any(k in tags for k in NODE_KEYS):
        return True
    if kind == "way" and (tags.get("amenity") in WAY_AMENITY or
                          (tags.get("tourism") == "information" and tags.get("information") in ("office", "visitor_centre"))):
        return True
    if kind in ("node", "way") and (tags.get("office") == "diplomatic" or tags.get("railway") in ("station", "halt")):
        return True
    if kind in ("way", "relation") and (
            (tags.get("leisure") in ("park", "nature_reserve") and "name" in tags) or
            tags.get("leisure") in ("water_park", "marina") or tags.get("tourism") in ("theme_park", "zoo") or
            tags.get("amenity") == "place_of_worship" or
            ("name" in tags and (tags.get("tourism") in WR_TOURISM_NAMED or tags.get("historic") in WR_HISTORIC_NAMED or
                                 tags.get("boundary") == "national_park" or
                                 (tags.get("boundary") == "protected_area" and tags.get("protect_class") == "2"))) or
            ("name" in tags and "wikidata" in tags and (
                "historic" in tags or tags.get("man_made") == "bridge" or tags.get("landuse") == "religious" or
                tags.get("leisure") == "garden"))):
        return True
    if tags.get("place") == "square" and "name" in tags and "wikidata" in tags:
        return True
    return tags.get("aeroway") == "aerodrome" and "iata" in tags


def anelli(geometry):
    """Anelli esterni non vuoti di un Polygon/MultiPolygon GeoJSON."""
    if geometry["type"] == "Polygon":
        return [ring for ring in geometry["coordinates"][:1] if ring]
    return [poly[0] for poly in geometry["coordinates"] if poly and poly[0]]


def anelli_poly(text):
    """Anelli esterni di un file .poly di Osmosis (nome, poi sezioni di righe "lon lat" chiuse da END; quelle che
    cominciano con "!" sono buchi), come coordinate di un MultiPolygon GeoJSON."""
    lines = [line.strip() for line in text.splitlines()][1:]
    polygons, ring, hole = [], None, False
    for line in lines:
        if not line:
            continue
        if ring is None:
            if line == "END":
                break
            ring, hole = [], line.startswith("!")
        elif line == "END":
            if not hole and ring:
                polygons.append([ring])
            ring = None
        else:
            x, y = line.split()[:2]
            ring.append([float(x), float(y)])
    return polygons


def anelli_geojson(text):
    """Anelli esterni del file .geojson di un estratto (la sola geometria); nessuno se non e' JSON valido (una pagina
    d'errore al posto del file)."""
    try:
        return anelli(json.loads(text))
    except (ValueError, KeyError, TypeError):
        return []


def poligono_scaricato(base_url, cache, name, user_agent):
    """Anelli dell'estratto dai suoi file accanto al pbf: prima <nome>.geojson (la sola geometria, piena anche dove il
    .poly e' vuoto, come Kyushu), poi <nome>.poly. Un file vuoto (Geofabrik risponde 200 senza contenuto mentre
    rigenera i poligoni) non resta in cache: la regione dopo, nello stesso job, ci riprova."""
    for ext, parse in ((".geojson", anelli_geojson), (".poly", anelli_poly)):
        path = os.path.join(cache, f"{name}{ext}")
        if not os.path.exists(path):
            scarica(base_url + ext, path, user_agent)
        with open(path, encoding="utf-8") as f:
            text = f.read()
        if not text.strip():
            os.remove(path)
            continue
        polygons = [[ring] for ring in parse(text)] if ext == ".geojson" else parse(text)
        if polygons:
            return polygons
    return []


def completa_geometrie(index, cache, user_agent):
    """Agli estratti che nell'indice hanno il poligono vuoto (dal 2026-10 Giappone, Thailandia, sei stati USA...)
    da' quello dei loro file .geojson o .poly, accanto al pbf (poligono_scaricato): senza, la Georgia USA userebbe solo
    gli stati vicini. Se anche quelli sono vuoti prende il poligono dell'antenato piu' vicino che ne ha uno: piu' grande
    del vero, al massimo fa scaricare un estratto in piu', mai mancare POI. Senza nessun poligono, o se i file non si
    scaricano, lo script esce e build-region.sh ripiega su Overpass."""
    by_id = {f["properties"]["id"]: f for f in index["features"]}
    missing = []
    for feature in index["features"]:
        props, geometry = feature["properties"], feature.get("geometry")
        pbf = props.get("urls", {}).get("pbf", "")
        if not geometry or not pbf or anelli(geometry):
            continue
        # Un pbf con un altro nome non ha i file .geojson e .poly accanto: va dritto al poligono di un antenato.
        polygons = (poligono_scaricato(pbf.removesuffix("-latest.osm.pbf"), cache, nome_file(props["id"]), user_agent)
                    if pbf.endswith("-latest.osm.pbf") else [])
        feature["geometry"] = {"type": "MultiPolygon", "coordinates": polygons}
        if not polygons:
            missing.append(feature)
    for feature in missing:
        ancestor = by_id.get(feature["properties"].get("parent"))
        while ancestor and not (ancestor.get("geometry") and anelli(ancestor["geometry"])):
            ancestor = by_id.get(ancestor["properties"].get("parent"))
        if not ancestor:
            sys.exit(f"estratto Geofabrik {feature['properties']['id']} senza poligono, neanche nei file .geojson e .poly o in un genitore")
        print(f"-- geofabrik: {feature['properties']['id']} senza poligono, uso quello di {ancestor['properties']['id']}", flush=True)
        feature["geometry"] = ancestor["geometry"]
        # Il poligono prestato copre i fratelli: per scegli_estratti l'estratto non e' composto.
        feature["properties"]["poligono_del_genitore"] = True


def dentro(x, y, ring):
    """Punto nel poligono (ray casting)."""
    inside = False
    for (x1, y1), (x2, y2) in zip(ring, ring[1:] + ring[:1]):
        if (y1 > y) != (y2 > y) and x < x1 + (y - y1) * (x2 - x1) / (y2 - y1):
            inside = not inside
    return inside


def segmenti_si_incrociano(a, b, c, d):
    def orient(p, q, r):
        return (q[0] - p[0]) * (r[1] - p[1]) - (q[1] - p[1]) * (r[0] - p[0])
    return (orient(a, b, c) > 0) != (orient(a, b, d) > 0) and (orient(c, d, a) > 0) != (orient(c, d, b) > 0)


def tocca_bbox(rings, bbox):
    minx, miny, maxx, maxy = bbox
    corners = [(minx, miny), (maxx, miny), (maxx, maxy), (minx, maxy)]
    edges = list(zip(corners, corners[1:] + corners[:1]))
    for ring in rings:
        # Anello con il rettangolo tutto fuori da bbox: nessun punto in comune (vale per quasi tutti gli estratti dell'indice).
        rminx, rminy, rmaxx, rmaxy = rettangolo([ring])
        if rminx > maxx or rmaxx < minx or rminy > maxy or rmaxy < miny:
            continue
        if any(minx <= x <= maxx and miny <= y <= maxy for x, y in ring):
            return True
        if any(dentro(x, y, ring) for x, y in corners):
            return True
        if any(segmenti_si_incrociano(p, q, c, d) for p, q in zip(ring, ring[1:]) for c, d in edges):
            return True
    return False


def tocca_confine(rings, confine):
    """Vero se l'estratto (anelli) ha punti in comune con il confine della regione (Confine): un vertice dell'uno dentro
    l'altro o due lati che si incrociano. Il rettangolo del Nunavut tocca anche Alberta e British Columbia, il confine no."""
    if any(confine.dentro(x, y) for ring in rings for x, y in ring):
        return True
    estratto = Confine({"type": "MultiPolygon", "coordinates": [[ring] for ring in rings]})
    minx, miny, maxx, maxy = rettangolo(rings)
    if any(minx <= x <= maxx and miny <= y <= maxy and estratto.dentro(x, y) for x, y, _, _ in confine.lati):
        return True
    for ring in rings:
        for a, b in zip(ring, ring[1:] + ring[:1]):
            lo, hi = sorted((a[0], b[0]))
            for i in range(confine.fascia(min(a[1], b[1])), confine.fascia(max(a[1], b[1])) + 1):
                if any(max(x1, x2) >= lo and min(x1, x2) <= hi and segmenti_si_incrociano(a, b, (x1, y1), (x2, y2))
                       for x1, y1, x2, y2 in confine.fasce[i]):
                    return True
    return False


def rettangolo(rings):
    xs = [x for ring in rings for x, _ in ring]
    ys = [y for ring in rings for _, y in ring]
    return min(xs), min(ys), max(xs), max(ys)


def area(rect):
    return (rect[2] - rect[0]) * (rect[3] - rect[1])


def copertura(big, leaves, n=20, solo_piu_piccoli=True):
    """Quota dei punti di una griglia n x n interni a big che cadono in un estratto piu' piccolo: vicina a 1
    per un estratto composto (dach, alps, britain-and-ireland, us), sotto 0,15 per gli altri. Solo punti
    interni: i vertici stanno nel margine di mare, che le foglie coprono solo in parte. Con solo_piu_piccoli
    falso conta ogni estratto di leaves (per gli anelli di un genitore: un figlio un po' piu' grande li copre)."""
    bid, _, brings, brect = big
    # A parita' di rettangolo conta l'id: di south-africa e south-africa-and-lesotho (stesso rettangolo)
    # ne resta uno solo.
    smaller = [leaf for leaf in leaves if not solo_piu_piccoli or (area(leaf[3]), leaf[0]) < (area(brect), bid)]
    minx, miny, maxx, maxy = brect
    points = [(minx + (i + 0.5) * (maxx - minx) / n, miny + (j + 0.5) * (maxy - miny) / n)
              for i in range(n) for j in range(n)]
    points = [(x, y) for x, y in points if any(dentro(x, y, ring) for ring in brings)]
    covered = sum(1 for x, y in points
                  if any(r[0] <= x <= r[2] and r[1] <= y <= r[3] and any(dentro(x, y, ring) for ring in rings)
                         for _, _, rings, r in smaller))
    return covered / len(points) if points else 0.0


def paesi_estratto(props_by_id, cid):
    """Codici ISO 3166-1 alpha-2 (maiuscoli) dell'estratto cid: i suoi, quelli del prefisso dei suoi codici
    ISO 3166-2 (us/alaska ha solo US-AK e come genitore north-america) o quelli del genitore piu' vicino che li
    ha (nord-norge sta sotto norway)."""
    while cid in props_by_id:
        props = props_by_id[cid]
        codes = set(props.get("iso3166-1:alpha2") or []) | {c.split("-")[0] for c in props.get("iso3166-2") or []}
        codes |= PAESI_MANCANTI.get(cid, set())
        if codes:
            return codes
        cid = props.get("parent")
    return set()


def scegli_estratti(index, bbox, iso=None, confine=None):
    """[(id, url pbf)] degli estratti foglia (e dei genitori sotto COPERTURA_MINIMA_DEI_FIGLI, o uguali a
    POCO_COPERTO_CON_POLIGONO_PRESTATO con un poligono prestato, senza gli anelli coperti dai figli:
    COPERTURA_DI_UN_ANELLO) che toccano il bbox, senza quelli composti. Con confine (Confine di
    --border) solo quelli che toccano anche il confine: i POI fuori si scarterebbero comunque. Con iso (codice alpha-2
    della nazione della regione) e almeno un estratto di quella nazione tra i candidati, solo quelli: il bbox
    di Norvegia o Arabia Saudita contiene paesi interi (Svezia, Finlandia, Egitto, Iran...) che sarebbero
    scaricati per un pugno di POI al confine. Le nazioni di ESTRATTI_DELLE_NAZIONI prendono solo l'estratto
    indicato (id Geofabrik, anche composto, o URL completo), senza guardare il bbox."""
    features = [f for f in index["features"] if f.get("geometry") and f["properties"].get("urls", {}).get("pbf")]
    if iso and iso.upper() in ESTRATTI_DELLE_NAZIONI:
        cid = ESTRATTI_DELLE_NAZIONI[iso.upper()]
        if cid.startswith("https://"):
            return [(cid.rsplit("/", 1)[1].removesuffix("-latest.osm.pbf"), cid)]
        return [(cid, f["properties"]["urls"]["pbf"]) for f in features if f["properties"]["id"] == cid]
    parents = {f["properties"].get("parent") for f in features}
    leaves = [(f["properties"]["id"], f["properties"]["urls"]["pbf"], anelli(f["geometry"]))
              for f in features if f["properties"]["id"] not in parents]
    leaves = [(*c, rettangolo(c[2])) for c in leaves]
    # Un genitore che i figli coprono solo in minima parte vale come una foglia: northwestern-fed-district ha come unico
    # figlio kaliningrad, e senza si perderebbe tutto il resto del distretto. Mai quelli di primo livello (i continenti).
    poco_coperti = [(f["properties"]["id"], f["properties"]["urls"]["pbf"], anelli(f["geometry"]))
                    for f in features if f["properties"]["id"] in parents and f["properties"].get("parent")]
    poco_coperti = [(*c, rettangolo(c[2])) for c in poco_coperti]
    # Un poligono prestato e' quello di un antenato: non dice cosa copre l'estratto, quindi non esclude gli altri.
    borrowed = {f["properties"]["id"] for f in features if f["properties"].get("poligono_del_genitore")}
    poco_coperti = [c for c in poco_coperti
                    if copertura(c, [x for x in leaves if x[0] not in borrowed]) < COPERTURA_MINIMA_DEI_FIGLI
                    or c[0] in borrowed and c[0] == POCO_COPERTO_CON_POLIGONO_PRESTATO]
    # Di quel genitore non contano gli anelli coperti da un figlio: il distretto ne ha uno per Kaliningrad, e la regione
    # scaricherebbe 660 MB senza POI in piu'. Non vale un figlio che i filtri sotto scartano quando tengono il genitore:
    # uno composto, senza una nazione del genitore, o che non tocca la regione. Il genitore tiene il suo rettangolo, che
    # decide quali estratti sono composti.
    props_by_id = {f["properties"]["id"]: f["properties"] for f in index["features"]}
    foglie = list(leaves)
    tutti = [c for c in foglie + poco_coperti if c[0] not in borrowed]
    for cid, url, rings, rect in poco_coperti:
        figli = [x for x in foglie if props_by_id[x[0]].get("parent") == cid and x[0] not in borrowed
                 and paesi_estratto(props_by_id, x[0]) >= paesi_estratto(props_by_id, cid)
                 and tocca_bbox(x[2], bbox) and (not confine or tocca_confine(x[2], confine))
                 and copertura(x, tutti) < 0.5]
        rings = [r for r in rings
                 if copertura((cid, url, [r], rettangolo([r])), figli, solo_piu_piccoli=False) < COPERTURA_DI_UN_ANELLO]
        leaves.append((cid, url, rings, rect))
    # Composto = coperto per meta' o piu' da estratti piu' piccoli di tutto l'indice, non solo da quelli
    # che toccano il bbox: il bbox del Belgio tocca il mare di britain-and-ireland ma nessuna contea
    # inglese (si scaricherebbe tutta la Gran Bretagna; us per le Bahamas). Un'enclave non basta: il Marocco
    # contiene Ceuta e Melilla, il Sudafrica il Lesotho, e non per questo vanno scartati.
    veri = [c for c in leaves if c[0] not in borrowed]
    chosen = [c for c in leaves if tocca_bbox(c[2], bbox) and (c[0] in borrowed or copertura(c, veri) < 0.5)]
    if confine:
        chosen = [c for c in chosen if tocca_confine(c[2], confine)]
    if iso:
        propri = [c for c in chosen if iso.upper() in paesi_estratto(props_by_id, c[0])]
        chosen = propri or chosen
    if not chosen:
        # Nessuna foglia tocca il rettangolo (Sint Maarten sta solo in central-america e north-america):
        # il piu' piccolo degli estratti che lo toccano, invece di ripiegare su Overpass.
        touching = [(f["properties"]["id"], f["properties"]["urls"]["pbf"], anelli(f["geometry"])) for f in features]
        touching = [(*c, rettangolo(c[2])) for c in touching if tocca_bbox(c[2], bbox)]
        chosen = sorted(touching, key=lambda c: area(c[3]))[:1]
    return [(cid, url) for cid, url, _, _ in chosen]


def scarica(url, dest, user_agent, attempts=5):
    """Scarica url in dest, con qualche nuovo tentativo; un file piu' corto del Content-Length e' un errore
    (urllib non lo segnala: un pbf troncato alla fine di un blocco sembrerebbe valido). Attese di 15, 30, 60 e 120 s
    tra i tentativi: un 502/503 o un timeout di Geofabrik dura minuti, e dopo l'ultimo tentativo build-region.sh ripiega su
    Overpass, che per una regione grande non finisce entro il tetto per regione. Se i tentativi finiscono senza un 4xx,
    l'host resta fuori uso per FUORI_USO_SECONDI (segno_fuori_uso)."""
    segno = segno_fuori_uso(url, dest)
    for attempt in range(1, attempts + 1):
        # Anche tra un tentativo e l'altro: un download parallelo puo' aver appena segnato l'host.
        if os.path.exists(segno) and time.time() - os.path.getmtime(segno) < FUORI_USO_SECONDI:
            raise OSError(f"{url}: {os.path.basename(segno)} da meno di {FUORI_USO_SECONDI // 60} minuti, non provo")
        try:
            request = urllib.request.Request(url, headers={"User-Agent": user_agent})
            with urllib.request.urlopen(request, timeout=120) as response, open(dest + ".part", "wb") as out:
                expected = response.headers.get("Content-Length")
                # Una riga al minuto: i file grandi (Canada, Stati Uniti) resterebbero fino a 20 minuti senza log.
                start = last = time.monotonic()
                done = 0
                while chunk := response.read(1 << 20):
                    out.write(chunk)
                    done += len(chunk)
                    if time.monotonic() - last >= 60:
                        last = time.monotonic()
                        total = f" di {int(expected) / 2**20:.0f}" if expected else ""
                        rate = done / 2**20 / max(last - start, 1)
                        print(f"-- geofabrik: {os.path.basename(dest)} {done / 2**20:.0f}{total} MB ({rate:.1f} MB/s)",
                              flush=True)
            written = os.path.getsize(dest + ".part")
            if expected is not None and written != int(expected):
                raise OSError(f"{url}: {written} byte invece di {expected}")
            os.replace(dest + ".part", dest)
            print(f"-- geofabrik: {os.path.basename(dest)} {written / 2**20:.0f} MB in {time.monotonic() - start:.0f}s",
                  flush=True)
            return
        except (OSError, http.client.HTTPException) as error:
            # Un 4xx non passa riprovando subito (lo ripara il file datato, vedi estratto_ridotto).
            if isinstance(error, urllib.error.HTTPError) and error.code < 500:
                raise
            if attempt == attempts:
                motivo = str(error)
                # Un 5xx o una lettura incompleta vengono da una connessione riuscita: niente prova degli indirizzi.
                if isinstance(error, OSError) and not isinstance(error, urllib.error.HTTPError):
                    motivo += f" (indirizzi: {prova_indirizzi(url)})"
                with open(segno, "w", encoding="utf-8") as f:
                    f.write(f"{motivo}\n")
                print(f"-- geofabrik: {motivo}, {os.path.basename(segno)}: niente download da questo host per "
                      f"{FUORI_USO_SECONDI // 60} minuti", flush=True)
                raise
            print(f"-- geofabrik: {error}, riprovo ({attempt}/{attempts})", flush=True)
            time.sleep(15 * 2 ** (attempt - 1))


def prova_indirizzi(url, timeout=10):
    """Esito di una connessione TCP a ogni indirizzo dell'host di url ("95.217.45.61: ok; 2a01:...: errore").
    urllib riporta solo l'errore del primo indirizzo: su un runner senza IPv6 "Network is unreachable" dell'indirizzo
    IPv6 nasconde il motivo per cui anche gli IPv4 non rispondevano (rifiuto, timeout, nessuna strada)."""
    parts = urllib.parse.urlsplit(url)
    port = parts.port or (443 if parts.scheme == "https" else 80)
    try:
        infos = socket.getaddrinfo(parts.hostname, port, type=socket.SOCK_STREAM)
    except OSError as error:
        return f"DNS: {error}"
    esiti = []
    for family, kind, proto, _, address in infos:
        try:
            with socket.socket(family, kind, proto) as sock:
                sock.settimeout(timeout)
                sock.connect(address)
            esiti.append(f"{address[0]}: ok")
        except OSError as error:
            esiti.append(f"{address[0]}: {error}")
    return "; ".join(esiti)


def segno_fuori_uso(url, dest):
    """File che segna l'host di url come fuori uso, nella cartella di dest (--cache)."""
    return os.path.join(os.path.dirname(dest) or ".", f"fuori-uso-{urllib.parse.urlsplit(url).hostname}")


def url_datato(url, user_agent):
    """URL del file datato piu' recente (nome-AAMMGG.osm.pbf) accanto a nome-latest.osm.pbf, dall'elenco della
    cartella. Il proxy di Geofabrik a volte tiene in cache per il -latest un 301 verso se stesso con la barra
    finale (urllib: "infinite loop") o un 404, mentre il file datato si scarica."""
    folder, name = url.rsplit("/", 1)
    name = name.removesuffix("-latest.osm.pbf")
    # L'elenco della cartella c'e' solo per le sottocartelle (europe/norway/): per quelle di primo livello
    # (asia/, la radice) la cartella rimanda ad asia.html, e i file datati li elenca la pagina dell'estratto
    # (asia/gcc-states.html, central-america.html).
    dates = []
    for page in (folder + "/", f"{folder}/{name}.html"):
        request = urllib.request.Request(page, headers={"User-Agent": user_agent})
        try:
            with urllib.request.urlopen(request, timeout=120) as response:
                listing = response.read().decode("utf-8", "replace")
        except OSError:
            continue
        dates = re.findall(rf'href="{re.escape(name)}-(\d{{6}})\.osm\.pbf"', listing)
        if dates:
            break
    if not dates:
        raise OSError(f"nessun file datato per {name} in {folder}/")
    return f"{folder}/{name}-{max(dates)}.osm.pbf"


def estratto_ridotto(cid, url, cache, user_agent):
    """Percorso dell'estratto ridotto ai soli POI, dalla cache o scaricato e filtrato ora."""
    reduced = os.path.join(cache, f"{nome_file(cid)}-poi.osm.pbf")
    if os.path.exists(reduced):
        print(f"-- geofabrik: {cid} dalla cache", flush=True)
        return reduced
    full = os.path.join(cache, f"{nome_file(cid)}.osm.pbf")
    print(f"-- geofabrik: scarico {url}", flush=True)
    try:
        scarica(url, full, user_agent)
    except urllib.error.HTTPError as error:
        if error.code >= 500:
            raise
        url = url_datato(url, user_agent)
        print(f"-- geofabrik: {error}, provo il file datato {url}", flush=True)
        scarica(url, full, user_agent)
    try:
        subprocess.run(["osmium", "tags-filter", "--overwrite", "--no-progress", full, *TAGS_FILTER,
                        "-o", reduced + ".part.osm.pbf"], check=True)
        os.replace(reduced + ".part.osm.pbf", reduced)
    finally:
        os.remove(full)
    return reduced


def estratti_ridotti(extracts, cache, user_agent):
    """Estratti ridotti di [(id, url)], nello stesso ordine, DOWNLOADS_IN_PARALLELO alla volta."""
    with ThreadPoolExecutor(DOWNLOADS_IN_PARALLELO) as pool:
        futures = [pool.submit(estratto_ridotto, cid, url, cache, user_agent) for cid, url in extracts]
        try:
            return [future.result() for future in futures]
        except BaseException:
            # Il primo errore fa ripiegare build-region.sh su Overpass: gli estratti non ancora partiti si
            # annullano, quelli in corso finiscono (restano nella cache per il tentativo dopo).
            pool.shutdown(cancel_futures=True)
            raise


def nome_file(cid):
    """Nome di file per l'id di un estratto: quelli con la barra (us/alaska) chiederebbero una sottocartella."""
    return cid.replace("/", "-")


def centro(geometry):
    if geometry["type"] == "Point":
        return geometry["coordinates"]
    coords = geometry["coordinates"]
    while isinstance(coords[0][0], list):
        coords = [p for part in coords for p in part]
    xs = [x for x, _ in coords]
    ys = [y for _, y in coords]
    return (min(xs) + max(xs)) / 2, (min(ys) + max(ys)) / 2


def punto(geometry):
    """Punto che rappresenta l'oggetto, sempre sull'oggetto: il nodo; per una via aperta il punto a meta' della
    lunghezza; per un'area il centro del rettangolo (il <center> di Overpass) se cade dentro, altrimenti il centro del
    tratto interno piu' largo sull'orizzontale a meta' altezza della parte piu' grande (aree a C o a L). Ogni oggetto
    ha un solo punto, dentro una sola regione: due regioni vicine non ripetono le vie e le aree a cavallo."""
    kind, coords = geometry["type"], geometry["coordinates"]
    if kind == "Point":
        return tuple(coords)
    if kind == "LineString" and len(coords) > 3 and coords[0] == coords[-1]:
        # Way chiusa: osmium la da' anche come area, e deve avere lo stesso punto.
        kind, coords = "Polygon", [coords]
    if kind in ("LineString", "MultiLineString"):
        segs = [(p, q) for line in ([coords] if kind == "LineString" else coords) for p, q in zip(line, line[1:])]
        k = math.cos(math.radians(centro(geometry)[1]))
        lens = [math.hypot((q[0] - p[0]) * k, q[1] - p[1]) for p, q in segs]
        rest = sum(lens) / 2
        for (p, q), d in zip(segs, lens):
            if rest <= d and d:
                t = rest / d
                return p[0] + t * (q[0] - p[0]), p[1] + t * (q[1] - p[1])
            rest -= d
        return centro(geometry)
    polys = [coords] if kind == "Polygon" else coords
    x, y = centro(geometry)
    if sum(dentro(x, y, ring) for poly in polys for ring in poly) % 2:
        return x, y

    def area_anello(ring):
        return abs(sum(x1 * y2 - x2 * y1 for (x1, y1), (x2, y2) in zip(ring, ring[1:] + ring[:1]))) / 2
    poly = max(polys, key=lambda p: area_anello(p[0]))
    _, miny, _, maxy = rettangolo(poly[:1])
    ym = (miny + maxy) / 2
    xs = sorted(x1 + (ym - y1) * (x2 - x1) / (y2 - y1) for ring in poly
                for (x1, y1), (x2, y2) in zip(ring, ring[1:] + ring[:1]) if (y1 > ym) != (y2 > ym))
    tratti = list(zip(xs[::2], xs[1::2]))
    if not tratti:
        return x, y
    a, b = max(tratti, key=lambda t: t[1] - t[0])
    return (a + b) / 2, ym


class Confine:
    """Confine di --border (Feature GeoJSON Polygon/MultiPolygon, buchi compresi: Pechino e Tianjin sono buchi
    dell'Hebei) per scrivi_xml: un oggetto resta se il suo punto (punto) e' dentro. I membri lontani delle relazioni
    lunghe, che `osmium extract -S types=any` completa per intero (i tratti della Grande Muraglia per la Mongolia
    Interna), restano fuori; le vie e le aree a cavallo restano in una sola delle regioni vicine. I lati stanno in fasce
    orizzontali: ogni punto guarda solo quelli della sua fascia, non le decine di migliaia del confine."""

    def __init__(self, geometry, fasce=None):
        geometry = geometry.get("geometry", geometry)
        polys = [geometry["coordinates"]] if geometry["type"] == "Polygon" else geometry["coordinates"]
        # Ogni lato dal basso in alto: il lato in comune con la regione vicina, percorso al contrario, da' lo stesso
        # incrocio fino all'ultima cifra, e un punto su un vertice del confine sta in una regione sola.
        lati = [(x1, y1, x2, y2) if y1 < y2 else (x2, y2, x1, y1) for poly in polys for ring in poly
                for (x1, y1), (x2, y2) in zip(ring, ring[1:] + ring[:1]) if y1 != y2]
        if not lati:
            raise ValueError("confine senza lati")
        self.lati = lati
        self.miny = min(y1 for _, y1, _, _ in lati)
        self.maxy = max(y2 for _, _, _, y2 in lati)
        # Circa 16 lati per fascia anche con il confine completo di Russia o Canada (milioni di lati); il tetto limita
        # le copie dei lati lunghi (confini marittimi), che stanno in ogni fascia che attraversano.
        self.n = fasce or max(1, min(len(lati) // 16, 1 << 16))
        self.h = (self.maxy - self.miny) / self.n
        self.fasce = [[] for _ in range(self.n)]
        for lato in lati:
            for i in range(self.fascia(min(lato[1], lato[3])), self.fascia(max(lato[1], lato[3])) + 1):
                self.fasce[i].append(lato)

    def fascia(self, y):
        return min(self.n - 1, max(0, int((y - self.miny) / self.h)))

    def dentro(self, x, y):
        """Punto nel poligono (ray casting, pari-dispari su tutti gli anelli: un buco toglie)."""
        if not self.miny <= y <= self.maxy:
            return False
        inside = False
        for x1, y1, x2, y2 in self.fasce[self.fascia(y)]:
            if (y1 > y) != (y2 > y) and x < x1 + (y - y1) * (x2 - x1) / (y2 - y1):
                inside = not inside
        return inside

    def vicino(self, x, y, metri):
        """True se il punto dista meno di metri da un lato (non orizzontale) del confine."""
        mx, my = 111_320 * math.cos(math.radians(y)), 111_320
        dy = metri / my
        if not self.miny - dy <= y <= self.maxy + dy:
            return False
        for i in range(self.fascia(y - dy), self.fascia(y + dy) + 1):
            for x1, y1, x2, y2 in self.fasce[i]:
                ax, ay, bx, by = (x1 - x) * mx, (y1 - y) * my, (x2 - x) * mx, (y2 - y) * my
                t = max(0.0, min(1.0, -(ax * (bx - ax) + ay * (by - ay)) / ((bx - ax) ** 2 + (by - ay) ** 2)))
                if math.hypot(ax + t * (bx - ax), ay + t * (by - ay)) < metri:
                    return True
        return False


def leggi_opl(path):
    """Nodi {id: (lon, lat)}, way {id: [id dei nodi]} e relazioni {id: (tag, [(n|w|r, id)])} di un file OPL di osmium
    (formato "opl,add_metadata=false": un oggetto per riga, campi separati da spazi, caratteri speciali come %hex%)."""
    def unescape(text):
        return re.sub(r"%([0-9a-fA-F]+)%", lambda m: chr(int(m.group(1), 16)), text)

    nodes, ways, relations = {}, {}, {}
    with open(path, encoding="utf-8") as lines:
        for line in lines:
            fields = line.split()
            if not fields:
                continue
            kind, oid = fields[0][0], int(fields[0][1:])
            values = {f[0]: f[1:] for f in fields[1:]}
            if kind == "n" and values.get("x") and values.get("y"):
                nodes[oid] = (float(values["x"]), float(values["y"]))
            elif kind == "w":
                ways[oid] = [int(n[1:]) for n in values.get("N", "").split(",") if n]
            elif kind == "r":
                tags = dict(unescape(t).split("=", 1) for t in values.get("T", "").split(",") if t)
                members = [(m[0], int(m[1:].split("@", 1)[0])) for m in values.get("M", "").split(",") if m]
                relations[oid] = (tags, members)
    return nodes, ways, relations


def punto_relazione(rid, nodes, ways, relations, seen=None):
    """Punto di una relazione: quello (punto) della sua way membro con l'id piu' basso, o del nodo membro, o della
    relazione figlia. Sempre lo stesso membro, qualunque parte della relazione ci sia nel ritaglio: due regioni vicine
    danno alla relazione lo stesso punto, e la tiene solo quella che lo contiene. None se quel membro non c'e' (e' fuori
    dal ritaglio, quindi lo e' anche il punto). Senza --border anche il punto fuori dal bbox esclude la relazione, pure
    con altri membri dentro: lo stesso criterio delle vie e delle aree."""
    seen = seen if seen is not None else set()
    seen.add(rid)
    members = relations.get(rid, ({}, []))[1]
    for kind in ("w", "n", "r"):
        # Le relazioni figlie fuori dal filtro di tags-filter mancano dappertutto: vale la prima che c'e'.
        ids = sorted(mid for k, mid in members if k == kind and (kind != "r" or (mid in relations and mid not in seen)))
        if not ids:
            continue
        if kind == "n":
            return nodes.get(ids[0])
        if kind == "r":
            return punto_relazione(ids[0], nodes, ways, relations, seen)
        refs = ways.get(ids[0], [])
        if not refs or any(n not in nodes for n in refs):
            return None
        return punto({"type": "LineString", "coordinates": [list(nodes[n]) for n in refs]})
    return None


def relazioni_non_aree(clipped, tmp, nome):
    """([(id, tag, lon, lat)], {id}) delle relazioni del filtro in clipped. Le prime sono quelle che osmium export non
    assembla come aree, perche' non sono multipolygon o boundary (Ponte di Rialto type=building, Palmeral di Elche
    type=collection, Museo di storia naturale di Parigi type=site): Overpass le restituisce con "out center", qui con il
    punto di un loro membro (punto_relazione). Le seconde sono le multipolygon e boundary, che osmium export assembla
    solo se l'estratto ha tutte le loro vie (relazioni_spezzate)."""
    rels = os.path.join(tmp, f"{nome}-relazioni.opl")
    subprocess.run(["osmium", "cat", "--overwrite", "--no-progress", "-t", "relation", clipped,
                    "-f", "opl,add_metadata=false", "-o", rels], check=True)
    relazioni = leggi_opl(rels)[2]
    del_filtro = {rid: tags for rid, (tags, _) in relazioni.items() if filtro_overpass("relation", tags)}
    # Anche i perimetri UNESCO (ref_del_sito) a cavallo di due estratti, che altrimenti non diventano aree.
    ad_area = {rid for rid, (tags, _) in relazioni.items() if tags.get("type") in ("multipolygon", "boundary")
               and (rid in del_filtro or ref_del_sito(tags))}
    candidates = [rid for rid in del_filtro if rid not in ad_area]
    if not candidates:
        return [], ad_area
    ids = os.path.join(tmp, f"{nome}-relazioni.txt")
    with open(ids, "w", encoding="utf-8") as f:
        f.writelines(f"r{rid}\n" for rid in candidates)
    members = os.path.join(tmp, f"{nome}-membri.opl")
    # Codice 1: alcuni membri non ci sono (relazioni figlie fuori dal filtro, membri fuori dal ritaglio). Senza
    # il file scritto e' invece un errore di osmium, che altrimenti perderebbe in silenzio tutte queste relazioni.
    result = subprocess.run(["osmium", "getid", "--overwrite", "--no-progress", "-r", "-i", ids, clipped,
                             "-f", "opl,add_metadata=false", "-o", members])
    if result.returncode not in (0, 1) or not os.path.exists(members):
        raise subprocess.CalledProcessError(result.returncode, result.args)
    nodes, ways, relations = leggi_opl(members)
    out = []
    for rid in candidates:
        point = punto_relazione(rid, nodes, ways, relations)
        if point:
            out.append((rid, relations[rid][0], *point))
    return out, ad_area


def anelli_di_vie(vie):
    """Anelli chiusi formati unendo per gli estremi le vie [[(lon, lat)]]; i tratti che non si chiudono si scartano."""
    rings, aperte = [], [list(v) for v in vie if len(v) > 1]
    while aperte:
        ring = aperte.pop()
        while ring[0] != ring[-1]:
            for i, v in enumerate(aperte):
                if v[0] == ring[-1]:
                    ring += v[1:]
                elif v[-1] == ring[-1]:
                    ring += v[-2::-1]
                elif v[-1] == ring[0]:
                    ring = v[:-1] + ring
                elif v[0] == ring[0]:
                    ring = v[:0:-1] + ring
                else:
                    continue
                del aperte[i]
                break
            else:
                break
        if len(ring) > 3 and ring[0] == ring[-1]:
            rings.append(ring)
    return rings


def perimetri_di_siti(clipped, tmp, nome):
    """[(ref:whc, rettangolo, Confine)] delle relazioni con ref:whc che osmium export non assembla come aree ("Venezia e
    la sua laguna" e' type=site, con il contorno della citta' tra le vie membro): un anello per ogni giro chiuso delle
    vie membro (anelli_di_vie), anche di quelle delle relazioni membro (il Kontorhausviertel di Amburgo, multipolygon nel
    sito 1467 con la Speicherstadt). Un punto dentro un anello qualsiasi e' nel sito."""
    rels = os.path.join(tmp, f"{nome}-siti.opl")
    subprocess.run(["osmium", "cat", "--overwrite", "--no-progress", "-t", "relation", clipped,
                    "-f", "opl,add_metadata=false", "-o", rels], check=True)
    siti = {rid: ref for rid, (tags, _) in leggi_opl(rels)[2].items()
            if (ref := ref_del_sito(tags)) and tags.get("type") not in ("multipolygon", "boundary")}
    if not siti:
        return []
    ids = os.path.join(tmp, f"{nome}-siti.txt")
    with open(ids, "w", encoding="utf-8") as f:
        f.writelines(f"r{rid}\n" for rid in siti)
    members = os.path.join(tmp, f"{nome}-membri-siti.opl")
    # Codice 1: membri che non ci sono, come in relazioni_non_aree.
    result = subprocess.run(["osmium", "getid", "--overwrite", "--no-progress", "-r", "-i", ids, clipped,
                             "-f", "opl,add_metadata=false", "-o", members])
    if result.returncode not in (0, 1) or not os.path.exists(members):
        raise subprocess.CalledProcessError(result.returncode, result.args)
    nodes, ways, relations = leggi_opl(members)
    out = []
    for rid, ref in siti.items():
        membri = relations.get(rid, ({}, []))[1]
        membri = membri + [m for kind, mid in membri if kind == "r" for m in relations.get(mid, ({}, []))[1]]
        vie = [[nodes[n] for n in ways[mid]] for kind, mid in membri
               if kind == "w" and ways.get(mid) and all(n in nodes for n in ways[mid])]
        out += perimetri_da_vie(ref, vie)
    return out


def perimetri_da_vie(ref, vie):
    """[(ref, rettangolo, Confine)], uno per anello chiuso delle vie (anelli_di_vie). Un anello piatto (stessa
    latitudine) non ha lati per Confine, e l'errore manderebbe la regione su Overpass: si scarta."""
    return [(ref, rettangolo([ring]), Confine({"type": "Polygon", "coordinates": [ring]}))
            for ring in anelli_di_vie(vie) if len({y for _, y in ring}) > 1]


def perimetri_overpass(path):
    """[(ref:whc, rettangolo, Confine)] dal file "out geom" di Overpass con le way e le relazioni con ref:whc
    (fetch_overpass_whc in build-region.sh), per il ripiego: gli anelli delle way chiuse e delle vie membro delle
    relazioni, multipolygon comprese (i buchi non contano), come perimetri_di_siti."""
    out = []
    for elem in ElementTree.parse(path).getroot():
        ref = ref_del_sito({t.get("k"): t.get("v", "") for t in elem.findall("tag")})
        if elem.tag not in ("way", "relation") or not ref:
            continue
        parti = [elem] if elem.tag == "way" else elem.findall("member[@type='way']")
        out += perimetri_da_vie(ref, [[(float(nd.get("lon")), float(nd.get("lat"))) for nd in p.findall("nd")
                                       if nd.get("lat")] for p in parti])
    return out


AREA_DI_RELAZIONE = re.compile(r'"@type":\s*"relation",\s*"@id":\s*(\d+)')


def relazioni_esportate(path):
    """Id delle relazioni che osmium export ha scritto come aree nel geojsonseq path."""
    with open(path, encoding="utf-8") as lines:
        return {int(m.group(1)) for line in lines if (m := AREA_DI_RELAZIONE.search(line))}


def esporta_relazioni_spezzate(ids, estratti, tmp):
    """Percorso del geojsonseq delle aree delle relazioni ids (parchi nazionali, aree protette) assemblate sull'unione
    degli estratti ridotti. Un parco che sta in piu' estratti regionali di Geofabrik (Picos de Europa in Asturie,
    Cantabria e Castiglia e Leon; Fuji-Hakone-Izu in piu' prefetture) ha in ognuno solo le vie che ci cadono: da solo
    nessuno ne assembla l'area, mentre Overpass la dava intera."""
    unione = os.path.join(tmp, "unione.osm.pbf")
    subprocess.run(["osmium", "merge", "--overwrite", "--no-progress", *estratti, "-o", unione], check=True)
    elenco = os.path.join(tmp, "spezzate.txt")
    with open(elenco, "w", encoding="utf-8") as f:
        f.writelines(f"r{rid}\n" for rid in sorted(ids))
    complete = os.path.join(tmp, "spezzate.osm.pbf")
    # Codice 1: membri che nessun estratto ha (relazioni figlie fuori dal filtro); l'area si assembla comunque o no.
    result = subprocess.run(["osmium", "getid", "--overwrite", "--no-progress", "-r", "-i", elenco, unione, "-o", complete])
    if result.returncode not in (0, 1) or not os.path.exists(complete):
        raise subprocess.CalledProcessError(result.returncode, result.args)
    os.remove(unione)
    source = os.path.join(tmp, "spezzate.geojsonseq")
    subprocess.run(["osmium", "export", "--overwrite", "--no-progress", "-f", "geojsonseq",
                    "-x", "print_record_separator=false", "-a", "type,id", complete, "-o", source], check=True)
    return source


def distanza_dal_centro(lon, lat, bbox):
    """Distanza del punto dal centro del rettangolo, in gradi con la longitudine scalata sulla latitudine del punto."""
    minx, miny, maxx, maxy = bbox
    return math.hypot((lon - (minx + maxx) / 2) * math.cos(math.radians(lat)), lat - (miny + maxy) / 2)


def vince(lon, lat, regione, bbox, sorelle):
    """Vero se il punto, dentro il rettangolo della regione, le spetta rispetto alle sorelle [(id, bbox)]: le regioni
    sullo stesso confine (le regioni russe sul confine della Russia) con i rettangoli sovrapposti o con un lato in
    comune. Il punto va alla regione che lo contiene con il centro del rettangolo piu' vicino, a parita' all'id piu'
    basso: ogni regione fa lo stesso calcolo, quindi il punto resta in una sola. Il centro piu' vicino lascia i
    capoluoghi nella loro regione meglio della distanza dai lati (Nizhny Novgorod in Volga-Vjatka invece che in Centro,
    Celjabinsk negli Urali europei invece che in Siberia)."""
    mia = (distanza_dal_centro(lon, lat, bbox), regione)
    for sid, (minx, miny, maxx, maxy) in sorelle:
        if minx <= lon <= maxx and miny <= lat <= maxy and (distanza_dal_centro(lon, lat, (minx, miny, maxx, maxy)), sid) < mia:
            return False
    return True


def perimetri_unesco(sources):
    """[(ref:whc, rettangolo, Confine)] delle aree con ref:whc nei geojsonseq: il perimetro di un sito UNESCO
    ("Paris, rives de la Seine", ref:whc=600), sul quale OSM non ripete il tag per ogni monumento (Louvre, Notre-Dame)."""
    out, seen = [], set()
    for source in sources:
        with open(source, encoding="utf-8") as lines:
            for line in lines:
                if '"ref:whc"' not in line and '"heritage"' not in line:
                    continue
                feature = json.loads(line.strip().lstrip("\x1e"))
                props, geometry = feature["properties"], feature["geometry"]
                ref, key = ref_del_sito(props), (props["@type"], props["@id"])
                if ref and geometry["type"] in ("Polygon", "MultiPolygon") and key not in seen:
                    seen.add(key)
                    out.append((ref, rettangolo(anelli(geometry)), Confine(geometry)))
    return out


def ref_del_sito(tags):
    """Numero del sito UNESCO di un perimetro: ref:whc, o ref di sole cifre su un'area protetta con heritage=1 (i
    confini dei siti inglesi, "City of Bath WHS" e Westminster, non hanno ref:whc); "" per i poligoni che non sono il
    sito (CONFINI_NON_DEL_SITO, ZONA_TAMPONE nel nome o nel protection_title)."""
    if tags.get("boundary") in CONFINI_NON_DEL_SITO or any(
            ZONA_TAMPONE.search(str(v)) for k, v in tags.items() if k.startswith(("name", "protection_title"))):
        return ""
    ref = str(tags.get("ref:whc", "")).strip()
    if not ref and tags.get("boundary") == "protected_area" and str(tags.get("heritage")) == "1":
        ref = str(tags.get("ref", "")).strip()
        ref = ref if ref.isdigit() else ""
    return ref


def del_patrimonio(tags):
    """True per un POI che un perimetro UNESCO promuove (TURISMO_DEL_PATRIMONIO; MINORI solo con un nome; RUMORE mai;
    DEL_PATRIMONIO_CON_WIKIDATA solo con wikidata). Senza nome ne' wikidata mai: l'app lo mostrerebbe come "Panorama" o
    "Luogo di culto" (398 dei 2.149 promossi di 15 zone, per lo piu' panorami di Machu Picchu e di Yellowstone)."""
    if any(tags.get(k) in valori for k, valori in RUMORE.items()) or not ("name" in tags or "wikidata" in tags):
        return False
    if "heritage" in tags or tags.get("amenity") == "place_of_worship":
        return True
    if "wikidata" in tags and any(tags.get(k) in valori for k, valori in DEL_PATRIMONIO_CON_WIKIDATA.items()):
        return True
    motivi = [(k, tags[k]) for k in ("tourism", "historic")
              if k in tags and (k == "historic" or tags[k] in TURISMO_DEL_PATRIMONIO)]
    return any(v not in MINORI.get(k, ()) for k, v in motivi) or (bool(motivi) and "name" in tags)


def ref_del_perimetro(tags, lon, lat, perimetri):
    """ref:whc del primo perimetro [(ref, rettangolo, Confine)] che contiene il punto, per un POI del patrimonio
    (del_patrimonio) senza ref:whc proprio, anche a meno di BORDO_METRI dal bordo; altrimenti None."""
    if not perimetri or str(tags.get("ref:whc", "")).strip() or not del_patrimonio(tags):
        return None
    # BORDO_METRI in gradi, con il margine della longitudine fino a 70 gradi di latitudine.
    m = BORDO_METRI / 111_320 * 3
    return next((r for r, (x0, y0, x1, y1), area in perimetri
                 if x0 - m <= lon <= x1 + m and y0 - m <= lat <= y1 + m
                 and (area.dentro(lon, lat) or area.vicino(lon, lat, BORDO_METRI))), None)


def scrivi_xml(sources, bbox, out, relazioni=(), confine=None, sorelle=(), regione=None, siti=()):
    """Scrive gli oggetti di ogni geojsonseq in sources, piu' le relazioni [(id, tag, lon, lat)] di relazioni_non_aree,
    nell'XML di Overpass; ritorna quanti. Con confine (Confine) solo quelli con il punto dentro; con sorelle solo quelli
    che spettano alla regione (vince). Un POI del patrimonio (del_patrimonio) senza ref:whc proprio, con il punto dentro
    un perimetro UNESCO (perimetri_unesco, o siti di perimetri_di_siti), prende il ref:whc del perimetro: generatePoi
    gli da' heritage 2."""
    minx, miny, maxx, maxy = bbox
    seen, fuori, ceduti, promossi = set(), set(), set(), set()
    perimetri = perimetri_unesco(sources) + list(siti)

    def oggetti():
        for source in sources:
            with open(source, encoding="utf-8") as lines:
                for line in lines:
                    line = line.strip().lstrip("\x1e")
                    if not line:
                        continue
                    feature = json.loads(line)
                    props = feature["properties"]
                    yield props.pop("@type"), props.pop("@id"), props, feature["geometry"]
        for rid, tags, lon, lat in relazioni:
            yield "relation", rid, tags, {"type": "Point", "coordinates": [lon, lat]}

    with open(out, "w", encoding="utf-8") as xml:
        xml.write('<?xml version="1.0" encoding="UTF-8"?>\n<osm version="0.6" generator="geofabrik_pois.py">\n')
        for kind, oid, props, geometry in oggetti():
            # osmium export da' una way chiusa sia come linea sia come area: conta una volta.
            if (kind, oid) in seen or not filtro_overpass(kind, props):
                continue
            lon, lat = punto(geometry)
            if not (minx <= lon <= maxx and miny <= lat <= maxy):
                continue
            if confine and not confine.dentro(lon, lat):
                fuori.add((kind, oid))
                continue
            if sorelle and not vince(lon, lat, regione, bbox, sorelle):
                ceduti.add((kind, oid))
                continue
            seen.add((kind, oid))
            ref = ref_del_perimetro(props, lon, lat, perimetri)
            if ref:
                props["ref:whc"] = ref
                promossi.add((kind, oid))
            tags = "".join(f"<tag k={quoteattr(k)} v={quoteattr(str(v))}/>" for k, v in props.items())
            if kind == "node":
                xml.write(f'<node id="{oid}" lat="{lat:.7f}" lon="{lon:.7f}">{tags}</node>\n')
            else:
                xml.write(f'<{kind} id="{oid}"><center lat="{lat:.7f}" lon="{lon:.7f}"/>{tags}</{kind}>\n')
        xml.write("</osm>\n")
    if confine:
        # Una relazione in due estratti conta una volta: fuori solo se non e' entrata da nessuno dei due.
        print(f"-- geofabrik: {len(fuori - seen)} oggetti fuori dal confine scartati", flush=True)
    if sorelle:
        print(f"-- geofabrik: {len(ceduti - seen)} oggetti ceduti alle regioni sorelle", flush=True)
    if perimetri:
        print(f"-- geofabrik: {len(perimetri)} perimetri UNESCO, {len(promossi)} POI promossi", flush=True)
    return len(seen)


def filtra_overpass(paths, bbox, out, confine=None, sorelle=(), regione=None, perimetri=()):
    """Ripiego Overpass: gli oggetti dei file XML di Overpass (chunk di build-region.sh, "out center") nel bbox, con il
    punto dentro il confine e che spettano alla regione (vince), una volta sola, in out; ritorna quanti. Il punto e' il
    nodo o il <center> della way o della relazione: per un'area a C o una via aperta non e' quello di punto(), quindi
    build-region.sh non scrive borderRule e scope e la run dopo rigenera i POI dagli estratti Geofabrik. I perimetri
    UNESCO (perimetri_overpass) promuovono i POI come in scrivi_xml."""
    minx, miny, maxx, maxy = bbox
    seen, fuori, ceduti, promossi = set(), set(), set(), set()
    with open(out, "w", encoding="utf-8") as xml:
        xml.write('<?xml version="1.0" encoding="UTF-8"?>\n<osm version="0.6" generator="geofabrik_pois.py">\n')
        for path in paths:
            for elem in ElementTree.parse(path).getroot():
                if elem.tag not in ("node", "way", "relation") or (elem.tag, elem.get("id")) in seen:
                    continue
                at = elem if elem.tag == "node" else elem.find("center")
                if at is None:
                    continue
                lon, lat = float(at.get("lon")), float(at.get("lat"))
                key = (elem.tag, elem.get("id"))
                if not (minx <= lon <= maxx and miny <= lat <= maxy):
                    continue
                if confine and not confine.dentro(lon, lat):
                    fuori.add(key)
                    continue
                if sorelle and not vince(lon, lat, regione, bbox, sorelle):
                    ceduti.add(key)
                    continue
                seen.add(key)
                ref = ref_del_perimetro({t.get("k"): t.get("v") for t in elem.findall("tag")}, lon, lat, perimetri)
                if ref:
                    ElementTree.SubElement(elem, "tag", k="ref:whc", v=ref)
                    promossi.add(key)
                elem.tail = "\n"
                xml.write(ElementTree.tostring(elem, encoding="unicode"))
        xml.write("</osm>\n")
    if confine:
        print(f"-- overpass: {len(fuori - seen)} oggetti fuori dal confine scartati", flush=True)
    if sorelle:
        print(f"-- overpass: {len(ceduti - seen)} oggetti ceduti alle regioni sorelle", flush=True)
    if perimetri:
        print(f"-- overpass: {len(perimetri)} perimetri UNESCO, {len(promossi)} POI promossi", flush=True)
    return len(seen)


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--bbox", required=True, help="minLon,minLat,maxLon,maxLat")
    parser.add_argument("--iso", help="codice ISO 3166-1 alpha-2 della nazione della regione: se qualche estratto candidato e' suo, si scartano quelli di altri paesi")
    parser.add_argument("--out", required=True)
    parser.add_argument("--cache", help="cartella degli estratti ridotti, condivisa dalle regioni del job")
    parser.add_argument("--overpass", action="append", default=[], metavar="FILE",
                        help="ripiego Overpass (ripetibile): filtra questi file XML di Overpass con bbox, --border e "
                             "--sibling (filtra_overpass) invece di leggere gli estratti Geofabrik")
    parser.add_argument("--perimetri", metavar="FILE",
                        help="con --overpass: way e relazioni con ref:whc di Overpass \"out geom\" (perimetri_overpass)")
    parser.add_argument("--user-agent", default="PocketTravel-pipeline")
    parser.add_argument("--border", help="confine della nazione (Feature GeoJSON di country_border.py): i POI fuori si scartano")
    parser.add_argument("--id", help="id della regione, per --sibling")
    parser.add_argument("--sibling", action="append", default=[], metavar="ID:minLon,minLat,maxLon,maxLat",
                        help="regione sullo stesso confine con il rettangolo sovrapposto (ripetibile): i POI della "
                             "sovrapposizione restano solo nella regione con il centro del rettangolo piu' vicino")
    parser.add_argument("--estratti", metavar="FILE", help="scrive qui gli id degli estratti scelti, in ordine e separati da spazi")
    parser.add_argument("--index", help="index-v1.json locale, usato al posto di quello scaricato in --cache (opzione manuale, non usata da build-region.sh)")
    args = parser.parse_args()
    bbox = tuple(float(v) for v in args.bbox.split(","))
    sorelle = [(sid, tuple(float(v) for v in b.split(","))) for sid, b in (s.split(":", 1) for s in args.sibling)]
    if sorelle and not args.id:
        parser.error("--sibling richiede --id")
    if args.overpass:
        confine = None
        if args.border:
            with open(args.border, encoding="utf-8") as f:
                confine = Confine(json.load(f))
        perimetri = perimetri_overpass(args.perimetri) if args.perimetri else ()
        count = filtra_overpass(args.overpass, bbox, args.out, confine, sorelle, args.id, perimetri)
        print(f"-- overpass: {count} oggetti POI in {args.out}", flush=True)
        return
    if not args.cache:
        parser.error("--cache serve senza --overpass")
    os.makedirs(args.cache, exist_ok=True)

    index_path = args.index or os.path.join(args.cache, "index-v1.json")
    if not os.path.exists(index_path):
        scarica(INDEX_URL, index_path, args.user_agent)
    with open(index_path, encoding="utf-8") as f:
        index = json.load(f)
    completa_geometrie(index, args.cache, args.user_agent)
    confine = None
    if args.border:
        with open(args.border, encoding="utf-8") as f:
            confine = Confine(json.load(f))
    extracts = scegli_estratti(index, bbox, args.iso, confine)
    if not extracts:
        sys.exit("nessun estratto Geofabrik tocca il bbox")
    print(f"-- geofabrik: {len(extracts)} estratti per il bbox: {' '.join(cid for cid, _ in extracts)}", flush=True)
    if args.estratti:
        with open(args.estratti, "w", encoding="utf-8") as f:
            f.write(" ".join(sorted(cid for cid, _ in extracts)) + "\n")

    ridotti = estratti_ridotti(extracts, args.cache, args.user_agent)
    with tempfile.TemporaryDirectory() as tmp:
        sources, relazioni, ad_area, esportate, siti = [], [], set(), set(), []
        for (cid, _), reduced in zip(extracts, ridotti):
            # Prima il ritaglio sul bbox: San Marino esporterebbe altrimenti tutto il nord-est d'Italia. "types=any":
            # complete anche le relazioni non multipolygon che escono dal bbox (parchi nazionali type=boundary, siti
            # type=site), come le vede Overpass; l'estratto ridotto ha solo le relazioni dei POI, niente confini.
            clipped = os.path.join(tmp, f"{nome_file(cid)}.osm.pbf")
            subprocess.run(["osmium", "extract", "--overwrite", "--no-progress", "-s", "smart", "-S", "types=any",
                            "-b", ",".join(str(v) for v in bbox), reduced, "-o", clipped], check=True)
            if args.border:
                # Poi sul confine della nazione: il rettangolo di San Marino o dell'Ungheria comprende anche l'Italia o
                # Vienna. Le vie e le relazioni a cavallo restano intere (strategia smart, come sopra), con i membri
                # lontani delle relazioni lunghe: scrivi_xml tiene solo gli oggetti con il punto dentro (Confine).
                inside = os.path.join(tmp, f"{nome_file(cid)}-confine.osm.pbf")
                subprocess.run(["osmium", "extract", "--overwrite", "--no-progress", "-s", "smart", "-S", "types=any",
                                "-p", args.border, clipped, "-o", inside], check=True)
                clipped = inside
            source = os.path.join(tmp, f"{nome_file(cid)}.geojsonseq")
            subprocess.run(["osmium", "export", "--overwrite", "--no-progress", "-f", "geojsonseq",
                            "-x", "print_record_separator=false", "-a", "type,id", clipped, "-o", source], check=True)
            sources.append(source)
            non_aree, aree = relazioni_non_aree(clipped, tmp, nome_file(cid))
            relazioni += non_aree
            ad_area |= aree
            esportate |= relazioni_esportate(source)
            siti += perimetri_di_siti(clipped, tmp, nome_file(cid))
        spezzate = ad_area - esportate
        if spezzate and len(ridotti) > 1:
            print(f"-- geofabrik: {len(spezzate)} relazioni senza area negli estratti, le assemblo dall'unione", flush=True)
            sources.append(esporta_relazioni_spezzate(spezzate, ridotti, tmp))
        count = scrivi_xml(sources, bbox, args.out, relazioni, confine, sorelle, args.id, siti)
    # Nessun oggetto e' quasi certamente un errore (formato di osmium cambiato, filtro sbagliato): meglio Overpass.
    if count == 0:
        sys.exit("nessun oggetto POI dagli estratti Geofabrik")
    print(f"-- geofabrik: {count} oggetti POI in {args.out}", flush=True)


if __name__ == "__main__":
    main()
