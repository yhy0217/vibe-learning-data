#!/usr/bin/env python3
"""Build and validate a run's failure-groups.json, the grouping stage's output.

The grouping stage runs after Report publishes and writes one product group per
root cause, the run's blocked scenarios by blocked_by and reason, and the
failing checks the executor classed as something other than a product defect.
The fields and rules live in the Group skill's references/failure-groups.md.

  failure_groups.py partition <test_run.json> --run-id <id> --out <work.json>
  failure_groups.py link <work.json>
  failure_groups.py key <work.json>
  failure_groups.py bucket <work.json> [--size 10]
  failure_groups.py agree <work.json>
  failure_groups.py assign <work.json>
  failure_groups.py verify <work.json>
  failure_groups.py write <work.json> --out <failure-groups.json> [--test-run <test_run.json>]
  failure_groups.py validate <failure-groups.json> [--test-run <test_run.json>]

partition sorts blocked scenarios into setup groups by their blocked_by and reason,
sets aside failing checks the executor classed as invalid checks or fixture,
automation or environment issues, and lists the rest as candidates for product
groups. link joins candidates whose notes say they match another scenario
("same as test-037").
key joins checks whose failure signatures match (references/signature.md).
bucket splits the rest into buckets of at most 10, similar checks adjacent, each
with three orders for the LLM to group; agree keeps the pairs that at least two
of the three proposals put together. assign adds a leftover check to a group
when both orders of the LLM's choice agree, verify splits out a member unless
both of its verdicts are keep, and write assembles and validates the final file.
validate prints {"ok": ..., "groups": ..., "problems": [...]} and exits 1 on any
problem; given test_run.json it also checks that every failing check and every
blocked scenario appears exactly once.
"""
import argparse
import hashlib
import json
import re
import sys
from collections import Counter
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[3] / "scripts"))
from check_report import BLOCKED_REASONS, judged_rows, scenario_tags  # noqa: E402

VERSION = 1
TIERS = ("link", "signature", "llm", "single")
EXCLUDED_CLASSES = (
    "invalid_check",
    "fixture_issue",
    "automation_issue",
    "environment_issue",
)
SETUP_PAIRS = [(None, None), (None, "timeout")]
SETUP_PAIRS += [(by, r) for by, reasons in BLOCKED_REASONS.items() for r in reasons]
DEFECT_LIMIT = 200


def describe(key):
    scenario_id, check_id = key
    return scenario_id if check_id is None else f"{scenario_id} check {check_id}"


def member_problems(member, label, check_required):
    if not isinstance(member, dict):
        return [f"{label}: member {member!r} is not an object"]
    problems = []
    if not isinstance(member.get("scenario_id"), str) or not member["scenario_id"]:
        problems.append(f"{label}: member without scenario_id")
    check_id = member.get("check_id")
    valid_id = isinstance(check_id, int) and not isinstance(check_id, bool)
    if check_id is not None and not (valid_id and check_id > 0):
        problems.append(f"{label}: check_id {check_id!r} is not a positive integer")
    if check_required and check_id is None:
        problems.append(f"{label}: member without check_id")
    return problems


def group_problems(group, label, setup):
    problems = []
    members = group.get("members")
    if not isinstance(members, list) or not members:
        problems.append(f"{label}: no members")
        members = []
    if group.get("count") != len(members):
        problems.append(f"{label}: count {group.get('count')!r} != {len(members)}")
    if setup:
        pair = (group.get("blocked_by"), group.get("reason"))
        if pair not in SETUP_PAIRS:
            problems.append(f"{label}: blocked_by and reason {pair!r} are not a pair")
        problems += [
            f"{label}: setup member {describe(key)} has a check_id"
            for key in map(member_key, members)
            if key[1] is not None
        ]
    else:
        defect = group.get("defect")
        if not isinstance(defect, str) or not defect.strip():
            problems.append(f"{label}: missing defect")
        elif len(defect) > DEFECT_LIMIT:
            problems.append(f"{label}: defect longer than {DEFECT_LIMIT} characters")
        if group.get("tier") not in TIERS:
            problems.append(f"{label}: tier {group.get('tier')!r} is not allowed")
    for member in members:
        problems += member_problems(member, label, check_required=False)
    return problems


