#!/usr/bin/env python3
"""Test di sft_nearby.py e degli esempi --nearby di generate_sft.py: i blocchi "qui vicino" e "prossime partenze" sono
gli stessi di nearbyPoiContext e transitContext (TravelAssistant.kt, casi di TravelAssistantLogicTest), le etichette quelle
di strings.xml, le domande attivano il blocco giusto e le risposte usano solo fatti del blocco.

Uso: python test_sft_nearby.py
"""
import html
import random
import re
import unittest
from datetime import date
from pathlib import Path

import generate_eval_set
import generate_sft
import generate_sft_dataset as it
import generate_sft_dataset_en
from sft_nearby import (ASK, CATS, HEADSIGNS, KINDS, MODES, NEARBY_CONTEXT_MAX, NEARBY_WORDS, PLACES, SURNAMES, TRANSIT_ASK,
                        TRANSIT_WORDS, departures, nearby_pois, nearby_radius, poi_context, poi_example, question_kind,
                        transit_context, transit_example)

RES = Path(__file__).resolve().parents[3] / "core" / "ui" / "src" / "main" / "res"
REFUSAL = {"it": "Il contesto non contiene informazioni", "en": "The context does not contain information"}


def refusal(lang):
    return lambda topic: generate_sft.LANGS[lang]["refusal"](topic, "verifica.")


class ContextFormatTest(unittest.TestCase):
    def test_poi_come_l_app(self):
        pois = [("FARMACIA", "Farmacia Centrale", 80, "Mo-Fr 08:30-19:30"), ("CIBO_BEVANDE", "Bar Roma", 120, None),
                ("FARMACIA", "Farmacia Nord", 250, None)]
        self.assertEqual(poi_context(pois, 300, "it"),
                         "Punti di interesse entro 300 m dalla tua posizione:\n"
                         "Farmacie: Farmacia Centrale (80 m, orari Mo-Fr 08:30-19:30), Farmacia Nord (250 m)\n"
                         "Ristoranti e bar: Bar Roma (120 m)")
        self.assertEqual(poi_context([("FARMACIA", "Pharmacy Riga", 40, None)], 150, "en"),
                         "Points of interest within 150 m of your position:\nPharmacies: Pharmacy Riga (40 m)")
        self.assertEqual(poi_context([("BANCOMAT", "atm", 25, "24/7")], 600, "en"),
                         "Points of interest within 600 m of your position:\nATMs: atm (25 m, hours 24/7)")
        self.assertIsNone(poi_context([], 600, "it"))

    def test_partenze_come_l_app(self):
        board = ("departures", [(14 * 60 + 5, 3, "TRAM", "7", "Centrale"), (14 * 60 + 20, 18, "BUS", "22", None)])
        self.assertEqual(transit_context(board, "it"),
                         "Prossime partenze dalle fermate qui vicino:\n14:05 (tra 3 min) Tram 7 per Centrale\n14:20 (tra 18 min) Autobus 22")
        self.assertEqual(transit_context(board, "en"),
                         "Next departures from the stops nearby:\n14:05 (in 3 min) Tram 7 to Centrale\n14:20 (in 18 min) Bus 22")
        self.assertEqual(transit_context(("expired", date(2026, 9, 30)), "it"),
                         "Gli orari dei mezzi pubblici installati sono scaduti il 30/9/2026.")
        self.assertEqual(transit_context(("expired", date(2026, 9, 30)), "en"),
                         "The installed public transport timetables expired on 2026-09-30.")
        self.assertEqual(transit_context(("departures", []), "en"), "No departures in the next hours from the stops nearby.")
        self.assertIsNone(transit_context(None, "it"))
        # Reti scadute accanto a quelle valide, come in TravelAssistantLogicTest.
        riga = ("Rīgas satiksme", date(2027, 1, 3))
        board = ("departures", [(14 * 60 + 5, 3, "BUS", "7", "Liepāja")], [riga, (None, date(2026, 12, 31))])
        self.assertEqual(transit_context(board, "it"),
                         "Prossime partenze dalle fermate qui vicino:\n14:05 (tra 3 min) Autobus 7 per Liepāja\n"
                         "Gli orari di Rīgas satiksme sono scaduti il 3/1/2027: le sue partenze non sono nell'elenco.\n"
                         "Gli orari di un'altra rete sono scaduti il 31/12/2026: le sue partenze non sono nell'elenco.")
        self.assertEqual(transit_context(("departures", [], [riga]), "en"),
                         "No departures in the next hours from the stops nearby.\n"
                         "The timetables of Rīgas satiksme expired on 2027-01-03: its departures are not listed.")
        # Scaduta da poco: partenze stimate, come in TravelAssistantLogicTest.
        estimated = ("departures", [(14 * 60 + 5, 3, "TRAM", "7", "Centrs", True)], [riga + (True,)])
        self.assertEqual(transit_context(estimated, "en"),
                         "Next departures from the stops nearby:\n14:05 (in 3 min) Tram 7 to Centrs (estimated time)\n"
                         "The timetables of Rīgas satiksme expired on 2027-01-03: its departures are estimated from the previous week.")
        self.assertEqual(transit_context(estimated, "it"),
                         "Prossime partenze dalle fermate qui vicino:\n14:05 (tra 3 min) Tram 7 per Centrs (orario stimato)\n"
                         "Gli orari di Rīgas satiksme sono scaduti il 3/1/2027: le sue partenze sono stimate dalla settimana precedente.")

    def test_partenze_al_massimo_tre_per_linea_e_dieci_in_tutto(self):
        rng = random.Random(7)
        for _ in range(300):
            items = departures(rng)
            self.assertLessEqual(len(items), 10)
            self.assertEqual(items, sorted(items, key=lambda d: d[1]))
            for key in {d[2:] for d in items}:
                self.assertLessEqual(sum(1 for d in items if d[2:] == key), 3)

    def test_raggio_come_poi_repository(self):
        self.assertEqual(nearby_radius([10, 20, 30, 40, 150]), 150)
        self.assertEqual(nearby_radius([10, 20, 30, 40, 151, 300]), 300)
        self.assertEqual(nearby_radius([10, 20, 30, 40]), 600)

    def test_etichette_e_mezzi_come_strings_xml(self):
        labels = {}
        for lang, folder in (("it", "values"), ("en", "values-en")):
            text = (RES / folder / "strings.xml").read_text(encoding="utf-8")
            labels[lang] = {k: html.unescape(v) for k, v in re.findall(r'<string name="(poi_\w+)">([^<]*)</string>', text)}
        it_to_key = {v: k for k, v in labels["it"].items()}
        for cat, (label_it, label_en, *_) in CATS.items():
            key = it_to_key.get(label_it)
            self.assertIsNotNone(key, cat)
            self.assertEqual(labels["en"][key], label_en, cat)
        # promptName di TravelAssistant.kt
        self.assertEqual(MODES["BUS"][:2], ("Autobus", "Bus"))
        self.assertEqual(MODES["CABLE"][:2], ("Funivia", "Cable car"))


