#!/usr/bin/env python3
"""
Generate analysis artifacts for splitting a monolithic Bazel target into
smaller, more parallel-friendly packages.

Produces TSV files in <service>/analysis/:
  - import_graph.tsv       Package-level import graph (source_pkg -> target_pkg, count)
  - cycles.tsv             Circular dependency report
  - internal_crossings.tsv Internal visibility crossings at package boundaries
  - entities.tsv           Files with @Entity / persistence annotations
  - guice_modules.tsv      Guice module map (module -> installs)
  - file_counts.tsv        File counts per directory

Usage:
    python3 .agents/skills/split-bazel-targets/scripts/generate_artifacts.py <service-dir>

Examples:
    python3 .agents/skills/split-bazel-targets/scripts/generate_artifacts.py search
    python3 .agents/skills/split-bazel-targets/scripts/generate_artifacts.py ads-server
    python3 .agents/skills/split-bazel-targets/scripts/generate_artifacts.py payments --src-subdir src/main/kotlin
"""

import argparse
import re
import sys
from collections import defaultdict
from pathlib import Path
from typing import Optional

REPO_ROOT = Path(__file__).resolve().parents[4]


def discover_monolith_package_roots(src_dir: Path) -> list[str]:
    """Auto-discover top-level package prefixes from the source tree.

    Walks the directory tree from the source root to find the deepest
    common package prefixes that contain .kt files. This replaces the
    need for a hardcoded list of package roots.
    """
    roots = set()
    for kt_file in src_dir.rglob("*.kt"):
        rel = kt_file.relative_to(src_dir)
        parts = list(rel.parent.parts)
        if len(parts) >= 3:
            roots.add(".".join(parts[:3]))
        elif len(parts) >= 2:
            roots.add(".".join(parts[:2]))
    return sorted(roots)


def package_from_path(file_path: Path, src_dir: Path) -> str:
    """Derive Java/Kotlin package from file path relative to source root."""
    rel = file_path.relative_to(src_dir)
    return ".".join(rel.parent.parts)


def find_primary_package_prefix(src_dir: Path, service_name: str) -> Optional[str]:
    """Find the primary package prefix for normalization.

    Looks for the most common top-level package that matches the service name.
    Falls back to the most common package prefix if no match found.
    """
    pkg_counts = defaultdict(int)
    for kt_file in src_dir.rglob("*.kt"):
        rel = kt_file.relative_to(src_dir)
        parts = list(rel.parent.parts)
        if len(parts) >= 3:
            pkg_counts[".".join(parts[:3])] += 1

    # Try to find a prefix matching the service name (with hyphens -> dots/underscores)
    service_variants = [
        service_name.replace("-", "."),
        service_name.replace("-", "_"),
        service_name.replace("-", ""),
    ]
    for prefix, _count in sorted(pkg_counts.items(), key=lambda x: -x[1]):
        last_part = prefix.rsplit(".", 1)[-1]
        if last_part in service_variants:
            return prefix

    # Fall back to most common prefix
    if pkg_counts:
        return max(pkg_counts, key=pkg_counts.get)
    return None


def normalize_package(pkg: str, primary_prefix: Optional[str], depth: int = 3) -> str:
    """Normalize a package to a consistent grouping depth.

    For packages matching the primary prefix: use `depth` segments after the prefix.
    For other packages: use the full package up to depth segments after the
    second-level prefix (com.faire).
    """
    parts = pkg.split(".")
    if primary_prefix:
        prefix_parts = primary_prefix.split(".")
        prefix_len = len(prefix_parts)
        if parts[:prefix_len] == prefix_parts:
            return ".".join(parts[: prefix_len + depth])

    if len(parts) >= 2:
        return ".".join(parts[: 2 + min(depth, len(parts) - 2)])
    return pkg


def is_monolith_package(pkg: str, package_roots: list[str]) -> bool:
    """Check if a package belongs to the monolith source tree."""
    return any(pkg.startswith(root) for root in package_roots)


def find_all_kt_files(src_dir: Path) -> list[Path]:
    """Find all .kt files in the source directory."""
    return sorted(src_dir.rglob("*.kt"))


