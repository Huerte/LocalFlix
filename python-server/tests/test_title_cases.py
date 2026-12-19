"""Title parser checked against the shared examples in title_cases.json.

The Android server (android-server/.../TitleParser.kt) is tested against the same file, so both stay in step.
To add a case, add it to testdata/title_cases.json with the answer you want, then fix whichever parser disagrees.
"""
import json
import os
import sys

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from lf.core import parse_name

CASES = os.path.join(os.path.dirname(__file__), "..", "..", "testdata", "title_cases.json")


def test_shared_title_cases():
    with open(CASES, encoding="utf-8") as fh:
        cases = json.load(fh)
    bad = []
    for c in cases:
        got = parse_name(c["in"])
        if got != (c["title"], c["year"]):
            bad.append(f'{c["in"]!r}: expected {(c["title"], c["year"])} but got {got}')
    assert not bad, "\n".join(bad)
