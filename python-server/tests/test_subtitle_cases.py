"""Subtitle reading and matching checked against the shared examples in subtitle_cases.json.

The Android server (android-server/.../Subtitles.kt) is tested against the same file, so both read and match
subtitle files the same way. To change behaviour, change the expected answer in the JSON, then fix the code that disagrees.
"""
import json
import os
import sys

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from lf.core import SubtitleIndex, lang_of, parse_subtitles, to_vtt, track_label

DATA = json.load(open(os.path.join(os.path.dirname(__file__), "..", "..", "testdata", "subtitle_cases.json"), encoding="utf-8"))


def test_parse_cases():
    for c in DATA["parse"]:
        raw = c["latin1"].encode("latin-1") if "latin1" in c else c["text"].encode("utf-8")
        got = parse_subtitles(raw, c["ext"], c["fps"])
        assert [list(x) for x in got] == c["cues"]


def test_vtt():
    assert to_vtt(DATA["vtt"]["in"]) == DATA["vtt"]["out"]


def test_languages():
    for c in DATA["langs"]:
        assert lang_of(c["stem"]) == c["lang"]


def test_matching():
    idx = SubtitleIndex()
    entries = []
    for s in DATA["subs"]:
        stem, ext = os.path.splitext(s["name"])
        if s["kind"] == "sidecar":
            base = root = os.path.join("/lib", s["dir"])
        else:
            base = "/lib/subtitle"
            root = os.path.join(base, s["parent"]) if s["parent"] else base
        entries.append(idx._entry(os.path.join(root, s["name"]), base, root, stem, ext, s["kind"]))
    idx.entries = entries
    for want in DATA["matches"]:
        m = next(x for x in DATA["movies"] if x["id"] == want["movie"])
        movie = dict(m, full=os.path.join("/lib", m["folder"], m["name"] + ".mkv"))
        labels = {}
        assert [[e["name"], track_label(e, labels)] for e in idx.match(movie)] == want["subs"]