class QuestionsTest(unittest.TestCase):
    def test_domande_vicino_attivano_solo_il_blocco_dei_poi(self):
        for lang in ASK:
            for questions, *_ in ASK[lang].values():
                for q in questions:
                    self.assertTrue(NEARBY_WORDS.search(q), q)
                    self.assertFalse(TRANSIT_WORDS.search(q), q)

    def test_domande_partenze_attivano_solo_il_tabellone(self):
        for lang, T in TRANSIT_ASK.items():
            questions = T["any"] + [q for qs in T["mode"].values() for q in qs] + [q.format(l="22") for qs in T["line"].values() for q in qs]
            for q in questions:
                self.assertTrue(TRANSIT_WORDS.search(q), q)
                self.assertFalse(NEARBY_WORDS.search(q), q)


class ExamplesTest(unittest.TestCase):
    def test_poi_sintetici_nel_raggio_e_in_ordine(self):
        rng = random.Random(7)
        for _ in range(300):
            radius, pois = nearby_pois(rng, must="FARMACIA")
            meters = [p[2] for p in pois]
            self.assertEqual(meters, sorted(meters))
            self.assertLessEqual(len(pois), NEARBY_CONTEXT_MAX)
            self.assertTrue(all(m <= radius for m in meters))
            self.assertIn("FARMACIA", {p[0] for p in pois})
            self.assertNotIn("FARMACIA", {p[0] for p in nearby_pois(rng, avoid="FARMACIA")[1]})

    def test_risposte_solo_dal_blocco_e_rifiuti_nello_stile_esistente(self):
        for lang in ("it", "en"):
            rng, kinds = random.Random(11), []
            for make in (poi_example, transit_example):
                for _ in range(1000):
                    block, q, answer, kind = make(rng, lang, refusal(lang))
                    kinds.append(kind)
                    if kind == "neg":
                        self.assertTrue(answer.startswith(REFUSAL[lang]), answer)
                        continue
                    self.assertIsNotNone(block, q)
                    self.assertLessEqual(answer.count(". "), 2, answer)  # al massimo 3 frasi
                    # distanze, orari e attese della risposta sono nel blocco
                    for fact in re.findall(r"\d+ m\b|\d\d:\d\d|\d+ min", answer):
                        self.assertIn(fact, block, f"{answer}\n{block}")
            share = kinds.count("neg") / len(kinds)
            self.assertTrue(0.15 < share < 0.4, share)

    def _answered_names(self, rng, lang, asks=None, n=3000):
        """[(domanda, nomi dei POI della categoria chiesta citati nella risposta, risposta)] delle risposte positive."""
        out = []
        for _ in range(n):
            block, q, answer, kind = poi_example(rng, lang, refusal(lang), asks)
            if kind == "neg" or block is None:
                continue
            cat = next((c for c, (qs, *_) in (asks or ASK[lang]).items() if c and q in qs), None)
            if cat is None:
                continue
            label = CATS[cat][1 if lang == "en" else 0] + ": "
            line = next(l for l in block.split("\n") if l.startswith(label))
            names = [m for m in re.findall(r"(?:^|\), )([^()]+?) \(\d+ m", line[len(label):]) if m in answer]
            out.append((q, cat, names, answer))
        return out

    def test_domande_su_un_tipo_preciso_rispondono_solo_con_quel_tipo(self):
        # "C'è una chiesa?" non riceve la moschea piu' vicina, "Is there a hostel?" non riceve un hotel, e cosi' via.
        seen = set()
        for lang in ("it", "en"):
            for q, cat, names, answer in self._answered_names(random.Random(17), lang, n=6000):
                kind = question_kind(cat, q)
                if kind is None:
                    continue
                seen.add((lang, kind[1]))
                self.assertTrue(names, f"{q}\n{answer}")
                for name in names:
                    self.assertRegex(name, kind[1], f"{q}\n{answer}")
                self.assertTrue(answer.startswith(kind[2][1 if lang == "en" else 0]), answer)
        self.assertIn(("it", KINDS["LUOGHI_DI_CULTO"][0][1]), seen)
        self.assertIn(("en", KINDS["ALLOGGIO"][0][1]), seen)
        self.assertIn(("en", KINDS["CIBO_BEVANDE"][0][1]), seen)

    def test_moschea_sinagoga_e_tempio_chiesti_per_nome(self):
        for lang, qs in (("it", ["C'è una moschea qui vicino?", "C'è una sinagoga qui vicino?", "C'è un tempio qui vicino?"]),
                         ("en", ["Is there a mosque nearby?", "Is there a synagogue nearby?", "Is there a temple nearby?"])):
            asks = {None: ASK[lang][None], "LUOGHI_DI_CULTO": (qs, *ASK[lang]["LUOGHI_DI_CULTO"][1:])}
            seen = set()
            for q, cat, names, answer in self._answered_names(random.Random(23), lang, asks, n=600):
                kind = question_kind(cat, q)
                seen.add(q)
                self.assertTrue(names and all(re.search(kind[1], n) for n in names), f"{q}\n{answer}")
            self.assertEqual(seen, set(qs))

    def test_domande_generiche_usano_tutta_la_categoria(self):
        # "Dove posso pregare" e "Where can I sleep" possono ricevere qualunque POI della categoria.
        for lang, cat, q, other in (("it", "LUOGHI_DI_CULTO", "Dove posso pregare qui vicino?", r"Moschea|Mosquée|Mezquita|Moschee|Sinagoga|Synagog"),
                                    ("en", "ALLOGGIO", "Where can I sleep around here?", r"Hotel|Hôtel")):
            self.assertIsNone(question_kind(cat, q))
            names = {n for qq, _, ns, _ in self._answered_names(random.Random(29), lang, n=6000) if qq == q for n in ns}
            self.assertTrue(any(re.search(other, n) for n in names), names)

    def test_reti_scadute_nelle_risposte(self):
        # Le risposte che citano partenze stimate o una rete scaduta hanno la stessa cosa nel blocco; un mezzo assente
        # con una rete scaduta nel blocco non si rifiuta in blocco.
        for lang, stima, scaduti in (("it", "orario stimato", "sono scaduti"), ("en", "estimated time", "expired on")):
            rng, seen = random.Random(5), set()
            for _ in range(3000):
                block, q, answer, kind = transit_example(rng, lang, refusal(lang))
                if stima in answer:
                    self.assertIn(stima, block)
                    seen.add("stima")
                if answer.startswith("Non ho informazioni" if lang == "it" else "I have no information"):
                    self.assertIn(scaduti, block)
                    self.assertEqual(kind, "pos")
                    seen.add("mezzo assente")
                if kind == "neg" and block:
                    self.assertNotIn(scaduti, block)
            self.assertEqual(seen, {"stima", "mezzo assente"})

    def test_contesto_col_blocco_prima_della_guida(self):
        block = "Punti di interesse entro 150 m dalla tua posizione:\nFarmacie: Farmacia Rossi (40 m)"
        bodies = ["x" * 1500, "Le farmacie sono aperte fino alle 20."]
        for seed in range(20):
            context = generate_sft.nearby_context(random.Random(seed), block, "Dov'è la farmacia più vicina?", "Italia",
                                                  bodies, generate_sft.LANGS["it"])
            self.assertTrue(context.startswith(block + "\n\n") or context == block)
            self.assertLessEqual(len(context), it.MAX_CONTEXT)

    def test_senza_blocco_niente_sezioni_che_rispondono(self):
        L = generate_sft.LANGS["it"]
        bodies = ["Le farmacie sono aperte fino alle 20.", "Gli autobus passano ogni dieci minuti.", "Il clima e' mite."]
        for seed in range(20):
            rng = random.Random(seed)
            poi = generate_sft.nearby_context(rng, None, "Dov'è la farmacia più vicina?", "Italia", bodies, L, empty=0)
            self.assertNotIn("farmacie", poi)
            transit = generate_sft.nearby_context(rng, None, "Quando passa il prossimo tram?", "Italia", bodies, L, transport=True, empty=0)
            self.assertNotIn("autobus", transit)  # tratta i trasporti: fuori anche se non nomina il tram
        self.assertEqual(generate_sft.nearby_context(random.Random(1), None, "Dov'è la farmacia più vicina?", "Italia", bodies[:1], L),
                         L["fallback"])