def member_key(member):
    if not isinstance(member, dict):
        return (None, None)
    scenario_id, check_id = member.get("scenario_id"), member.get("check_id")
    valid_check = check_id is None or (
        isinstance(check_id, int) and not isinstance(check_id, bool)
    )
    return (
        scenario_id if isinstance(scenario_id, str) else None,
        check_id if valid_check else None,
    )


def as_list(value):
    return value if isinstance(value, list) else []


def as_dict(value):
    return value if isinstance(value, dict) else {}


def well_formed(member):
    return not member_problems(member, "", check_required=False)


def placed_keys(data):
    # Malformed members are reported by member_problems, so placement counts
    # only well-formed ones and never merges unrelated bad members into one key.
    members = []
    for field in ("product_groups", "setup_groups"):
        for group in as_list(data.get(field)):
            if isinstance(group, dict):
                members += as_list(group.get("members"))
    members += as_list(data.get("excluded"))
    return [member_key(m) for m in members if well_formed(m)]


def file_problems(data):
    if not isinstance(data, dict):
        return ["file is not a JSON object"]
    problems = []
    if data.get("version") != VERSION:
        problems.append(f"version {data.get('version')!r} is not {VERSION}")
    if not isinstance(data.get("run_id"), str) or not data["run_id"]:
        problems.append("missing run_id")
    ids = []
    for field in ("product_groups", "setup_groups"):
        groups = data.get(field, [])
        if not isinstance(groups, list):
            problems.append(f"{field} is not a list")
            continue
        for index, group in enumerate(groups):
            label = group.get("id") if isinstance(group, dict) else None
            if not isinstance(label, str) or not label:
                problems.append(f"{field}[{index}]: missing id")
                label = f"{field}[{index}]"
            ids.append(label)
            if isinstance(group, dict):
                problems += group_problems(group, label, field == "setup_groups")
    problems += [
        f"{gid}: duplicate id" for gid in sorted(set(ids)) if ids.count(gid) > 1
    ]
    if "excluded" in data and not isinstance(data["excluded"], list):
        problems.append("excluded is not a list")
    for entry in as_list(data.get("excluded")):
        problems += member_problems(entry, "excluded", check_required=True)
        if (
            isinstance(entry, dict)
            and entry.get("classification") not in EXCLUDED_CLASSES
        ):
            problems.append(
                f"excluded: {describe(member_key(entry))} has classification "
                f"{entry.get('classification')!r}"
            )
    keys = placed_keys(data)
    problems += [
        f"{describe(key)}: appears {keys.count(key)} times"
        for key in sorted(set(keys), key=str)
        if keys.count(key) > 1
    ]
    return problems


def expected_keys(run):
    expected = set()
    for scenario in run.get("scenarios") or []:
        if scenario.get("status") == "blocked":
            expected.add((scenario.get("id"), None))
        elif scenario.get("status") == "failed":
            for index, check in enumerate(judged_rows(scenario), start=1):
                if check.get("verdict") == "fail":
                    expected.add((scenario.get("id"), index))
    return expected


def coverage_problems(data, run):
    expected = expected_keys(run)
    placed = set(placed_keys(data))
    problems = [
        f"{describe(key)}: not placed" for key in sorted(expected - placed, key=str)
    ]
    problems += [
        f"{describe(key)}: not a failing check or blocked scenario in test_run.json"
        for key in sorted(placed - expected, key=str)
    ]
    return problems


def validate(groups_path, test_run_path=None):
    data = json.loads(Path(groups_path).read_text())
    problems = file_problems(data)
    if test_run_path and isinstance(data, dict):
        problems += coverage_problems(data, json.loads(Path(test_run_path).read_text()))
    groups = 0
    if isinstance(data, dict):
        groups = sum(
            len(data.get(field) or []) for field in ("product_groups", "setup_groups")
        )
    return groups, problems


SENTENCE_END = re.compile(r"(?<=[.;!?])\s+|\n+")
CLAUSE_END = re.compile(r"[,;]|\b(but|unlike|while|whereas|although)\b")
NEGATION = re.compile(r"\b(not|no|nor|never|cannot)\b|n['\u2019]t\b")


def setup_pair(scenario):
    return scenario_tags(scenario)


def latest_review(scenario, check_id):
    reviews = [
        review
        for review in scenario.get("failure_reviews") or []
        if review.get("check_id") == check_id
    ]
    return max(reviews, key=lambda review: review.get("attempt") or 0, default={})


