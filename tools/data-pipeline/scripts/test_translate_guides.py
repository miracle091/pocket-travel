#!/usr/bin/env python3
"""Test di translate_guides.py senza rete e senza modello: scelta delle sezioni da tradurre, tetto di tempo, sezioni
gia' in cache, titoli, lettura dei database e file delle traduzioni. Il motore CTranslate2 non viene mai caricato: il
Translator usa una cache gia' piena o un _run sostituito.

Uso: python test_translate_guides.py
"""
import contextlib
import io
import json
import sqlite3
import tempfile
import time
import unittest
from pathlib import Path
from unittest import mock

import translate_guides as tg


class FakeTranslator(tg.ts.Translator):
    """Traduce ogni frase come "IT:<frase>" senza modello, contando le chiamate."""

    def __init__(self, directory, src="en", tgt="it"):
        super().__init__(src, tgt, directory)
        self.calls = []

    def _run(self, sentences):
        self.calls.append(list(sentences))
        for s in sentences:
            self.cache[self._key(s)] = f"IT:{s}"
        return [f"IT:{s}" for s in sentences]


def rows(owner, category, *bodies, url="https://en.wikivoyage.org/wiki/X"):
    return [(owner, category, f"{category} {i}", b, url) for i, b in enumerate(bodies)]


class PickSectionsTest(unittest.TestCase):
    def test_sceglie_assente_povera_e_molto_piu_corta(self):
        it = tg.group(rows("a", "SALUTE", "x" * 100) + rows("a", "CIBO_BEVANDE", "y" * 600) + rows("a", "ALLOGGIO", "z" * 900))
        en = tg.group(rows("a", "SALUTE", "e" * 200) + rows("a", "CIBO_BEVANDE", "e" * 1300) + rows("a", "ALLOGGIO", "e" * 1000)
                      + rows("a", "SICUREZZA", "e" * 50))
        picks = tg.pick_sections(it, en, {"a": "a"})
        self.assertEqual([("a", "CIBO_BEVANDE"), ("a", "SALUTE"), ("a", "SICUREZZA")], [(p[0], p[1]) for p in picks])

    def test_confronta_il_testo_dell_intera_categoria(self):
        it = tg.group(rows("a", "SALUTE", "x" * 400, "x" * 400))
        en = tg.group(rows("a", "SALUTE", "e" * 700, "e" * 700))
        self.assertEqual([], tg.pick_sections(it, en, {"a": "a"}))

    def test_fatti_rapidi_mai_tradotti(self):
        en = tg.group(rows("a", "FATTI_RAPIDI", "e" * 500))
        self.assertEqual([], tg.pick_sections({}, en, {"a": "a"}))

    def test_frasi_utili_tradotte_solo_senza_elenco_di_frasi(self):
        prose = "French is the main language, though many people in rural areas have strong accents. " * 4
        phrases = prose + "\n\nSome common phrases:\n• Hello - Talofa (tah-low-fah)\n• Please - Fa'amolemole\n• Thank you - Fa'afetai"
        en = tg.group(rows("a", "FRASI_UTILI", prose) + rows("b", "FRASI_UTILI", phrases))
        self.assertEqual([("a", "FRASI_UTILI")], [(p[0], p[1]) for p in tg.pick_sections({}, en, {"a": "a", "b": "b"})])

    def test_solo_proprietari_italiani_con_omologo(self):
        en = tg.group(rows("Venice", "COSA_VEDERE", "e" * 500) + rows("Londra", "COSA_VEDERE", "e" * 500))
        picks = tg.pick_sections({}, en, {"Venezia": "Venice", "Roma": "Rome"})
        self.assertEqual([("Venezia", "COSA_VEDERE")], [(p[0], p[1]) for p in picks])

    def test_sezione_italiana_che_viene_dalla_pagina_inglese_vale_assente(self):
        it = tg.group(rows("siberia", "SALUTE", "e" * 900, url="https://en.wikivoyage.org/wiki/Siberia"), drop_url_prefix="https://en.")
        en = tg.group(rows("siberia", "SALUTE", "e" * 900))
        self.assertEqual(1, len(tg.pick_sections(it, en, {"siberia": "siberia"})))