def parse_imports(file_path: Path) -> list[str]:
    """Extract import statements from a Kotlin file."""
    imports = []
    try:
        with open(file_path, "r", encoding="utf-8", errors="replace") as f:
            for line in f:
                line = line.strip()
                if line.startswith("import "):
                    imported = line.split()[1].rstrip(";")
                    imports.append(imported)
                elif (
                    line.startswith("package ")
                    or line.startswith("class ")
                    or line.startswith("object ")
                ):
                    if imports:
                        if not line.startswith("package "):
                            break
    except (OSError, UnicodeDecodeError):
        pass
    return imports


def parse_internal_declarations(file_path: Path) -> list[tuple[str, str]]:
    """Find internal declarations in a Kotlin file. Returns [(name, kind)]."""
    declarations = []
    try:
        with open(file_path, "r", encoding="utf-8", errors="replace") as f:
            for line in f:
                stripped = line.strip()
                m = re.match(
                    r"(?:(?:abstract|open|data|sealed|inline|value)\s+)*"
                    r"internal\s+"
                    r"(?:(?:abstract|open|data|sealed|inline|value|suspend|operator|infix)\s+)*"
                    r"(class|fun|val|var|object|interface|enum|typealias)\s+"
                    r"(\w+)",
                    stripped,
                )
                if m:
                    kind, name = m.group(1), m.group(2)
                    declarations.append((name, kind))
                m2 = re.match(r"internal\s+const\s+val\s+(\w+)", stripped)
                if m2:
                    declarations.append((m2.group(1), "const val"))
    except (OSError, UnicodeDecodeError):
        pass
    return declarations


def parse_entity_annotations(file_path: Path) -> list[str]:
    """Check for persistence-related annotations."""
    annotations = []
    target_annotations = {
        "@Entity",
        "@MappedSuperclass",
        "@Embeddable",
        "@Table",
        "@YawnEntity",
    }
    try:
        with open(file_path, "r", encoding="utf-8", errors="replace") as f:
            for line in f:
                stripped = line.strip()
                for ann in target_annotations:
                    if ann in stripped:
                        annotations.append(ann)
    except (OSError, UnicodeDecodeError):
        pass
    return list(set(annotations))


def parse_guice_installs(file_path: Path) -> list[str]:
    """Extract install() calls from a Guice module file."""
    installs = []
    try:
        with open(file_path, "r", encoding="utf-8", errors="replace") as f:
            content = f.read()
            for m in re.finditer(r"install\(\s*(\w+?)(?:\(\))?\s*\)", content):
                installs.append(m.group(1))
    except (OSError, UnicodeDecodeError):
        pass
    return installs


def build_package_to_files_map(
    kt_files: list[Path], src_dir: Path
) -> dict[str, list[Path]]:
    """Map each package to its files."""
    pkg_files = defaultdict(list)
    for f in kt_files:
        pkg = package_from_path(f, src_dir)
        pkg_files[pkg].append(f)
    return dict(pkg_files)


def resolve_import_to_package(imported: str, all_packages: set[str]) -> Optional[str]:
    """Resolve an import statement to a monolith package, if applicable."""
    parts = imported.split(".")
    for i in range(len(parts) - 1, 1, -1):
        candidate = ".".join(parts[:i])
        if candidate in all_packages:
            return candidate
    return None


# ──────────────────────────────────────────────────────────────────────
# Artifact generators
# ──────────────────────────────────────────────────────────────────────


def generate_import_graph(
    kt_files: list[Path],
    all_packages: set[str],
    package_roots: list[str],
    src_dir: Path,
) -> list[tuple[str, str, int]]:
    """Build package-level import graph. Returns [(src_pkg, tgt_pkg, count)]."""
    edges = defaultdict(int)
    for f in kt_files:
        src_pkg = package_from_path(f, src_dir)
        for imp in parse_imports(f):
            if not is_monolith_package(imp, package_roots):
                continue
            tgt_pkg = resolve_import_to_package(imp, all_packages)
            if tgt_pkg and tgt_pkg != src_pkg:
                edges[(src_pkg, tgt_pkg)] += 1
    return [(s, t, c) for (s, t), c in sorted(edges.items(), key=lambda x: -x[1])]


