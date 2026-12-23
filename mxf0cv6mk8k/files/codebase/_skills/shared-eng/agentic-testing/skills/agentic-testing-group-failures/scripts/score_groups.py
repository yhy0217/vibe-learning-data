#!/usr/bin/env python3
"""Score failure-groups.json files against a hand-labelled gold set.

  score_groups.py <gold.json> <failure-groups.json> [<failure-groups.json> ...]
      [--min-precision 0.9]

The gold file lists every failure and blocked scenario of one run under
"groups", each with an "id", a "tier" (hard, high or low) and its "members" as
"<scenario_id>#<check_id>" references ("#None" for a blocked scenario). A hard
group may also list "optional" members that may join it without penalty. Low
groups are left out of the scores, since either merging or splitting them is
acceptable.

For each predicted file this prints B-cubed precision and recall over the scored
members, each hard group's check (all required members in one predicted group,
nothing outside its members and optional members), and every predicted group
that fuses two hard or high gold groups. With two or more files it adds the
share of member pairs whose same-or-different grouping changes between files.
Baselines for one group per member and one group for everything come with every
score, along with every scored member no product group lists. With
--min-precision it exits 1 when any file falls below that precision, fails a
hard check, fuses gold groups or leaves a scored member out. It exits 2 when a
file is missing, is not valid JSON, a groups file has no product_groups list or
lists a group id or member twice, or the gold file has no groups list with hard
or high members or lists a scored member in two groups.
"""
import argparse
import json
import sys
from itertools import combinations
from pathlib import Path

GOLD_TIERS = ("hard", "high", "low")


def ref(member):
    return f"{member.get('scenario_id')}#{member.get('check_id')}"


class InputError(ValueError):
    pass


def predicted_clusters(groups_file):
    groups = (
        groups_file.get("product_groups") if isinstance(groups_file, dict) else None
    )
    if not isinstance(groups, list):
        raise InputError("groups file has no product_groups list")
    clusters, ids = {}, set()
    for group in groups:
        members = group.get("members") if isinstance(group, dict) else None
        if (
            not isinstance(group, dict)
            or not isinstance(group.get("id"), str)
            or not isinstance(members, list)
        ):
            raise InputError(
                f"product group {group!r} needs a string id and a members list"
            )
        if group["id"] in ids:
            raise InputError(f"product group id {group['id']!r} repeats")
        ids.add(group["id"])
        for member in members:
            if (
                not isinstance(member, dict)
                or not member.get("scenario_id")
                or "check_id" not in member
            ):
                raise InputError(
                    f"{group['id']}: member {member!r} needs scenario_id and check_id"
                )
            if ref(member) in clusters:
                raise InputError(
                    f"{ref(member)} is in both {clusters[ref(member)]} and {group['id']}"
                )
            clusters[ref(member)] = group["id"]
    return clusters


def gold_clusters(gold, tiers=("hard", "high")):
    groups = gold.get("groups") if isinstance(gold, dict) else None
    if not isinstance(groups, list) or not all(isinstance(g, dict) for g in groups):
        raise InputError("gold file has no groups list")
    for group in groups:
        if not isinstance(group.get("id"), str) or not group["id"]:
            raise InputError(f"gold group {group!r} has no id")
        if group.get("tier") not in GOLD_TIERS:
            raise InputError(
                f"gold group {group['id']} tier {group.get('tier')!r} is not hard, high or low"
            )
        if not isinstance(group.get("members"), list):
            raise InputError(f"gold group {group['id']} has no members list")
        for field in ("members", "optional"):
            entries = group.get(field) or []
            if not isinstance(entries, list) or not all(
                isinstance(entry, str) and entry for entry in entries
            ):
                raise InputError(f"gold group {group['id']} {field} must be strings")
    clusters = {}
    for group in groups:
        if group.get("tier") not in tiers:
            continue
        for member in group["members"]:
            if member in clusters:
                raise InputError(
                    f"{member} is in both gold groups {clusters[member]} and {group['id']}"
                )
            clusters[member] = group["id"]
    if not clusters:
        raise InputError(f"gold file has no {' or '.join(tiers)} members to score")
    return clusters