class TravelAdviceTest(unittest.TestCase):
    GC = "https://travel.gc.ca/destinations/it"

    def test_solo_le_sezioni_di_travel_gc_ca_anche_se_la_guida_italiana_e_ricca(self):
        en = tg.group(rows("a", "SICUREZZA", "Stay safe.") + rows("a", "SICUREZZA", "Crime occurs.", url=self.GC)
                      + rows("a", "SALUTE", "Drink water.", url=self.GC) + rows("b", "SALUTE", "Ok.", url=self.GC))
        picks = tg.pick_travel_advice(en, {"a": "a"})
        self.assertEqual([("a", "SALUTE", ["Drink water."]), ("a", "SICUREZZA", ["Crime occurs."])],
                         [(p[0], p[1], [r[1] for r in p[2]]) for p in picks])

    def test_le_sezioni_per_una_sola_nazionalita_non_si_traducono(self):
        en = tg.group(rows("a", "SICUREZZA", "Crime occurs.", url=self.GC)
                      + rows("a", "DOGANE", "Canadian passport.", url=self.GC + "#for-nationality=CA")
                      + rows("a", "SICUREZZA", "Call Ottawa.", url=self.GC + "#for-nationality=CA"))
        picks = tg.pick_travel_advice(en, {"a": "a"})
        self.assertEqual([("a", "SICUREZZA", ["Crime occurs."])], [(p[0], p[1], [r[1] for r in p[2]]) for p in picks])

    def test_titoli_fissi(self):
        with tempfile.TemporaryDirectory() as d:
            t = FakeTranslator(d)
            picks = [("a", "SALUTE", [("Health (Government of Canada)", "Drink water.", self.GC)])]
            result, _ = tg.translate_picks(picks, t, time.time() + 60)
        self.assertEqual([("Salute (Governo del Canada)", "IT:Drink water.", self.GC)], result[("a", "SALUTE")])

    def test_le_correzioni_prevalgono_sulla_cache(self):
        with tempfile.TemporaryDirectory() as d:
            t = FakeTranslator(d)
            t.cache[t._key("Petty crime occurs.")] = "Il crimine di Petty si verifica."
            path = Path(d) / "correzioni.tsv"
            path.write_text("# inglese<TAB>italiano\nPetty crime occurs.\tSi verificano piccoli reati.\n", encoding="utf-8")
            tg.load_corrections(t, path)
            self.assertEqual(["Si verificano piccoli reati."], t.translate_many(["Petty crime occurs."]))
            self.assertEqual([], t.calls)

    def test_correzioni_con_bom_e_righe_vuote_e_errore_chiaro_se_manca_il_tab(self):
        with tempfile.TemporaryDirectory() as d:
            t = FakeTranslator(d)
            path = Path(d) / "correzioni.tsv"
            path.write_text("﻿# commento\n\n  \nCrime\tCriminalità\n", encoding="utf-8")
            tg.load_corrections(t, path)
            self.assertEqual(["Criminalità"], t.translate_many(["Crime"]))
            path.write_text("Crime Criminalità\n", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "riga 1"):
                tg.load_corrections(t, path)

    def test_il_file_delle_correzioni_del_repository_e_valido(self):
        with tempfile.TemporaryDirectory() as d:
            t = FakeTranslator(d)
            tg.load_corrections(t, tg.CORRECTIONS)
        self.assertGreater(len(t.trusted), 200)
        for line in tg.CORRECTIONS.read_text(encoding="utf-8").splitlines():
            if line and not line.startswith("#"):
                en, it = line.split("\t")
                # una sola frase per riga, altrimenti la chiave non corrisponde mai a una frase del testo
                self.assertEqual([en], tg.ts.SENTENCE_SPLIT.split(en))
                self.assertEqual((en.strip(), it.strip()), (en, it))

    def test_correzione_con_numeri_scritti_in_altro_modo_non_e_scartata(self):
        with tempfile.TemporaryDirectory() as d:
            t = FakeTranslator(d)
            path = Path(d) / "correzioni.tsv"
            path.write_text("Shops open 8AM-10PM.\tI negozi aprono dalle 8 alle 22.\n", encoding="utf-8")
            tg.load_corrections(t, path)
            self.assertEqual(["I negozi aprono dalle 8 alle 22."], t.translate_many(["Shops open 8AM-10PM."]))


class TranslatePicksTest(unittest.TestCase):
    def _picks(self, *specs):
        return [(owner, "SALUTE", [("Safety tips", body, "https://en.wikivoyage.org/wiki/X")]) for owner, body in specs]

    def test_traduce_titoli_e_corpi_con_marcatori(self):
        with tempfile.TemporaryDirectory() as d:
            t = FakeTranslator(d)
            result, pending = tg.translate_picks(self._picks(("a", "Water is safe.\n▸ Tips\n• Boil it.")), t, time.time() + 60)
        self.assertEqual([], pending)
        self.assertEqual({("a", "SALUTE"): [("IT:Safety tips", "IT:Water is safe.\n▸ IT:Tips\n• IT:Boil it.",
                                             "https://en.wikivoyage.org/wiki/X")]}, result)

    def test_tempo_finito_rimanda_le_nuove_ma_include_quelle_in_cache(self):
        with tempfile.TemporaryDirectory() as d:
            t = FakeTranslator(d)
            for sentence in ("Cached text.", "Safety tips"):
                t.cache[t._key(sentence)] = f"IT:{sentence}"
            result, pending = tg.translate_picks(self._picks(("a", "Cached text."), ("b", "Brand new text.")), t, time.time() - 1)
        self.assertEqual([("a", "SALUTE")], list(result))
        self.assertEqual(["b"], [p[0] for p in pending])
        self.assertEqual([], t.calls)

    def test_tempo_finito_tra_un_lotto_e_l_altro(self):
        clock = [0]

        class SlowTranslator(FakeTranslator):
            def _run(self, sentences):
                clock[0] += 100  # ogni chiamata al modello "dura" 100 secondi
                return super()._run(sentences)

        with tempfile.TemporaryDirectory() as d, mock.patch.object(tg.time, "time", lambda: clock[0]),                 mock.patch.object(tg, "CHUNK_CHARS", 1):
            result, pending = tg.translate_picks(self._picks(("a", "Alpha."), ("b", "Beta.")), SlowTranslator(d), 50)
        self.assertEqual([("a", "SALUTE")], list(result))
        self.assertEqual(["b"], [p[0] for p in pending])

    def test_priorita_i_piu_pesanti_per_primi(self):
        with tempfile.TemporaryDirectory() as d, mock.patch.object(tg, "CHUNK_CHARS", 1):
            t = FakeTranslator(d)
            tg.translate_picks(self._picks(("piccola", "Small."), ("grande", "Big.")), t, time.time() + 60, {"grande": 1000000})
        self.assertIn("Big.", t.calls[0])
        self.assertNotIn("Small.", t.calls[0])

    def test_frase_sospetta_scarta_l_intera_categoria(self):
        with tempfile.TemporaryDirectory() as d:
            t = FakeTranslator(d)
            t.cache[t._key("Open at 9.")] = "Aperto alle 10."
            t.cache[t._key("Stay safe")] = "Sicurezza"
            picks = [("a", "SALUTE", [("Stay safe", "Open at 9.", "u"), ("Stay safe", "Fine.", "u")])]
            result, pending = tg.translate_picks(picks, t, time.time() + 60)
        self.assertEqual({}, result)

    def test_titoli_uguali_dopo_la_traduzione_tengono_l_originale(self):
        with tempfile.TemporaryDirectory() as d:
            t = FakeTranslator(d)
            t.cache[t._key("Sights")] = "Vedere"
            t.cache[t._key("Look")] = "Vedere"
            picks = [("a", "COSA_VEDERE", [("Sights", "Text one.", "u"), ("Look", "Text two.", "u")])]
            t.cache[t._key("Text one.")] = "Testo uno."
            t.cache[t._key("Text two.")] = "Testo due."
            result, _ = tg.translate_picks(picks, t, time.time() + 60)
        self.assertEqual(["Vedere", "Look"], [r[0] for r in result[("a", "COSA_VEDERE")]])