def generate_normalized_import_graph(
    raw_edges: list[tuple[str, str, int]], primary_prefix: Optional[str], depth: int = 1
) -> list[tuple[str, str, int]]:
    """Aggregate import graph at a normalized package depth."""
    agg = defaultdict(int)
    for src, tgt, cnt in raw_edges:
        ns = normalize_package(src, primary_prefix, depth)
        nt = normalize_package(tgt, primary_prefix, depth)
        if ns != nt:
            agg[(ns, nt)] += cnt
    return [(s, t, c) for (s, t), c in sorted(agg.items(), key=lambda x: -x[1])]


def find_cycles(edges: list[tuple[str, str, int]]) -> list[list[str]]:
    """Find strongly connected components (Tarjan's algorithm)."""
    graph = defaultdict(set)
    for src, tgt, _ in edges:
        graph[src].add(tgt)

    all_nodes = set()
    for src, tgt, _ in edges:
        all_nodes.add(src)
        all_nodes.add(tgt)

    index_counter = [0]
    stack = []
    lowlink = {}
    index = {}
    on_stack = set()
    sccs = []

    def strongconnect(v):
        index[v] = index_counter[0]
        lowlink[v] = index_counter[0]
        index_counter[0] += 1
        stack.append(v)
        on_stack.add(v)

        for w in graph.get(v, []):
            if w not in index:
                strongconnect(w)
                lowlink[v] = min(lowlink[v], lowlink[w])
            elif w in on_stack:
                lowlink[v] = min(lowlink[v], index[w])

        if lowlink[v] == index[v]:
            scc = []
            while True:
                w = stack.pop()
                on_stack.remove(w)
                scc.append(w)
                if w == v:
                    break
            if len(scc) > 1:
                sccs.append(sorted(scc))

    for node in sorted(all_nodes):
        if node not in index:
            strongconnect(node)

    return sccs


def generate_internal_crossings(
    kt_files: list[Path], all_packages: set[str], src_dir: Path
) -> list[tuple[str, str, str, list[str]]]:
    """Find internal declarations consumed outside their package.
    Returns [(file_path, decl_name, kind, [consumer_files])]."""
    decl_index = {}  # (pkg, name) -> (file_path, kind)
    for f in kt_files:
        pkg = package_from_path(f, src_dir)
        for name, kind in parse_internal_declarations(f):
            decl_index[(pkg, name)] = (str(f.relative_to(REPO_ROOT)), kind)

    crossings = defaultdict(list)  # (pkg, name) -> [consumer_file_paths]
    for f in kt_files:
        consumer_pkg = package_from_path(f, src_dir)
        for imp in parse_imports(f):
            simple_name = imp.rsplit(".", 1)[-1]
            imp_pkg = resolve_import_to_package(imp, all_packages)
            if imp_pkg and imp_pkg != consumer_pkg:
                key = (imp_pkg, simple_name)
                if key in decl_index:
                    crossings[key].append(str(f.relative_to(REPO_ROOT)))

    results = []
    for (pkg, name), consumers in sorted(crossings.items()):
        file_path, kind = decl_index[(pkg, name)]
        results.append((file_path, name, kind, consumers))
    return results


def generate_entity_inventory(
    kt_files: list[Path], src_dir: Path
) -> list[tuple[str, str, list[str]]]:
    """Find files with entity annotations. Returns [(file_path, package, [annotations])]."""
    results = []
    for f in kt_files:
        anns = parse_entity_annotations(f)
        if anns:
            pkg = package_from_path(f, src_dir)
            results.append((str(f.relative_to(REPO_ROOT)), pkg, anns))
    return sorted(results)


def generate_guice_module_map(
    kt_files: list[Path], src_dir: Path
) -> list[tuple[str, str, list[str]]]:
    """Find Guice modules and their installs. Returns [(file_path, package, [installs])]."""
    results = []
    for f in kt_files:
        if f.name.endswith("Module.kt"):
            pkg = package_from_path(f, src_dir)
            installs = parse_guice_installs(f)
            results.append((str(f.relative_to(REPO_ROOT)), pkg, installs))
    return sorted(results)


