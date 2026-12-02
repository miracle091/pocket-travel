#!/usr/bin/env python3
"""Test delle funzioni shell di lib.sh usate da build-region.sh: without_empty_tiles (tile .rd5 vuote registrate in
routing.emptyTiles, escluse dal confronto con il catalogo pubblicato, cosi' una regione invariata non si rigenera a
ogni run), lost_extracts (estratti Geofabrik non piu' scelti), e del blocco di build-region.sh che avvisa di questi
estratti. Richiede bash e jq.

Uso: python test_build_shell_helpers.py
"""
import json
import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

import shell_fixtures as fx

LIB = (fx.REPO / "tools/data-pipeline/scripts/lib.sh").as_posix()
CLIP = "-8.9,-18.95,-7.3,-18.2 0.1"


def tile(name, source_size):
    return {"name": name, "sourceKey": f"{source_size} {CLIP}"}


@unittest.skipUnless(fx.BASH and shutil.which("jq"), "servono bash e jq")
class WithoutEmptyTilesTest(unittest.TestCase):
    def filtered(self, expected, published_regions, region_id="r1"):
        with tempfile.TemporaryDirectory() as d:
            manifest = Path(d) / "manifest.json"
            manifest.write_text(json.dumps({"regions": published_regions}), encoding="utf-8")
            proc = subprocess.run([fx.BASH, "-c", f'source "{LIB}"; without_empty_tiles "{manifest.as_posix()}" "$1"', "_", region_id],
                                  input=json.dumps(expected), capture_output=True, text=True)
        self.assertEqual(0, proc.returncode, proc.stderr)
        return json.loads(proc.stdout)

    def test_tile_vuota_con_la_stessa_sorgente_esce_dal_confronto(self):
        published = [{"regionId": "r1", "routing": {"files": [], "emptyTiles": [tile("E5_N0.rd5", 100)]}}]
        self.assertEqual([tile("E0_N0.rd5", 50)], self.filtered([tile("E0_N0.rd5", 50), tile("E5_N0.rd5", 100)], published))

    def test_tile_vuota_con_la_sorgente_cambiata_resta(self):
        published = [{"regionId": "r1", "routing": {"emptyTiles": [tile("E5_N0.rd5", 100)]}}]
        expected = [tile("E5_N0.rd5", 101)]
        self.assertEqual(expected, self.filtered(expected, published))

    def test_tile_vuota_con_un_altro_ritaglio_resta(self):
        published = [{"regionId": "r1", "routing": {"emptyTiles": [{"name": "E5_N0.rd5", "sourceKey": "100 0,0,1,1 0.1"}]}}]
        expected = [tile("E5_N0.rd5", 100)]
        self.assertEqual(expected, self.filtered(expected, published))

    def test_senza_tile_vuote_pubblicate_o_di_un_altra_regione_non_cambia(self):
        expected = [tile("E0_N0.rd5", 50)]
        self.assertEqual(expected, self.filtered(expected, [{"regionId": "r1", "routing": {"files": []}}]))
        self.assertEqual(expected, self.filtered(expected, [{"regionId": "r2", "routing": {"emptyTiles": [tile("E0_N0.rd5", 50)]}}]))
        self.assertEqual(expected, self.filtered(expected, []))


@unittest.skipUnless(fx.BASH, "serve bash")
class WikiPageUrlTest(unittest.TestCase):
    def url(self, title):
        proc = subprocess.run([fx.BASH, "-c", f'source "{LIB}"; wiki_page_url en.wikivoyage.org "$(cat)"'],
                              input=title.encode("utf-8"), capture_output=True)
        self.assertEqual(0, proc.returncode, proc.stderr)
        return proc.stdout.decode("utf-8").strip()

    def test_spazi_e_lettere_accentate(self):
        self.assertEqual("https://en.wikivoyage.org/wiki/Palau_(stato)", self.url("Palau (stato)"))
        self.assertEqual("https://en.wikivoyage.org/wiki/Île-de-France", self.url("Île-de-France"))

    def test_caratteri_che_rompono_l_url(self):
        self.assertEqual("https://en.wikivoyage.org/wiki/A%3FB%23C%25D%22E%5EF%7CG", self.url('A?B#C%D"E^F|G'))
        self.assertEqual("https://en.wikivoyage.org/wiki/X%5CY", self.url("X" + chr(92) + "Y"))