def notes(scenario, check, review):
    parts = [check.get("evidence"), review.get("reason"), review.get("evidence")]
    parts.append(scenario.get("observations"))
    return "\n".join(part for part in parts if isinstance(part, str) and part)


def partition(run, run_id):
    setup, excluded, candidates = {}, [], []
    for scenario in run.get("scenarios") or []:
        sid = scenario.get("id")
        if scenario.get("status") == "blocked":
            pair = setup_pair(scenario)
            setup.setdefault(pair, []).append({"scenario_id": sid, "check_id": None})
            continue
        if scenario.get("status") != "failed":
            continue
        for index, check in enumerate(judged_rows(scenario), start=1):
            if check.get("verdict") != "fail":
                continue
            review = latest_review(scenario, index)
            classification = review.get("classification") or "unconfirmed"
            member = {"scenario_id": sid, "check_id": index}
            if classification in EXCLUDED_CLASSES:
                excluded.append({**member, "classification": classification})
            else:
                text = notes(scenario, check, review)
                candidate = {**member, "classification": classification, "notes": text}
                if "surface" in check:
                    candidate["surface"] = check["surface"]
                candidates.append(candidate)
    pairs = sorted(setup, key=lambda pair: tuple(value or "" for value in pair))
    setup_groups = [
        {
            "id": f"s{number}",
            "blocked_by": pair[0],
            "reason": pair[1],
            "count": len(setup[pair]),
            "members": setup[pair],
        }
        for number, pair in enumerate(pairs, start=1)
    ]
    return {
        "version": VERSION,
        "run_id": run_id,
        "product_groups": [],
        "setup_groups": setup_groups,
        "excluded": excluded,
        "candidates": candidates,
    }


def referenced_scenarios(text, scenario_ids, own):
    # A reference reads "same ... as|in|like <scenario>" within one clause, with no
    # negation earlier in that clause.
    found = set()
    for sentence in SENTENCE_END.split(text.lower()):
        for same in re.finditer(r"\bsame\b", sentence):
            before = sentence[: same.start()]
            starts = [end.end() for end in CLAUSE_END.finditer(before)]
            if NEGATION.search(before[starts[-1] if starts else 0 :]):
                continue
            rest = sentence[same.end() :]
            end = CLAUSE_END.search(rest)
            clause = rest[: end.start()] if end else rest
            for other in scenario_ids:
                name = re.escape(other.lower())
                pattern = rf"\b(as|in|like)\b.*(?<![\w-]){name}(?![\w-])"
                if other != own and re.search(pattern, clause):
                    found.add(other)
    return found


def link(work):
    remember(work)
    candidates = work.get("candidates") or []
    keys = [member_key(candidate) for candidate in candidates]
    by_scenario = {}
    for key in keys:
        if isinstance(key[0], str):
            by_scenario.setdefault(key[0], []).append(key)
    failing = {}
    for key in keys + [member_key(e) for e in work.get("excluded") or []]:
        failing[key[0]] = failing.get(key[0], 0) + 1
    parent = {key: key for key in keys}

    def root(key):
        while parent[key] != key:
            key = parent[key]
        return key

    for candidate, key in zip(candidates, keys):
        # Notes from a scenario with several failing checks may be about any of them.
        if key[0] not in by_scenario or failing[key[0]] > 1:
            continue
        for other in referenced_scenarios(
            candidate.get("notes") or "", by_scenario, key[0]
        ):
            if failing[other] == 1:
                parent[root(by_scenario[other][0])] = root(key)
    clusters = {}
    for key in keys:
        clusters.setdefault(root(key), []).append(key)
    linked = [members for members in clusters.values() if len(members) > 1]
    first = len(work.get("product_groups") or []) + 1
    work["product_groups"] = (work.get("product_groups") or []) + [
        {
            "id": f"g{first + offset}",
            "defect": None,
            "tier": "link",
            "count": len(members),
            "members": [{"scenario_id": sid, "check_id": cid} for sid, cid in members],
        }
        for offset, members in enumerate(linked)
    ]
    grouped = {key for members in linked for key in members}
    work["candidates"] = [c for c in candidates if member_key(c) not in grouped]
    return work