def generate_file_counts(kt_files: list[Path]) -> list[tuple[str, int]]:
    """Count .kt files per directory. Returns [(dir_path, count)]."""
    counts = defaultdict(int)
    for f in kt_files:
        dir_path = str(f.parent.relative_to(REPO_ROOT))
        counts[dir_path] += 1
    return sorted(counts.items(), key=lambda x: -x[1])


# ──────────────────────────────────────────────────────────────────────
# Output writers
# ──────────────────────────────────────────────────────────────────────


def write_import_graph(
    edges: list[tuple[str, str, int]], output_dir: Path, filename: str
):
    path = output_dir / filename
    with open(path, "w") as f:
        f.write("source_package\ttarget_package\timport_count\n")
        for src, tgt, cnt in edges:
            f.write(f"{src}\t{tgt}\t{cnt}\n")
    print(f"  Wrote {len(edges)} edges to {path}")


def write_cycles(
    sccs: list[list[str]],
    raw_edges: list[tuple[str, str, int]],
    output_dir: Path,
    filename: str,
):
    path = output_dir / filename
    edge_lookup = defaultdict(int)
    for s, t, c in raw_edges:
        edge_lookup[(s, t)] = c
    with open(path, "w") as f:
        for i, scc in enumerate(sccs, 1):
            f.write(f"CYCLE {i}: {' <-> '.join(scc)}\n")
            for a in scc:
                for b in scc:
                    if a != b and edge_lookup[(a, b)] > 0:
                        f.write(f"  {a} -> {b} ({edge_lookup[(a, b)]} imports)\n")
            f.write("\n")
    print(f"  Wrote {len(sccs)} cycles to {path}")


def write_internal_crossings(
    crossings: list[tuple[str, str, str, list[str]]], output_dir: Path, filename: str
):
    path = output_dir / filename
    with open(path, "w") as f:
        f.write(
            "file_path\tdeclaration\tkind\texternal_consumer_count\texternal_consumers\n"
        )
        for file_path, name, kind, consumers in crossings:
            f.write(
                f"{file_path}\t{name}\t{kind}\t{len(consumers)}\t{';'.join(consumers)}\n"
            )
    print(f"  Wrote {len(crossings)} internal crossings to {path}")


def write_entities(
    entities: list[tuple[str, str, list[str]]], output_dir: Path, filename: str
):
    path = output_dir / filename
    with open(path, "w") as f:
        f.write("file_path\tpackage\tannotations\n")
        for file_path, pkg, anns in entities:
            f.write(f"{file_path}\t{pkg}\t{';'.join(anns)}\n")
    print(f"  Wrote {len(entities)} entity files to {path}")


def write_guice_modules(
    modules: list[tuple[str, str, list[str]]], output_dir: Path, filename: str
):
    path = output_dir / filename
    with open(path, "w") as f:
        f.write("file_path\tpackage\tinstalls\n")
        for file_path, pkg, installs in modules:
            f.write(f"{file_path}\t{pkg}\t{';'.join(installs)}\n")
    print(f"  Wrote {len(modules)} module files to {path}")


def write_file_counts(counts: list[tuple[str, int]], output_dir: Path, filename: str):
    path = output_dir / filename
    with open(path, "w") as f:
        f.write("directory\tfile_count\n")
        for dir_path, cnt in counts:
            f.write(f"{dir_path}\t{cnt}\n")
    print(f"  Wrote {len(counts)} directories to {path}")


# ──────────────────────────────────────────────────────────────────────
# Main
# ──────────────────────────────────────────────────────────────────────


