#!/usr/bin/env python3
"""Materialize exact JVM fixture dependencies from Maven Central.

This does not use or alter the Android build's Gradle cache. It builds the
small subset of the modules-2/files-2.1 shape expected by the fixture
scripts, with one verified artifact per coordinate. No credentials,
plugins, dependency graph or unpinned versions are involved.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import subprocess
import tempfile
from pathlib import Path

REPOSITORY = "https://repo.maven.apache.org/maven2"
LOCK = Path(__file__).with_name("artifacts.json")


def verify(path: Path, size: int, sha256: str) -> None:
    if path.stat().st_size != size:
        raise ValueError(f"{path.name}: size does not match lock")
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    if digest.hexdigest() != sha256:
        raise ValueError(f"{path.name}: SHA-256 does not match lock")


def prepare(row: dict, root: Path, offline: bool) -> None:
    group, artifact, version = (row[k] for k in ("group", "artifact", "version"))
    digest = row["sha256"]
    size = row["size"]
    if (
        not all(re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]*", s) for s in (group, artifact, version))
        or not re.fullmatch(r"[0-9a-f]{64}", digest)
        or not isinstance(size, int)
        or not 1 <= size <= 100_000_000
    ):
        raise ValueError("Invalid fixture lock entry")
    filename = f"{artifact}-{version}.jar"
    coordinate = root / group / artifact / version
    destination = coordinate / digest / filename
    # The existing fixture runners find the first matching JAR. Fail closed
    # if this cache contains other artifacts of the same coordinate.
    extras = [p for p in coordinate.rglob("*.jar") if p != destination]
    if extras:
        raise ValueError(f"Unexpected JAR under {group}:{artifact}:{version}; use an empty fixture cache")
    if destination.exists():
        verify(destination, size, digest)
        print(f"Verified cached {group}:{artifact}:{version}")
        return
    if offline:
        raise FileNotFoundError(f"Missing locked artifact {group}:{artifact}:{version}")
    destination.parent.mkdir(parents=True, exist_ok=True)
    url = f"{REPOSITORY}/{group.replace('.', '/')}/{artifact}/{version}/{filename}"
    # Temporary file is replaced only after both exact length and SHA-256.
    # curl defaults to verified TLS; redirects and non-HTTPS are not enabled.
    with tempfile.NamedTemporaryFile(prefix=".download-", dir=destination.parent, delete=False) as handle:
        temporary = Path(handle.name)
    try:
        subprocess.run(
            [
                "curl", "--fail", "--silent", "--show-error", "--proto", "=https",
                "--tlsv1.2", "--connect-timeout", "10", "--max-time", "180",
                "--retry", "2", "--retry-delay", "1",
                "--max-filesize", str(size), "--output", str(temporary), url,
            ],
            check=True,
        )
        verify(temporary, size, digest)
        temporary.replace(destination)
        print(f"Downloaded and verified {group}:{artifact}:{version}")
    finally:
        temporary.unlink(missing_ok=True)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", type=Path, required=True, help="Dedicated fixture modules-2/files-2.1 compatible root")
    parser.add_argument("--offline", action="store_true", help="Verify existing cache without network or writes")
    args = parser.parse_args()
    root = args.cache.expanduser().resolve()
    entries = json.loads(LOCK.read_text(encoding="utf-8"))
    seen = set()
    for entry in entries:
        coord = tuple(entry[k] for k in ("group", "artifact", "version"))
        if coord in seen:
            raise ValueError(f"Duplicate fixture coordinate {coord}")
        seen.add(coord)
        prepare(entry, root, args.offline)
    print(f"{len(entries)} pinned JARs verified ({sum(e['size'] for e in entries)} bytes)")


if __name__ == "__main__":
    main()
