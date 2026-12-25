#!/usr/bin/env python3
"""How many of the duplicates that were found by reading the code the two clone rules report.

    scripts/corpus/recall.py [-v] [--raw <directory with <repo>.json>] [--labels heldout/duplicates.jsonl]

duplicates/labels.jsonl lists copies in six corpus repositories: `real` ones that should be
shared and `trap`s, which look alike and should not be. A copy counts as found when one finding
names two of its places. In `dead` ones a copy is unused, which `unwired-code` reports, and they do
not count; `inside` is the line of the function around a local one. -v lists the missed copies and
the reported traps. heldout/duplicates.jsonl has the copies of repositories that did not tune the rules.
"""
import argparse
import json
import re
from collections import Counter, defaultdict
from pathlib import Path

HERE = Path(__file__).resolve().parent
RULES = {"semantic-clone", "repeated-logic"}
PLACE = re.compile(r"([\w./+\-]+\.kt):(\d+)|lines (\d+)-(\d+) of ([\w./+\-]+\.kt)")
SLACK = 4  # lines


def places(finding):
    location = finding["location"]
    out = [(location["file"], location["line"])]
    for text in finding["evidence"]:
        for file, line, first, _, block_file in PLACE.findall(text):
            out.append((file, int(line)) if file else (block_file, int(first)))
    return out


def is_near(place, part):
    first, last = min(part["from"], part["line"]) - SLACK, max(part["to"], part["line"]) + SLACK
    return place[0] == part["file"] and (first <= place[1] <= last or place[1] == part.get("inside"))


def is_found(label, findings):
    parts = [label["a"], label["b"], *label.get("more", [])]
    one_place = (label["a"]["file"], label["a"]["from"]) == (label["b"]["file"], label["b"]["from"])
    needed = 1 if one_place else 2
    return any(sum(any(is_near(p, part) for p in spots) for part in parts) >= needed for spots in findings)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("-v", action="store_true")
    parser.add_argument("--raw", type=Path, default=HERE / "results" / "raw")
    parser.add_argument("--labels", type=Path, default=HERE / "duplicates" / "labels.jsonl")
    args = parser.parse_args()
    by_repo = defaultdict(list)
    for line in args.labels.read_text().splitlines():
        label = json.loads(line)
        by_repo[label["repo"]].append(label)
    total, found = Counter(), Counter()
    for repo, labels in sorted(by_repo.items()):
        report = json.loads((args.raw / f"{repo}.json").read_text())
        findings = [places(f) for f in report["findings"] if f["rule"] in RULES]
        for label in labels:
            kind = "dead" if label.get("dead") else label["label"]
            hit = is_found(label, findings)
            total[repo, kind] += 1
            found[repo, kind] += hit
            if args.v and kind != "dead" and hit != (kind == "real"):
                a, b = ([part["file"].split("/")[-1], part["line"], part["name"]] for part in (label["a"], label["b"]))
                print("MISSED" if kind == "real" else "TRAP", repo, label["kind"], *a, "~", *b, "|", label["differs"])
        print(f"{repo}: {found[repo, 'real']} of {total[repo, 'real']}, traps {found[repo, 'trap']} of {total[repo, 'trap']}")
    for kind in ("real", "trap"):
        print(kind, sum(n for (_, k), n in found.items() if k == kind), "of", sum(n for (_, k), n in total.items() if k == kind))


if __name__ == "__main__":
    main()