def main():
    parser = argparse.ArgumentParser(
        description="Generate analysis artifacts for splitting a monolithic Bazel target.",
        epilog="Example: python3 .agents/skills/split-bazel-targets/scripts/generate_artifacts.py search",
    )
    parser.add_argument(
        "service_dir",
        help="Service directory relative to repo root (e.g., 'search', 'ads-server')",
    )
    parser.add_argument(
        "--src-subdir",
        default="src/main/kotlin",
        help="Source subdirectory within the service (default: src/main/kotlin)",
    )
    args = parser.parse_args()

    service_dir = REPO_ROOT / args.service_dir
    if not service_dir.is_dir():
        print(f"Error: {service_dir} is not a directory", file=sys.stderr)
        sys.exit(1)

    src_dir = service_dir / args.src_subdir
    if not src_dir.is_dir():
        print(f"Error: {src_dir} is not a directory", file=sys.stderr)
        sys.exit(1)

    output_dir = service_dir / "analysis"
    output_dir.mkdir(parents=True, exist_ok=True)

    service_name = args.service_dir.replace("/", "-")

    print(f"Analyzing {service_name} at {src_dir}...")

    # Auto-discover package roots
    package_roots = discover_monolith_package_roots(src_dir)
    print(
        f"  Discovered {len(package_roots)} package roots: {', '.join(package_roots[:10])}{'...' if len(package_roots) > 10 else ''}"
    )

    # Find primary prefix for normalization
    primary_prefix = find_primary_package_prefix(src_dir, service_name)
    print(f"  Primary package prefix: {primary_prefix}")

    print("\nFinding all .kt files...")
    kt_files = find_all_kt_files(src_dir)
    print(f"  Found {len(kt_files)} files")

    pkg_to_files = build_package_to_files_map(kt_files, src_dir)
    all_packages = set(pkg_to_files.keys())
    print(f"  Found {len(all_packages)} unique packages")

    # 1. Import graph (raw and normalized)
    print("\nGenerating import graph...")
    raw_edges = generate_import_graph(kt_files, all_packages, package_roots, src_dir)
    write_import_graph(raw_edges, output_dir, "import_graph_raw.tsv")

    norm_edges_d1 = generate_normalized_import_graph(raw_edges, primary_prefix, depth=1)
    write_import_graph(norm_edges_d1, output_dir, "import_graph.tsv")

    norm_edges_d2 = generate_normalized_import_graph(raw_edges, primary_prefix, depth=2)
    write_import_graph(norm_edges_d2, output_dir, "import_graph_depth2.tsv")

    # 2. Cycle detection
    print("\nDetecting cycles...")
    sccs = find_cycles(norm_edges_d1)
    write_cycles(sccs, norm_edges_d1, output_dir, "cycles.tsv")

    sccs_d2 = find_cycles(norm_edges_d2)
    write_cycles(sccs_d2, norm_edges_d2, output_dir, "cycles_depth2.tsv")

    # 3. Internal visibility crossings
    print("\nAnalyzing internal visibility crossings...")
    crossings = generate_internal_crossings(kt_files, all_packages, src_dir)
    write_internal_crossings(crossings, output_dir, "internal_crossings.tsv")

    # 4. Entity inventory
    print("\nScanning for entity annotations...")
    entities = generate_entity_inventory(kt_files, src_dir)
    write_entities(entities, output_dir, "entities.tsv")

    # 5. Guice module map
    print("\nMapping Guice modules...")
    modules = generate_guice_module_map(kt_files, src_dir)
    write_guice_modules(modules, output_dir, "guice_modules.tsv")

    # 6. File counts
    print("\nCounting files per directory...")
    counts = generate_file_counts(kt_files)
    write_file_counts(counts, output_dir, "file_counts.tsv")

    print(f"\nAll artifacts written to {output_dir}/")
    print("\nSummary:")
    print(f"  Total .kt files: {len(kt_files)}")
    print(f"  Total packages: {len(all_packages)}")
    print(f"  Raw import edges: {len(raw_edges)}")
    print(f"  Normalized edges (depth=1): {len(norm_edges_d1)}")
    print(f"  Cycles (depth=1): {len(sccs)}")
    print(f"  Cycles (depth=2): {len(sccs_d2)}")
    print(f"  Internal crossings: {len(crossings)}")
    print(f"  Entity files: {len(entities)}")
    print(f"  Guice modules: {len(modules)}")

    print("\nTop 20 largest directories:")
    for dir_path, cnt in counts[:20]:
        print(f"  {cnt:4d} files  {dir_path}")


if __name__ == "__main__":
    main()