SIGNATURE_FIELDS = ("surface", "action", "entity", "field", "mismatch")
MISMATCHES = (
    "not_persisted",
    "wrong_value",
    "missing",
    "unexpected",
    "not_rejected",
    "wrongly_rejected",
    "error",
    "wrong_copy",
)
ID_SEGMENT = re.compile(r"^(:.+|\d+|[a-z]{1,3}_[a-z0-9]{6,}|[0-9a-f-]{16,})$")


def slug(value):
    return re.sub(r"[^a-z0-9]+", "_", str(value or "").lower()).strip("_")


def strip_param_patterns(path):
    kept, depth = [], 0
    for char in path:
        if depth:
            depth += {"(": 1, ")": -1}.get(char, 0)
        elif char == "(" and re.search(r":\w+$", "".join(kept)):
            depth = 1
        else:
            kept.append(char)
    return "".join(kept)


def surface_template(value):
    path = strip_param_patterns(str(value or "").strip().lower())
    path = re.split(r"[?#]", path)[0]
    if not path.startswith("/"):
        return slug(path)
    path = path.rstrip("/") or "/"
    segments = [":param" if ID_SEGMENT.match(s) else s for s in path.split("/")]
    return "/".join(segments)


def signature_key(signature):
    if not isinstance(signature, dict):
        return None
    surface = surface_template(signature.get("surface"))
    rest = tuple(slug(signature.get(field)) for field in SIGNATURE_FIELDS[1:])
    if not surface or not all(rest) or rest[-1] not in MISMATCHES:
        return None
    return (surface, *rest)


def next_group_number(groups):
    numbers = [
        int(g["id"][1:]) for g in groups if re.fullmatch(r"g\d+", str(g.get("id")))
    ]
    return max(numbers, default=0) + 1


def ref(member):
    return f"{member.get('scenario_id')}#{member.get('check_id')}"


def member_of(item):
    return {"scenario_id": item["scenario_id"], "check_id": item["check_id"]}


def connected(items, pairs):
    parent = {item: item for item in items}

    def root(item):
        while parent[item] != item:
            item = parent[item]
        return item

    for first, second in pairs:
        parent[root(second)] = root(first)
    clusters = {}
    for item in items:
        clusters.setdefault(root(item), []).append(item)
    return list(clusters.values())


def apply_signatures(work):
    remember(work)
    signatures = work.get("signatures") or {}

    def key_of(member):
        return signature_key(signatures.get(ref(member)))

    nodes = [(group, group["members"]) for group in work.get("product_groups") or []]
    nodes += [(None, [candidate]) for candidate in work.get("candidates") or []]
    first_with_key, pairs = {}, []
    for index, (_, members) in enumerate(nodes):
        for key in filter(None, map(key_of, members)):
            pairs.append((first_with_key.setdefault(key, index), index))
    groups, candidates = [], []
    number = next_group_number(work.get("product_groups") or [])
    for indexes in connected(range(len(nodes)), pairs):
        existing = [nodes[i][0] for i in indexes if nodes[i][0] is not None]
        if len(indexes) == 1 and not existing:
            candidates.append(nodes[indexes[0]][1][0])
            continue
        members = [member_of(m) for i in indexes for m in nodes[i][1]]
        if existing:
            group = existing[0]
        else:
            shared = key_of(members[0])
            group = {"id": f"g{number}", "defect": None, "tier": "signature"}
            group["signature"] = dict(zip(SIGNATURE_FIELDS, shared))
            number += 1
        groups.append({**group, "count": len(members), "members": members})
    work["product_groups"] = groups
    work["candidates"] = candidates
    return work


def unsigned(work):
    signatures = work.get("signatures") or {}
    return [
        c
        for c in work.get("candidates") or []
        if signature_key(signatures.get(ref(c))) is None
    ]


BUCKET_SIZE = 10
ORDERS = 3


def stable_hash(text):
    return hashlib.sha256(text.encode()).hexdigest()


def bucket_sort_key(candidate, signatures):
    # Page sorts last, so checks that differ only in page stay adjacent.
    signature = signatures.get(ref(candidate))
    key = ()
    if isinstance(signature, dict):
        rest = tuple(slug(signature.get(field)) for field in SIGNATURE_FIELDS[1:])
        key = rest + (surface_template(signature.get("surface")),)
    return (
        not any(key),
        key,
        str(candidate.get("scenario_id")),
        candidate.get("check_id") or 0,
    )