def bcubed(predicted, gold, exact=False):
    items = sorted(gold)
    if not items:
        return {"precision": 0.0, "recall": 0.0, "f1": 0.0}
    cluster = {item: predicted.get(item, f"alone:{item}") for item in items}
    precision = recall = 0.0
    for item in items:
        same_predicted = {other for other in items if cluster[other] == cluster[item]}
        same_gold = {other for other in items if gold[other] == gold[item]}
        overlap = len(same_predicted & same_gold)
        precision += overlap / len(same_predicted)
        recall += overlap / len(same_gold)
    precision, recall = precision / len(items), recall / len(items)
    f1 = 2 * precision * recall / (precision + recall) if precision + recall else 0.0
    scores = {"precision": precision, "recall": recall, "f1": f1}
    return scores if exact else rounded(scores)


def rounded(scores):
    return {name: round(value, 3) for name, value in scores.items()}


def baselines(gold):
    singletons = {item: f"alone:{item}" for item in gold}
    one_group = {item: "all" for item in gold}
    return {
        "singletons": bcubed(singletons, gold),
        "one_group": bcubed(one_group, gold),
    }


def hard_checks(predicted, gold):
    results = []
    for group in gold.get("groups") or []:
        if group.get("tier") != "hard":
            continue
        required = group.get("members") or []
        allowed = set(required) | set(group.get("optional") or [])
        homes = {predicted.get(member) for member in required}
        problems = []
        if None in homes or len(homes) != 1:
            problems.append(
                f"required members are split across {sorted(map(str, homes))}"
            )
        else:
            home = homes.pop()
            extra = sorted(
                item
                for item, gid in predicted.items()
                if gid == home and item not in allowed
            )
            if extra:
                problems.append(f"{home} also holds {extra}")
        results.append(
            {"group": group["id"], "passed": not problems, "problems": problems}
        )
    return results


def fused(predicted, gold):
    found = []
    for gid in sorted(set(predicted.values())):
        sources = {
            gold[item]
            for item, home in predicted.items()
            if home == gid and item in gold
        }
        if len(sources) > 1:
            found.append(f"{gid} fuses {sorted(sources)}")
    return found


def stability(predictions, items):
    pairs = list(combinations(sorted(items), 2))
    if not pairs or len(predictions) < 2:
        return None
    flips = 0
    for first, second in pairs:
        labels = {
            p.get(first) is not None and p.get(first) == p.get(second)
            for p in predictions
        }
        flips += len(labels) > 1
    return round(flips / len(pairs), 3)


def scored_run(predicted, gold, scored):
    exact = bcubed(predicted, scored, exact=True)
    return {
        "bcubed": rounded(exact),
        "exact_precision": exact["precision"],
        "hard_checks": hard_checks(predicted, gold),
        "fused": fused(predicted, scored),
        "missing": sorted(item for item in scored if item not in predicted),
    }


def score(gold, groups_files):
    scored = gold_clusters(gold)
    predictions = [predicted_clusters(groups_file) for groups_file in groups_files]
    return {
        "baselines": baselines(scored),
        "runs": [scored_run(predicted, gold, scored) for predicted in predictions],
        "pair_flip_rate": stability(predictions, scored),
    }


def failures(result, min_precision):
    problems = []
    for index, run in enumerate(result["runs"], start=1):
        precision = run.get("exact_precision", run["bcubed"]["precision"])
        if precision < min_precision:
            problems.append(
                f"run {index}: precision {round(precision, 4)} < {min_precision}"
            )
        problems += [
            f"run {index}: {c['group']} failed"
            for c in run["hard_checks"]
            if not c["passed"]
        ]
        problems += [f"run {index}: {item}" for item in run["fused"]]
        if run.get("missing"):
            problems.append(f"run {index}: missing {run['missing']}")
    return problems


def main(argv=None) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("gold", type=Path)
    parser.add_argument("groups", type=Path, nargs="+")
    parser.add_argument("--min-precision", type=float)
    args = parser.parse_args(argv)
    try:
        gold = json.loads(args.gold.read_text())
        result = score(gold, [json.loads(path.read_text()) for path in args.groups])
    except (OSError, json.JSONDecodeError, InputError) as error:
        print(f"score_groups: {error}", file=sys.stderr)
        return 2
    if args.min_precision is not None:
        result["problems"] = failures(result, args.min_precision)
    print(json.dumps(result, indent=2))
    return int(bool(result.get("problems")))


if __name__ == "__main__":
    sys.exit(main())