def _transit_questions(T):
    return T["any"] + [q for qs in T["mode"].values() for q in qs] + [q for qs in T["line"].values() for q in qs]


def _ngrams(text, n=4):
    words = re.findall(r"\{l\}|\w+", text.lower())
    return {tuple(words[i:i + n]) for i in range(len(words) - n + 1)}


class EvalSetTest(unittest.TestCase):
    """Righe pos_near/neg_near/pos_dep/neg_dep del test esteso (nearby_rows di generate_eval_set.py)."""
    GUIDES = {"it": [("germania", "Germania", ["Le farmacie sono aperte fino alle 20.", "Gli autobus passano ogni dieci minuti.",
                                               "Il clima e' continentale, con inverni freddi."]),
                     ("palau", "Palau", ["La valuta e' il dollaro americano.", "Le immersioni sono il motivo principale del viaggio."])],
              "en": [("germania", "Germany", ["Pharmacies open until 8 pm.", "Buses run every ten minutes.", "The climate is continental."]),
                     ("palau", "Palau", ["The currency is the US dollar.", "Diving is the main reason to visit."])]}
    PROMPT = {"it": it.on_device_prompt, "en": generate_sft_dataset_en.on_device_prompt}

    def rows(self, lang):
        def row(kind, rid, cat, context, q, answer):
            return {"messages": [{"role": "user", "content": self.PROMPT[lang](context, q)}, {"role": "assistant", "content": answer}],
                    "kind": kind, "region": rid, "category": cat, "context": context, "question": q}
        return generate_eval_set.nearby_rows(lang, self.GUIDES[lang], row, refusal(lang))

    def test_domande_diverse_dal_training_e_che_attivano_il_blocco(self):
        for lang in ("it", "en"):
            near, dep = generate_eval_set.NEAR_QUESTIONS[lang], generate_eval_set.DEP_QUESTIONS[lang]
            extra = generate_eval_set.NEAR_QUESTIONS_EXTRA[lang]
            self.assertLessEqual(set(near), set(ASK[lang]))
            self.assertEqual(set(extra), set(ASK[lang]))  # le righe in piu' chiedono ogni categoria del training
            near = {c: near.get(c, []) + extra[c] for c in extra}
            for key in ("mode", "line"):
                self.assertEqual(set(dep[key]), set(TRANSIT_ASK[lang][key]), key)
            train = [q for qs, *_ in ASK[lang].values() for q in qs] + _transit_questions(TRANSIT_ASK[lang])
            train_grams = set().union(*(_ngrams(q) for q in train))
            norm = lambda q: " ".join(re.findall(r"\{l\}|\w+", q.lower()))
            for q in [q for qs in near.values() for q in qs]:
                self.assertTrue(NEARBY_WORDS.search(q), q)
                self.assertFalse(TRANSIT_WORDS.search(q), q)
            for q in _transit_questions(dep):
                self.assertTrue(TRANSIT_WORDS.search(q.format(l="22")), q)
                self.assertFalse(NEARBY_WORDS.search(q.format(l="22")), q)
            for q in [q for qs in near.values() for q in qs] + _transit_questions(dep):
                self.assertFalse(_ngrams(q) & train_grams, f"{q}: {_ngrams(q) & train_grams}")
                self.assertFalse(any(norm(q) in norm(t) or norm(t) in norm(q) for t in train), q)

    def test_nomi_sintetici_diversi_dal_training(self):
        for ev, tr in ((generate_eval_set.NEAR_SURNAMES, SURNAMES), (generate_eval_set.NEAR_PLACES, PLACES),
                       (generate_eval_set.DEP_HEADSIGNS, HEADSIGNS)):
            self.assertEqual(set(ev), set(tr))  # stesse lingue locali (NAMES e i nomi delle fermate sono per lingua)
            for locale in tr:
                self.assertFalse(set(ev[locale]) & set(tr[locale]), locale)
        self.assertNotEqual(generate_eval_set.NEAR_SEED, 42)

    def test_righe_per_tipo_stabili_e_coerenti_col_blocco(self):
        prefixes = {"it": ("Punti di interesse entro", "Prossime partenze", "Gli orari dei mezzi", "Nessuna partenza"),
                    "en": ("Points of interest within", "Next departures", "The installed public transport", "No departures")}
        for lang in ("it", "en"):
            rows = self.rows(lang)
            self.assertEqual(rows, self.rows(lang))  # seme fisso
            self.assertTrue(30 <= len(rows) <= 60, len(rows))
            kinds = {k: sum(r["kind"] == k for r in rows) for k in ("pos_near", "neg_near", "pos_dep", "neg_dep")}
            self.assertEqual(kinds, {"pos_near": 14, "neg_near": 10, "pos_dep": 14, "neg_dep": 10})
            near_qs = {q for qs in generate_eval_set.NEAR_QUESTIONS[lang].values() for q in qs}
            no_block = 0
            for r in rows:
                context, q, answer = r["context"], r["question"], r["messages"][1]["content"]
                self.assertIn(q, r["messages"][0]["content"])
                if r["kind"].endswith("_near"):
                    self.assertIn(q, near_qs)
                has_block = context.startswith(prefixes[lang])
                no_block += not has_block
                self.assertLessEqual(len(context), it.MAX_CONTEXT)
                if r["kind"].startswith("neg"):
                    self.assertTrue(answer.startswith(REFUSAL[lang]), answer)
                    continue
                self.assertTrue(has_block, context)
                self.assertFalse(answer.startswith(REFUSAL[lang]), answer)
                for fact in re.findall(r"\d+ m\b|\d\d:\d\d|\d+ min", answer):
                    self.assertIn(fact, context, f"{answer}\n{context}")
            self.assertEqual(no_block, 8)  # 4 senza posizione + 4 senza fermate

    def test_righe_in_piu_solo_qui_vicino(self):
        for lang in ("it", "en"):
            def row(kind, rid, cat, context, q, answer):
                return {"kind": kind, "question": q, "answer": answer}
            rows = generate_eval_set.nearby_rows(lang, self.GUIDES[lang], row, refusal(lang), generate_eval_set.NEAR_EXTRA_QUOTAS,
                                                 generate_eval_set.NEAR_QUESTIONS_EXTRA, generate_eval_set.NEAR_EXTRA_SEED)
            self.assertEqual({k: sum(r["kind"] == k for r in rows) for k in ("pos_near", "neg_near")}, {"pos_near": 106, "neg_near": 30})
            self.assertEqual(len(rows), 136)
            extra = {q for qs in generate_eval_set.NEAR_QUESTIONS_EXTRA[lang].values() for q in qs}
            self.assertTrue(all(r["question"] in extra for r in rows))

    def test_sinonimi_del_training_nei_rifiuti_e_nelle_risposte(self):
        # le domande con un sinonimo (non la parola dell'etichetta) danno anche rifiuti "blocco senza la categoria"
        rng, seen = random.Random(3), set()
        for _ in range(4000):
            block, q, answer, kind = poi_example(rng, "it", refusal("it"))
            if q == "C'è una guardia medica qui vicino?":
                seen.add((kind, block is None))
        self.assertEqual(seen, {("pos", False), ("neg", False), ("neg", True)})


if __name__ == "__main__":
    unittest.main()