def make_buckets(work, size=BUCKET_SIZE):
    signatures = work.get("signatures") or {}
    ordered = sorted(
        work.get("candidates") or [], key=lambda c: bucket_sort_key(c, signatures)
    )
    refs = [ref(candidate) for candidate in ordered]
    buckets = []
    for start in range(0, len(refs), size):
        bucket_id = f"b{len(buckets) + 1}"
        members = refs[start : start + size]
        orders = [members]
        for number in range(1, ORDERS if len(members) > 2 else 1):
            seed = f"{work.get('run_id')}:{bucket_id}:{number}"
            orders.append(sorted(members, key=lambda m: stable_hash(f"{seed}:{m}")))
        buckets.append({"id": bucket_id, "members": members, "orders": orders})
    work["buckets"] = buckets
    return work


def proposal_groups(partition):
    return [group for group in as_list(partition) if isinstance(group, dict)]


def proposal_members(group):
    return {
        member for member in as_list(group.get("members")) if isinstance(member, str)
    }


def agreed_clusters(members, partitions):
    together = Counter()
    for partition in partitions:
        pairs = set()
        for group in proposal_groups(partition):
            inside = sorted(proposal_members(group) & set(members))
            for index, first in enumerate(inside):
                pairs.update((first, second) for second in inside[index + 1 :])
        together.update(pairs)
    needed = len(partitions) // 2 + 1
    agreed = [pair for pair, count in together.items() if count >= needed]
    return [cluster for cluster in connected(members, agreed) if len(cluster) > 1]


def best_defect(cluster, partitions):
    best, best_overlap = None, 0
    for partition in partitions:
        for group in proposal_groups(partition):
            overlap = len(proposal_members(group) & set(cluster))
            defect = group.get("defect")
            usable = isinstance(defect, str) and 0 < len(defect.strip()) <= DEFECT_LIMIT
            if overlap > best_overlap and usable:
                best, best_overlap = group["defect"], overlap
    return best


def agree(work):
    remember(work)
    by_ref = {ref(candidate): candidate for candidate in work.get("candidates") or []}
    proposals = as_dict(work.get("proposals"))
    groups = work.get("product_groups") or []
    number = next_group_number(groups)
    grouped = set()
    for bucket in work.get("buckets") or []:
        partitions = as_list(proposals.get(bucket["id"]))
        if len(partitions) < len(bucket.get("orders") or [None] * ORDERS):
            continue
        members = [member for member in bucket["members"] if member in by_ref]
        for cluster in agreed_clusters(members, partitions):
            groups.append(
                {
                    "id": f"g{number}",
                    "defect": best_defect(cluster, partitions),
                    "tier": "llm",
                    "count": len(cluster),
                    "members": [member_of(by_ref[r]) for r in cluster],
                }
            )
            number += 1
            grouped.update(cluster)
    work["product_groups"] = groups
    work["candidates"] = [
        c for c in work.get("candidates") or [] if ref(c) not in grouped
    ]
    return work


def agreed_vote(votes, one_is_enough):
    votes = list(votes or [])
    if len(votes) == 2 and votes[0] == votes[1]:
        return votes[0]
    return votes[0] if one_is_enough and len(votes) == 1 else None


def assign(work):
    remember(work)
    groups = {group["id"]: group for group in work.get("product_groups") or []}
    choices = work.get("assignments") or {}
    left = []
    for candidate in work.get("candidates") or []:
        target = agreed_vote(choices.get(ref(candidate)), len(groups) <= 1)
        if isinstance(target, str) and target in groups:
            group = groups[target]
            group["members"] = group["members"] + [member_of(candidate)]
            group["count"] = len(group["members"])
        else:
            left.append(candidate)
    work["candidates"] = left
    return work


EVIDENCE_FIELDS = ("classification", "notes", "surface")


def remember(work):
    # Keep each candidate's evidence in case verify returns it to candidates.
    evidence = work.setdefault("evidence", {})
    for candidate in work.get("candidates") or []:
        evidence.setdefault(
            ref(candidate),
            {k: candidate[k] for k in EVIDENCE_FIELDS if k in candidate},
        )


def returned(member, work):
    return {**member_of(member), **(work.get("evidence") or {}).get(ref(member), {})}