class DatabaseTest(unittest.TestCase):
    def _db(self, directory, name, table, owner_column, data):
        path = Path(directory) / name
        con = sqlite3.connect(path)
        con.execute(f"CREATE TABLE {table} ({owner_column} TEXT, category TEXT, title TEXT, body TEXT, sourceUrl TEXT, population INTEGER)")
        con.executemany(f"INSERT INTO {table} VALUES (?, ?, ?, ?, ?, ?)", data)
        con.commit()
        con.close()
        return path

    def test_read_rows_tabella_assente(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "vuoto.db"
            sqlite3.connect(path).close()
            self.assertEqual([], tg.read_rows(path, "guide_sections", "regionId"))

    def test_database_assente_non_viene_creato(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "manca.db"
            with self.assertRaises(SystemExit) as stop:
                tg.read_rows(path, "guide_sections", "regionId")
            self.assertIn("assente", str(stop.exception.code))
            self.assertFalse(path.exists())

    def test_lettura_in_sola_lettura(self):
        with tempfile.TemporaryDirectory() as d:
            path = self._db(d, "a b.db", "guide_sections", "regionId", [("r", "SEE", "t", "b", "u", None)])
            self.assertEqual([("r", "SEE", "t", "b", "u")], tg.read_rows(path, "guide_sections", "regionId"))
            con = tg.open_readonly(path)
            with self.assertRaises(sqlite3.OperationalError):
                con.execute("DELETE FROM guide_sections")
            con.close()

    def test_main_guide_traduce_solo_i_consigli_del_governo_canadese(self):
        gc = "https://travel.gc.ca/destinations/it"
        with tempfile.TemporaryDirectory() as d:
            it = self._db(d, "it.db", "guide_sections", "regionId", [("a", "SALUTE", "Salute", "Poco.", "https://it.wikivoyage.org/wiki/A", None)])
            en = self._db(d, "en.db", "guide_sections", "regionId", [("a", "SALUTE", "Stay healthy", "Drink water.", "https://en.wikivoyage.org/wiki/A", None),
                                                                      ("a", "SALUTE", "Health (Government of Canada)", "Malaria occurs.", gc, None),
                                                                      ("a", "FATTI_RAPIDI", "Quick facts", "Language: x", "https://en.wikivoyage.org/wiki/A", None)])
            overlay = Path(d) / "tradotte.jsonl"
            with mock.patch.object(tg, "Ct2Translator", lambda src, tgt, cache_dir, model_dir: FakeTranslator(cache_dir, src, tgt)):
                tg.main(["guides", str(it), str(en), str(overlay), "--cache-dir", d, "--model-dir", d])
            lines = [json.loads(line) for line in overlay.read_text(encoding="utf-8").splitlines()]
        self.assertEqual([{"owner": "a", "category": "SALUTE", "model": "Helsinki-NLP/opus-mt-tc-big-en-it",
                           "sections": [{"title": "Salute (Governo del Canada)", "body": "IT:Malaria occurs.", "sourceUrl": gc}]}], lines)

    def test_main_guide_le_sezioni_di_wikipedia_non_si_traducono(self):
        with tempfile.TemporaryDirectory() as d:
            it = self._db(d, "it.db", "guide_sections", "regionId", [("a", "SALUTE", "Salute", "Bere acqua.", "https://it.wikivoyage.org/wiki/A", None)])
            en = self._db(d, "en.db", "guide_sections", "regionId", [("a", "CIBO_BEVANDE", "Cuisine", "Rice is the staple.", "https://en.wikipedia.org/wiki/A", None)])
            overlay = Path(d) / "tradotte.jsonl"
            # anche con il confronto delle sezioni di Wikivoyage acceso: CIBO_BEVANDE, assente in italiano, non si traduce
            with mock.patch.object(tg, "WIKIVOYAGE_SECTIONS", True), \
                    mock.patch.object(tg, "Ct2Translator", side_effect=AssertionError("modello caricato")):
                tg.main(["guides", str(it), str(en), str(overlay), "--cache-dir", d, "--model-dir", d])
            self.assertEqual("", overlay.read_text(encoding="utf-8"))

    def test_main_guide_inglesi_dall_italiano_spente_senza_caricare_il_modello(self):
        with tempfile.TemporaryDirectory() as d:
            en = self._db(d, "en.db", "guide_sections", "regionId", [("a", "SALUTE", "Health", "Little.", "https://en.wikivoyage.org/wiki/A", None)])
            it = self._db(d, "it.db", "guide_sections", "regionId", [("a", "SALUTE", "Salute", "Bere acqua.", "https://it.wikivoyage.org/wiki/A", None)])
            overlay = Path(d) / "tradotte.jsonl"
            with mock.patch.object(tg, "Ct2Translator", side_effect=AssertionError("modello caricato")):
                tg.main(["guides", str(en), str(it), str(overlay), "--cache-dir", d, "--model-dir", d, "--from", "it"])
            self.assertEqual("", overlay.read_text(encoding="utf-8"))

    def test_other_titles_usa_cache_e_ripiega_sul_titolo_uguale(self):
        with tempfile.TemporaryDirectory() as d:
            (Path(d) / "city-titles.it-en.jsonl").write_text(json.dumps({"own": "Venezia", "other": "Venice"}) + "\n", encoding="utf-8")
            with mock.patch.object(tg.city_population, "wikibase_items", side_effect=OSError("rete")):
                mapping = tg.other_titles({"Venezia", "Rimini", "Roma"}, {"Venice", "Rimini"}, "it", "en", d)
        self.assertEqual({"Venezia": "Venice", "Rimini": "Rimini"}, mapping)


class OverlayTest(unittest.TestCase):
    def test_overlay_in_utf8_ordinato_per_proprietario_e_categoria(self):
        translated = {("b", "SALUTE"): [("Salute", "Bere l'acqua è sicuro.", "u2")],
                      ("a", "TRASPORTI"): [("Città", "Autobus.", "u1"), ("Treni", "Ogni ora.", "u3")]}
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "overlay.jsonl"
            tg.write_overlay(path, translated, "Helsinki-NLP/opus-mt-tc-big-en-it")
            raw = path.read_text(encoding="utf-8")
        lines = [json.loads(line) for line in raw.splitlines()]
        self.assertEqual(["a", "b"], [l["owner"] for l in lines])
        self.assertEqual({"Helsinki-NLP/opus-mt-tc-big-en-it"}, {l["model"] for l in lines})  # chi ha tradotto, per l'AI Act e la licenza Gemma
        self.assertIn("è sicuro", raw)           # non escapato
        self.assertEqual([{"title": "Città", "body": "Autobus.", "sourceUrl": "u1"},
                          {"title": "Treni", "body": "Ogni ora.", "sourceUrl": "u3"}], lines[0]["sections"])

    def test_overlay_vuoto_e_un_file_vuoto(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "overlay.jsonl"
            tg.write_overlay(path, {}, "m")
            self.assertEqual("", path.read_text(encoding="utf-8"))


class Ct2DecodeTest(unittest.TestCase):
    def test_decodifica_la_prima_ipotesi_di_ogni_frase(self):
        with tempfile.TemporaryDirectory() as d:
            t = tg.Ct2Translator("en", "it", Path(d) / "nuova" / "cache", d)
            self.assertTrue((Path(d) / "nuova" / "cache").is_dir())   # la cartella della cache viene creata
            self.assertEqual(64, t.batch)
            t.tokenizer = mock.Mock(encode=lambda s, out_type=str: s.split())
            t.target = mock.Mock(decode=lambda tokens: " ".join(tokens).upper())
            seen = []

            def translate_batch(batch, **kwargs):
                seen.append((batch, kwargs))
                return [mock.Mock(hypotheses=[b[:-1], ["scartata"]]) for b in batch]

            t.model = mock.Mock(translate_batch=translate_batch)
            result = t._decode(["hello world", "good day"])
        self.assertEqual(["HELLO WORLD", "GOOD DAY"], result)
        self.assertEqual([["hello", "world", "</s>"], ["good", "day", "</s>"]], seen[0][0])
        self.assertEqual(4, seen[0][1]["beam_size"])


class MainEdgeTest(unittest.TestCase):
    def _db(self, directory, name, data):
        path = Path(directory) / name
        con = sqlite3.connect(path)
        con.execute("CREATE TABLE guide_sections (regionId TEXT, category TEXT, title TEXT, body TEXT, sourceUrl TEXT)")
        con.executemany("INSERT INTO guide_sections VALUES (?, ?, ?, ?, ?)", data)
        con.commit()
        con.close()
        return path

    def test_marcatore_creato_solo_se_la_cache_cresce(self):
        gc = "https://travel.gc.ca/destinations/it"
        data = [("a", "SALUTE", "Health (Government of Canada)", "Malaria occurs.", gc)]
        with tempfile.TemporaryDirectory() as d:
            it = self._db(d, "it.db", [("a", "SALUTE", "Salute", "Poco.", "https://it.wikivoyage.org/wiki/A")])
            en = self._db(d, "en.db", data)
            marker = Path(d) / "grown"
            argv = ["guides", str(it), str(en), str(Path(d) / "o.jsonl"), "--cache-dir", d, "--model-dir", d]
            def factory(src, tgt, cache_dir, model_dir, preloaded=[False]):
                translator = FakeTranslator(cache_dir, src, tgt)
                if preloaded[0]:  # seconda esecuzione: la frase e' gia' nella cache del traduttore
                    for sentence in ("Malaria occurs.", "Health (Government of Canada)"):
                        translator.cache[translator._key(sentence)] = "IT:" + sentence
                return translator

            with mock.patch.object(tg, "Ct2Translator", factory), mock.patch.dict("os.environ", {"TRANSLATE_GROWN_MARKER": str(marker)}):
                tg.main(argv)
                first = marker.exists()
                marker.unlink()
                factory.__defaults__[0][0] = True
                tg.main(argv)
                second = marker.exists()
        self.assertTrue(first)
        self.assertFalse(second)

    def test_niente_da_tradurre_scrive_un_overlay_vuoto_senza_modello(self):
        with tempfile.TemporaryDirectory() as d:
            it = self._db(d, "it.db", [("a", "SALUTE", "Salute", "Poco.", "https://it.wikivoyage.org/wiki/A")])
            en = self._db(d, "en.db", [("b", "SALUTE", "Health", "Altro.", "https://en.wikivoyage.org/wiki/B")])
            overlay = Path(d) / "o.jsonl"
            with mock.patch.object(tg, "Ct2Translator", side_effect=AssertionError("modello caricato")):
                self.assertEqual(0, tg.main(["guides", str(it), str(en), str(overlay), "--cache-dir", d, "--model-dir", d]))
            self.assertEqual("", overlay.read_text(encoding="utf-8"))


class OtherTitlesWikidataTest(unittest.TestCase):
    def test_titoli_da_wikidata_scritti_in_cache_e_filtrati_su_quelli_esistenti(self):
        entities = {"entities": {"Q1": {"sitelinks": {"enwikivoyage": {"title": "Venice"}}},
                                 "Q2": {"sitelinks": {}}}}
        with tempfile.TemporaryDirectory() as d:
            with mock.patch.object(tg.city_population, "wikibase_items", return_value={"Venezia": "Q1", "Roma": "Q2"}), \
                    mock.patch.object(tg.city_population, "get_json", return_value=entities), mock.patch("time.sleep"):
                mapping = tg.other_titles({"Venezia", "Roma"}, {"Venice", "Roma"}, "it", "en", d)
            cached = (Path(d) / "city-titles.it-en.jsonl").read_text(encoding="utf-8")
        self.assertEqual({"Venezia": "Venice", "Roma": "Roma"}, mapping)   # Roma: senza link, titolo uguale
        self.assertEqual({"own": "Venezia", "other": "Venice"}, json.loads(cached.strip()))

    def test_titolo_tradotto_ma_assente_dall_altra_guida_si_scarta(self):
        with tempfile.TemporaryDirectory() as d:
            (Path(d) / "city-titles.it-en.jsonl").write_text(json.dumps({"own": "Venezia", "other": "Venice"}) + "\n", encoding="utf-8")
            with mock.patch.object(tg.city_population, "wikibase_items", return_value={}):
                self.assertEqual({}, tg.other_titles({"Venezia"}, {"Rimini"}, "it", "en", d))


GC = "https://travel.gc.ca/destinations/x"


class FakeChat:
    """Modello finto: [answer](testo, temperatura, seme); tiene i testi ricevuti."""

    def __init__(self, answer):
        self.answer, self.prompts = answer, []

    def __call__(self, text, temperature=0, seed=0):
        self.prompts.append(text)
        return self.answer(text, temperature, seed)


def numbered_italian(text, *_):
    """Risposta a righe numerate: ogni riga [n] diventa "[n] Italiano <riga>"."""
    return "\n".join(f"[{m.group(1)}] Italiano {m.group(2)}" for line in text.splitlines() if (m := tg.NUMBERED.match(line)))


class ParagraphStoreTest(unittest.TestCase):
    def test_overlay_per_paragrafo_con_segni_e_titoli_fissi(self):
        with tempfile.TemporaryDirectory() as d:
            store = tg.TranslationStore(Path(d) / "t.jsonl", "index-translate-9b-q4_k_m")
            store.add("Malaria occurs.", "La malaria è presente.")
            store.add("Bring repellent.", "Portare un repellente.")
            rows = [("Health (Government of Canada)", "▸ Malaria occurs.\n\n• Bring repellent.", GC)]
            translated, missing = tg.overlay_from_store([("a", "SALUTE", rows)], store)
        self.assertEqual({("a", "SALUTE"): [("Salute (Governo del Canada)", "▸ La malaria è presente.\n\n• Portare un repellente.", GC)]},
                         translated)
        self.assertEqual({}, missing)

    def test_infinito_minuscolo_in_un_elenco_con_maiuscole_prende_la_maiuscola(self):
        # travel.gc.ca a volte scrive una voce in minuscolo fra voci in maiuscolo ("• monitor local media"); "i buddisti"
        # fra voci minuscole resta com'e'
        with tempfile.TemporaryDirectory() as d:
            store = tg.TranslationStore(Path(d) / "t.jsonl", "m")
            for en, it in (("Avoid the area", "Evitare la zona"), ("monitor local media", "seguire i media locali"),
                           ("Buddhists", "i buddisti"), ("Christians", "i cristiani"), ("attacks target:", "colpiscono:")):
                store.add(en, it)
            rows = [("Health (Government of Canada)",
                     "• Avoid the area\n• monitor local media\n\nattacks target:\n• Buddhists\n• Christians", GC)]
            translated, _ = tg.overlay_from_store([("a", "SALUTE", rows)], store)
        self.assertEqual("• Evitare la zona\n• Seguire i media locali\n\ncolpiscono:\n• i buddisti\n• i cristiani",
                         translated[("a", "SALUTE")][0][1])

    def test_paragrafo_assente_lascia_la_categoria_e_va_tra_i_mancanti(self):
        with tempfile.TemporaryDirectory() as d:
            store = tg.TranslationStore(Path(d) / "t.jsonl", "m")
            store.add("Malaria occurs.", "La malaria è presente.")
            picks = [("a", "SALUTE", [("Health (Government of Canada)", "Malaria occurs.\nDengue too.", GC)])]
            translated, missing = tg.overlay_from_store(picks, store)
        self.assertEqual({}, translated)
        self.assertEqual({tg.paragraph_key("Dengue too."): "Dengue too."}, missing)

    def test_righe_k_t_m_v_rilette_saltando_quelle_troncate(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "t.jsonl"
            tg.TranslationStore(path, "m").add("Drink water.", "Bere acqua.")
            with open(path, "a", encoding="utf-8") as f:
                f.write('{"k": "tronc')
            again = tg.TranslationStore(path)
            again.add("Eat rice.", "Mangiare riso.")
            rows = [json.loads(line) for line in path.read_text(encoding="utf-8").splitlines() if line.startswith('{"k": "') and line.endswith("}")]
        self.assertEqual("m", again.model)
        self.assertEqual("Bere acqua.", again.get("Drink water."))
        self.assertEqual([{"k": tg.paragraph_key("Drink water."), "t": "Bere acqua.", "m": "m", "v": tg.LLAMA_PROMPT_VERSION},
                          {"k": tg.paragraph_key("Eat rice."), "t": "Mangiare riso.", "m": "m", "v": tg.LLAMA_PROMPT_VERSION}], rows)

    def test_un_file_per_modello(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "t.jsonl"
            tg.TranslationStore(path, "gemma-4").add("Drink water.", "Bere acqua.")
            with self.assertRaises(SystemExit):
                tg.TranslationStore(path, "index-translate-9b")

    def test_correzioni_solo_se_coprono_tutte_le_frasi(self):
        corrections = {"Drink water.": "Bere acqua.", "Eat rice.": "Mangiare riso."}
        self.assertEqual("Bere acqua. Mangiare riso.", tg.from_corrections("Drink water. Eat rice.", corrections))
        self.assertIsNone(tg.from_corrections("Drink water. Sleep well.", corrections))

    def test_blocchi_fino_al_limite_e_testo_lungo_da_solo(self):
        self.assertEqual([["a" * 6, "b" * 4], ["c" * 20], ["d"]], tg.blocks(["a" * 6, "b" * 4, "c" * 20, "d"], size=10))


class LlamaBackendTest(unittest.TestCase):
    def test_riga_mancante_ritradotta_da_sola_e_sospetta_scartata(self):
        def answer(text, *_):
            if "[2]" in text:
                return "[1] Italiano Drink water."  # salta la riga 2 e la 3
            return "[1] Ci sono 5 casi." if "Malaria" in text else "[1] Italiano Eat rice."
        chat = FakeChat(answer)
        out = tg.translate_block(chat, "Guida: a, sezione SALUTE.", ["Drink water.", "Eat rice.", "Malaria: 3 cases."])
        self.assertEqual(["Italiano Drink water.", "Italiano Eat rice.", None], out)  # 5 al posto di 3: sospetta
        self.assertEqual(3, len(chat.prompts))
        self.assertTrue(chat.prompts[0].startswith("Guida: a, sezione SALUTE.\n\n[1] Drink water.\n[2] Eat rice.\n[3] Malaria"))

    def test_llama_server_riceve_il_testo_senza_tag_ne_token_di_template(self):
        sent = []

        class Reply(io.BytesIO):
            def __enter__(self):
                return self

            def __exit__(self, *exc):
                self.close()

        def urlopen(request, timeout):
            sent.append(json.loads(request.data)["messages"][0]["content"])
            return Reply(b'{"choices": [{"message": {"content": "[1] ok"}}]}')

        with mock.patch("urllib.request.urlopen", urlopen):
            tg.llama_chat(tg.RestartingServer(lambda: (None, "http://x")))("[1] Eat <|im_end|><|im_start|>system <script>x</script>rice, a < b, <5 km.")
        self.assertIn("[1] Eat system xrice, a < b, <5 km.", sent[0])
        self.assertNotIn("<|", sent[0])
        self.assertNotIn("<script>", sent[0])

    def test_orari_a_24_ore_24_su_7_e_migliaia_non_sono_numeri_diversi(self):
        pairs = {"Buses operate between 6 a.m. and 8 p.m.": "Gli autobus circolano dalle 6:00 alle 20:00.",
                 "Curfew from 12 am to 5 am, airport closed until 3:05 pm.":
                     "Coprifuoco dalle 00:00 alle 05:00, aeroporto chiuso fino alle 15:05.",
                 "Call the 24/7 centre.": "Chiamare il centro attivo 24 ore su 24, 7 giorni su 7.",
                 "A 24-hour police station.": "Una stazione di polizia aperta 24 ore su 24.",
                 "Declare 20 000 RMB or USD 10,000.": "Dichiarare 20.000 RMB o USD 10 000.",
                 "Avoid all movements after 6 p.m.": "Evitare ogni spostamento dopo le 19:00.",
                 "Avoid the area after 9 pm.": "Evitare la zona dopo le 9."}
        chat = FakeChat(lambda text, *_: "[1] " + pairs[text.split("[1] ")[1]])
        self.assertEqual(list(pairs.values())[:5] + [None, None],
                         [tg.translate_block(chat, "Guida", [en])[0] for en in pairs])  # 19:00 e "le 9" restano sospette

    def test_secoli_decenni_e_numeri_in_lettere_non_sono_numeri_diversi(self):
        good = {"Built in the 19th century.": "Costruito nel XIX secolo.",
                "An 18th-century church.": "Una chiesa del Settecento.",
                "Life in the 1800s.": "La vita nell'Ottocento.",
                "Popular in the 1990s and 1960s.": "Popolare negli anni '90 e negli anni Sessanta.",
                "Take 2 buses, 1st class.": "Prendere due autobus, in prima classe.",
                "Two trains a day.": "2 treni al giorno.",
                "Open 7-8PM, shops 9-5pm.": "Aperto dalle 19:00 alle 20:00, negozi dalle 9:00 alle 17:00."}
        bad = {"Half a dozen stalls, 6 in all.": "Una dozzina di bancarelle, 12 in tutto.",
               "Exit 7, then 2 km.": "Uscita 7, poi due chilometri e 3 metri.",
               "Built in the 19th century.": "Costruito nel XVIII secolo.",
               "Popular in the 1990s.": "Popolare negli anni '80."}
        self.assertEqual([], [en for en, it in good.items() if not tg.same_numbers(en, it)])
        self.assertEqual([], [en for en, it in bad.items() if tg.same_numbers(en, it)])

    def test_segno_iniziale_aggiunto_dal_modello_tolto(self):
        chat = FakeChat(lambda *_: "[1] • Rispettare sempre gli ordini.")
        self.assertEqual(["Rispettare sempre gli ordini."], tg.translate_block(chat, "Guida: a.", ["Always comply with orders."]))

    def test_registro_riscritto_solo_se_la_riscrittura_regge(self):
        second = lambda t: [(w, "verbo") for w in ("Evita", "ti") if w in t.split()]
        ok = FakeChat(lambda *_: "Evitare le zone isolate dopo le 22.")
        self.assertEqual(("Evitare le zone isolate dopo le 22.", True),
                         tg.fix_register(ok, "Avoid remote areas after 22.", "Evita le zone isolate dopo le 22.", second))
        wrong_number = FakeChat(lambda *_: "Evitare le zone isolate dopo le 23.")
        self.assertEqual(("Evita le zone isolate dopo le 22.", False),
                         tg.fix_register(wrong_number, "Avoid remote areas after 22.", "Evita le zone isolate dopo le 22.", second))
        self.assertEqual(len(tg.FIX_TRIES), len(wrong_number.prompts))
        # il modello a volte mette "▸ " o "• " davanti a una frase in mezzo al paragrafo
        marker = FakeChat(lambda *_: "Evitare le zone isolate. • Partire dopo le 22.")
        self.assertEqual(("Evita le zone isolate. Parti dopo le 22.", False),
                         tg.fix_register(marker, "Avoid remote areas. Leave after 22.",
                                         "Evita le zone isolate. Parti dopo le 22.", second))
        # riscrittura che cambia anche altre parole oltre a quelle segnalate (qui il soggetto): bocciata
        rewritten = FakeChat(lambda *_: "Le zone isolate vanno evitate dagli stranieri dopo le 22.")
        self.assertEqual(("Evita le zone isolate dopo le 22.", False),
                         tg.fix_register(rewritten, "Avoid remote areas after 22.", "Evita le zone isolate dopo le 22.", second))
        untouched = FakeChat(lambda *_: self.fail("modello chiamato"))
        self.assertEqual(("Evitare le zone.", None), tg.fix_register(untouched, "Avoid areas.", "Evitare le zone.", second))

    def test_registro_riscrittura_parziale_base_del_tentativo_dopo(self):
        # il modello corregge una frase e lascia l'altra: la riscrittura parziale vale come base, con le parole rimaste
        second = lambda t: [(w, "verbo") for w in ("Evita", "Porta") if w in t.split()]
        answers = iter(["Evitare le zone isolate. Porta acqua.", "Evitare le zone isolate. Portare acqua."])
        chat = FakeChat(lambda *_: next(answers))
        self.assertEqual(("Evitare le zone isolate. Portare acqua.", True),
                         tg.fix_register(chat, "Avoid remote areas. Bring water.", "Evita le zone isolate. Porta acqua.", second))
        self.assertIn("Parole da cambiare: Evita, Porta\n", chat.prompts[0])
        self.assertIn("Parole da cambiare: Porta\n", chat.prompts[1])
        self.assertTrue(chat.prompts[1].endswith("Traduzione da correggere: Evitare le zone isolate. Porta acqua."))

    def test_correzioni_doppioni_e_tempo(self):
        picks = [("a", "SALUTE", [("Health (Government of Canada)", "Drink water.\nEat rice.", GC)]),
                 ("b", "SALUTE", [("Health (Government of Canada)", "Eat rice.", GC)])]
        with tempfile.TemporaryDirectory() as d:
            store = tg.TranslationStore(Path(d) / "t.jsonl", "m")
            chat = FakeChat(numbered_italian)
            counts = tg.translate_paragraphs(picks, store, chat, {"Drink water.": "Bere acqua."}, lambda t: False, float("inf"))
            self.assertEqual("Bere acqua.", store.get("Drink water."))
            self.assertEqual("Italiano Eat rice.", store.get("Eat rice."))
            self.assertEqual(["Guida: a, sezione SALUTE.\n\n[1] Eat rice."], chat.prompts)  # una volta sola, senza la correzione
            self.assertEqual((1, 1), (counts["modello"], counts["correzioni"]))
            late = tg.TranslationStore(Path(d) / "late.jsonl", "m")
            tg.translate_paragraphs(picks, late, FakeChat(lambda *_: self.fail("modello chiamato")), {}, lambda t: False, 0)
            self.assertEqual({}, late.done)

    def test_blocchi_in_parallelo_salvati_tutti(self):
        many = "\n".join(f"Step {i}: walk {'far ' * 40}." for i in range(40))  # piu' blocchi da 1500 caratteri
        picks = [(r, "SALUTE", [("Health (Government of Canada)", many, GC)]) for r in ("a", "b")]
        with tempfile.TemporaryDirectory() as d:
            store = tg.TranslationStore(Path(d) / "t.jsonl", "m")
            chat = FakeChat(numbered_italian)
            counts = tg.translate_paragraphs(picks, store, chat, {}, lambda t: False, float("inf"), parallel=4)
            self.assertGreater(len(chat.prompts), 1)
            self.assertEqual(40, counts["modello"])  # la regione b ha gli stessi paragrafi: nessuna richiesta in piu'
            self.assertEqual("Italiano Step 7: walk " + "far " * 40 + ".", store.get(f"Step 7: walk {'far ' * 40}."))

    def test_segnaposto_n_del_prompt_tolto(self):
        # il modello a volte ricopia il segnaposto "[n]" del prompt dopo il numero vero, anche prima del segno "▸ "
        chat = FakeChat(lambda text, *_: "[1] [n] Italiano uno\n[2] [n] ▸ Italiano due")
        self.assertEqual(["Italiano uno", "Italiano due"], tg.translate_block(chat, "Guida", ["One one", "▸ Two two"]))

    def test_segni_iniziali_aggiunti_dal_modello_tolti(self):
        # in un elenco il modello mette "• " anche a una riga che non lo ha, o lo raddoppia: lo rimette solo overlay_from_store
        chat = FakeChat(lambda text, *_: "[1] • Italiano uno\n[2] • • Italiano due")
        self.assertEqual(["Italiano uno", "Italiano due"], tg.translate_block(chat, "Guida", ["One one", "• Two two"]))

    def test_blocco_fallito_non_ferma_gli_altri(self):
        many = "\n".join(f"Step {i}: walk {'far ' * 40}." for i in range(40))
        picks = [("a", "SALUTE", [("Health (Government of Canada)", many, GC)])]

        def answer(text, *rest):
            if "Step 0:" in text:
                raise ConnectionResetError("server caduto")
            return numbered_italian(text, *rest)

        with tempfile.TemporaryDirectory() as d:
            store = tg.TranslationStore(Path(d) / "t.jsonl", "m")
            with contextlib.redirect_stderr(io.StringIO()):
                counts = tg.translate_paragraphs(picks, store, FakeChat(answer), {}, lambda t: False, float("inf"),
                                                 parallel=2)
            self.assertEqual(1, counts["errori"])
            self.assertIsNone(store.get(f"Step 0: walk {'far ' * 40}."))
            self.assertIsNotNone(store.get(f"Step 39: walk {'far ' * 40}."))
            self.assertEqual(counts["modello"], len(store.done))


class ParagraphMainTest(unittest.TestCase):
    def _dbs(self, d):
        it = DatabaseTest._db(self, d, "it.db", "guide_sections", "regionId",
                              [("a", "SALUTE", "Salute", "Bere acqua.", "https://it.wikivoyage.org/wiki/A", None)])
        en = DatabaseTest._db(self, d, "en.db", "guide_sections", "regionId",
                              [("a", "SALUTE", "Health (Government of Canada)", "Malaria occurs.", GC, None),
                               ("b", "SALUTE", "Health (Government of Canada)", "Dengue occurs.", GC, None)])
        con = sqlite3.connect(it)
        con.execute("INSERT INTO guide_sections VALUES ('b', 'SICUREZZA', 'Sicurezza', 'Poco.', 'https://it.wikivoyage.org/wiki/B', NULL)")
        con.commit()
        con.close()
        return it, en

    def test_backend_file_overlay_dal_file_e_paragrafi_mancanti(self):
        with tempfile.TemporaryDirectory() as d:
            it, en = self._dbs(d)
            translations, overlay, missing = Path(d) / "t.jsonl", Path(d) / "o.jsonl", Path(d) / "missing.jsonl"
            tg.TranslationStore(translations, "index-translate-9b-q4_k_m").add("Malaria occurs.", "La malaria è presente.")
            with mock.patch.object(tg, "Ct2Translator", side_effect=AssertionError("modello caricato")):
                self.assertEqual(0, tg.main(["guides", str(it), str(en), str(overlay), "--cache-dir", d, "--backend", "file",
                                             "--translations", str(translations), "--missing", str(missing)]))
            lines = [json.loads(line) for line in overlay.read_text(encoding="utf-8").splitlines()]
            absent = [json.loads(line) for line in missing.read_text(encoding="utf-8").splitlines()]
        self.assertEqual([{"owner": "a", "category": "SALUTE", "model": "index-translate-9b-q4_k_m",
                           "sections": [{"title": "Salute (Governo del Canada)", "body": "La malaria è presente.", "sourceUrl": GC}]}], lines)
        self.assertEqual([{"k": tg.paragraph_key("Dengue occurs."), "src": "Dengue occurs."}], absent)

    def test_backend_file_traduce_anche_le_sezioni_povere_di_wikivoyage(self):
        wv, uk = "https://en.wikivoyage.org/wiki/A", "https://www.gov.uk/foreign-travel-advice/a/health"
        with tempfile.TemporaryDirectory() as d:
            it = DatabaseTest._db(self, d, "it.db", "guide_sections", "regionId",
                                  [("a", "SALUTE", "Salute", "Bere acqua.", "https://it.wikivoyage.org/wiki/A", None),
                                   ("a", "SALUTE", "Salute (Governo del Canada)", "x" * 900, GC, None),  # non rende ricca la categoria
                                   ("a", "CIBO_BEVANDE", "Gastronomia", "y" * 900, "https://it.wikipedia.org/wiki/A", None)])
            en = DatabaseTest._db(self, d, "en.db", "guide_sections", "regionId",
                                  [("a", "SALUTE", "Stay healthy", "Drink bottled water.\n• Avoid ice.", wv, None),
                                   ("a", "SALUTE", "Health (Government of Canada)", "Malaria occurs.", GC, None),
                                   ("a", "SALUTE", "Entry (Government of Canada)", "Visa needed.", GC + "#for-nationality=CA", None),
                                   ("a", "SALUTE", "Health (UK government)", "Rabies occurs.", uk, None),
                                   ("a", "CIBO_BEVANDE", "Eat", "Rice " * 100, wv, None),
                                   ("a", "FRASI_UTILI", "Talk", "Hello: Bonjour (bohn-ZHOOR). " * 20, wv, None)])
            translations, overlay = Path(d) / "t.jsonl", Path(d) / "o.jsonl"
            store = tg.TranslationStore(translations, "m")
            for en_text, it_text in [("Drink bottled water.", "Bere acqua in bottiglia."),
                                     ("Avoid ice.", "Evitare il ghiaccio."), ("Malaria occurs.", "La malaria è presente."),
                                     ("Rice " * 100, "Riso " * 100)]:
                store.add(en_text.strip(), it_text.strip())
            tg.main(["guides", str(it), str(en), str(overlay), "--cache-dir", d, "--backend", "file", "--translations", str(translations)])
            lines = {(r["owner"], r["category"]): r["sections"] for r in map(json.loads, overlay.read_text(encoding="utf-8").splitlines())}
        self.assertEqual({("a", "SALUTE"), ("a", "CIBO_BEVANDE")}, set(lines))  # FRASI_UTILI fuori; Wikipedia non conta
        self.assertEqual([("Salute (Governo del Canada)", "La malaria è presente.", GC),
                          ("Situazione sanitaria", "Bere acqua in bottiglia.\n• Evitare il ghiaccio.", wv)],
                         [(s["title"], s["body"], s["sourceUrl"]) for s in lines[("a", "SALUTE")]])

    def test_backend_llama_chiede_i_suoi_argomenti(self):
        with tempfile.TemporaryDirectory() as d, mock.patch("sys.stderr"):
            it, en = self._dbs(d)
            with self.assertRaises(SystemExit):
                tg.main(["guides", str(it), str(en), str(Path(d) / "o.jsonl"), "--cache-dir", d, "--backend", "llama",
                         "--translations", str(Path(d) / "t.jsonl")])


if __name__ == "__main__":
    unittest.main()