@unittest.skipUnless(fx.BASH, "serve bash")
class LostExtractsTest(unittest.TestCase):
    def lost(self, published, chosen):
        # Con le opzioni di build-region.sh: la funzione non deve far uscire lo script.
        proc = subprocess.run([fx.BASH, "-c", f'set -euo pipefail; source "{LIB}"; lost_extracts "$1" "$2"', "_", published, chosen],
                              capture_output=True, text=True)
        self.assertEqual(0, proc.returncode, proc.stderr)
        return proc.stdout.strip()

    def test_estratti_pubblicati_che_mancano_dalla_scelta(self):
        self.assertEqual("northwestern-fed-district",
                         self.lost("central-fed-district northwestern-fed-district", "central-fed-district volga-fed-district"))
        self.assertEqual("a us/alaska", self.lost("a b us/alaska", "b"))

    def test_un_id_contenuto_in_un_altro_non_basta(self):
        self.assertEqual("guinea", self.lost("guinea", "guinea-bissau equatorial-guinea"))

    def test_niente_da_segnalare(self):
        self.assertEqual("", self.lost("a b", "b a c"))
        # Voci pubblicate senza poi.extracts.
        self.assertEqual("", self.lost("", "a"))


@unittest.skipUnless(fx.BASH and shutil.which("jq"), "servono bash e jq")
class LostExtractsWarningTest(unittest.TestCase):
    """Il blocco vero di build-region.sh, con osmium e geofabrik_pois.py finti."""
    OLD = {"poi": {"extracts": "central-fed-district northwestern-fed-district"}}

    def run_block(self, published, chosen, lost_file="lost.tsv", fails=False):
        source = (fx.REPO / "tools/data-pipeline/scripts/build-region.sh").read_text(encoding="utf-8")
        start = source.index('GEOFABRIK_XML=""\n')
        block = source[start:source.index('echo "-- risolvo segmenti .rd5', start)]
        with tempfile.TemporaryDirectory() as d:
            # Come geofabrik_pois.py: scrive gli estratti scelti nel file di --estratti, su Windows con \r\n.
            write = "return 1" if fails else 'printf "%s\\r\\n" "$CHOSEN" > "$out"'
            script = fx.write(Path(d) / "block.sh", f"""set -euo pipefail
source "{LIB}"
osmium() {{ :; }}
python3() {{
  local out=""
  while [ $# -gt 0 ]; do [ "$1" != --estratti ] || out="$2"; shift; done
  {write}
}}
REGION_ID=r1 REGION_ISO=ru MIN_LON=1 MIN_LAT=2 MAX_LON=3 MAX_LAT=4
BORDER_CHECKED=true BORDER_FILE="" POI_SCOPE="" SCRIPT_DIR=x WORKDIR=. GEOFABRIK_POI=true
{block}
echo "POI_EXTRACTS=[$POI_EXTRACTS] XML=[$GEOFABRIK_XML]"
""")
            env = {k: v for k, v in os.environ.items() if k not in ("LOST_EXTRACTS_FILE", "GEOFABRIK_CACHE")}
            env.update(CHOSEN=chosen, PUBLISHED_REGION=json.dumps(published) if published else "")
            if lost_file:
                env["LOST_EXTRACTS_FILE"] = lost_file
            proc = subprocess.run([fx.BASH, script.as_posix()], cwd=d, env=env, capture_output=True, text=True, encoding="utf-8")
            self.assertEqual(0, proc.returncode, proc.stderr)
            lost = Path(d) / "lost.tsv"
            return proc.stdout, lost.read_text(encoding="utf-8") if lost.exists() else ""

    def test_estratto_perso_avvisa_e_finisce_nel_riepilogo(self):
        out, lost = self.run_block(self.OLD, "central-fed-district volga-fed-district")

        self.assertIn("::warning::r1: estratti Geofabrik usati per i POI pubblicati e non piu' scelti: northwestern-fed-district "
                      "(ora: central-fed-district volga-fed-district)", out)
        self.assertIn("POI_EXTRACTS=[central-fed-district volga-fed-district] XML=[./poi-geofabrik.osm.xml]", out)
        self.assertEqual("r1\tnorthwestern-fed-district\n", lost)

    def test_senza_riepilogo_o_se_non_si_scrive_la_regione_va_avanti(self):
        for lost_file in (None, "cartella-che-non-esiste/lost.tsv"):
            out, lost = self.run_block(self.OLD, "central-fed-district", lost_file)

            self.assertIn("::warning::r1:", out)
            self.assertIn("POI_EXTRACTS=[central-fed-district]", out)
            self.assertEqual("", lost)

    def test_niente_avviso_se_non_manca_niente(self):
        for published in (self.OLD, {"poi": {}}, None):
            out, lost = self.run_block(published, "central-fed-district northwestern-fed-district")

            self.assertNotIn("::warning::", out)
            self.assertIn("POI_EXTRACTS=[central-fed-district northwestern-fed-district]", out)
            self.assertEqual("", lost)

    def test_con_overpass_resta_l_elenco_pubblicato(self):
        out, lost = self.run_block(self.OLD, "", fails=True)

        self.assertIn("::warning::estratti Geofabrik non usabili per r1", out)
        self.assertIn("POI_EXTRACTS=[central-fed-district northwestern-fed-district] XML=[]", out)
        self.assertEqual("", lost)


if __name__ == "__main__":
    unittest.main()