def verify(work):
    verdicts = as_dict(work.get("verdicts"))
    kept_groups, split_out = [], []
    for group in work.get("product_groups") or []:
        judged = as_dict(verdicts.get(group["id"]))
        one_is_enough = len(group["members"]) <= 2
        kept = []
        for member in group["members"]:
            if agreed_vote(judged.get(ref(member)), one_is_enough) == "keep":
                kept.append(member)
            else:
                split_out.append(returned(member, work))
        if len(kept) > 1:
            kept_groups.append({**group, "count": len(kept), "members": kept})
        else:
            split_out += [returned(member, work) for member in kept]
    work["product_groups"] = kept_groups
    work["candidates"] = (work.get("candidates") or []) + split_out
    return work


def finished_groups(work):
    defects = work.get("defects") or {}
    groups = []
    for group in work.get("product_groups") or []:
        fields = {key: group[key] for key in ("id", "tier", "count", "members")}
        if group.get("signature"):
            fields["signature"] = group["signature"]
        groups.append(
            {**fields, "defect": group.get("defect") or defects.get(group["id"])}
        )
    number = next_group_number(groups)
    for offset, candidate in enumerate(work.get("candidates") or []):
        groups.append(
            {
                "id": f"g{number + offset}",
                "tier": "single",
                "count": 1,
                "members": [member_of(candidate)],
                "defect": defects.get(ref(candidate)),
            }
        )
    return groups


def write(work):
    return {
        "version": VERSION,
        "run_id": work.get("run_id"),
        "product_groups": finished_groups(work),
        "setup_groups": work.get("setup_groups") or [],
        "excluded": work.get("excluded") or [],
    }


def positive_int(text):
    value = int(text)
    if value < 1:
        raise argparse.ArgumentTypeError(f"must be at least 1, not {value}")
    return value


def read_json(path):
    return json.loads(path.read_text())


def write_json(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2) + "\n")


def counts(work):
    fields = ("product_groups", "setup_groups", "excluded", "candidates")
    return {field: len(work[field]) for field in fields}


def update_work(path, step):
    work = step(read_json(path))
    write_json(path, work)
    return work


def run_partition(args):
    work = partition(read_json(args.test_run), args.run_id)
    write_json(args.out, work)
    return counts(work)


def run_link(args):
    return counts(update_work(args.work, link))


def run_key(args):
    work = update_work(args.work, apply_signatures)
    return {**counts(work), "unsigned": len(unsigned(work))}


def run_bucket(args):
    work = update_work(args.work, lambda work: make_buckets(work, args.size))
    return {**counts(work), "buckets": len(work["buckets"])}


def run_agree(args):
    return counts(update_work(args.work, agree))


def run_assign(args):
    return counts(update_work(args.work, assign))


def run_verify(args):
    return counts(update_work(args.work, verify))


def validation(path, test_run):
    groups, problems = validate(path, test_run)
    return {"ok": not problems, "groups": groups, "problems": problems}


def run_write(args):
    write_json(args.out, write(read_json(args.work)))
    return validation(args.out, args.test_run)


def run_validate(args):
    return validation(args.groups, args.test_run)


def main(argv=None) -> int:
    parser = argparse.ArgumentParser()
    commands = parser.add_subparsers(dest="command", required=True)
    split = commands.add_parser("partition")
    split.add_argument("test_run", type=Path)
    split.add_argument("--run-id", required=True)
    split.add_argument("--out", type=Path, required=True)
    split.set_defaults(run=run_partition)

    def work_command(name, run):
        command = commands.add_parser(name)
        command.add_argument("work", type=Path)
        command.set_defaults(run=run)
        return command

    work_command("link", run_link)
    work_command("key", run_key)
    bucket = work_command("bucket", run_bucket)
    bucket.add_argument("--size", type=positive_int, default=BUCKET_SIZE)
    work_command("agree", run_agree)
    work_command("assign", run_assign)
    work_command("verify", run_verify)
    final = work_command("write", run_write)
    final.add_argument("--out", type=Path, required=True)
    final.add_argument("--test-run", type=Path)
    check = commands.add_parser("validate")
    check.add_argument("groups", type=Path)
    check.add_argument("--test-run", type=Path)
    check.set_defaults(run=run_validate)
    args = parser.parse_args(argv)
    result = args.run(args)
    print(json.dumps(result, indent=2))
    return int(result.get("ok") is False)


if __name__ == "__main__":
    sys.exit(main())
