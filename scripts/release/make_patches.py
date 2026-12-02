"""Builds the delta patches and the update manifest for one Scanly release.

Usage:
  python scripts/release/make_patches.py --repo OWNER/NAME --version 2.1.0-nightly.1 \
      --apk Scanly-2.1.0-nightly.1-arm64.apk --out release-assets [--keep 3] [--apksigner PATH]

Which patches (the "supported upgrade paths"): from the newest KEEP published releases below the new
version, plus the newest published stable release below it. Everyone else gets the full APK, which the
updater always falls back to. A patch is skipped when it is not clearly smaller than the APK, and a base without the exact APK asset is skipped.

Each base APK is downloaded from its published release (a patch only applies to those exact bytes), and
its signing certificate must match the new APK, or the script stops: an update across two keys cannot install.

Asset names are the contract with feature/settings UpdateRelease.kt:
  Scanly-<version>-arm64.apk and Scanly-<version>-from-<installed version>.patch
Also writes update-manifest.json (version, sizes, SHA-256 of the APK and each patch) for tooling and audits.
"""
import argparse
import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path

VERSION = re.compile(r"(\d+)\.(\d+)\.(\d+)(?:-nightly\.(\d+))?")


def sort_key(version: str):
    """Orders versions: 2.1.0-nightly.1 < 2.1.0-nightly.2 < 2.1.0 < 2.1.1-nightly.1."""
    match = VERSION.fullmatch(version)
    if not match:
        raise ValueError(f"unsupported version {version!r}")
    major, minor, patch = (int(part) for part in match.groups()[:3])
    stage = int(match.group(4)) if match.group(4) else 10_000
    return (major, minor, patch, stage)


def is_stable(version: str) -> bool:
    return "-nightly." not in version


def gh(*args: str) -> str:
    return subprocess.run(["gh", *args], check=True, capture_output=True, text=True).stdout


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def certificate(apksigner: str, apk: Path) -> str:
    output = subprocess.run(
        [apksigner, "verify", "--print-certs", str(apk)], check=True, capture_output=True, text=True,
    ).stdout
    match = re.search(r"certificate SHA-256 digest: ([0-9a-f]+)", output)
    if not match:
        raise SystemExit(f"no signing certificate found in {apk}")
    return match.group(1)


def published_versions(repo: str) -> list[str]:
    releases = json.loads(gh("release", "list", "--repo", repo, "--limit", "200", "--json", "tagName,isDraft"))
    versions = []
    for release in releases:
        tag = release["tagName"]
        if release["isDraft"] or not tag.startswith("v") or not VERSION.fullmatch(tag[1:]):
            continue
        versions.append(tag[1:])
    return versions


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--repo", required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--keep", type=int, default=3)
    parser.add_argument("--apksigner", default="apksigner")
    parser.add_argument("--max-ratio", type=float, default=0.8, help="skip patches larger than this share of the APK")
    args = parser.parse_args()

    new_key = sort_key(args.version)
    older = sorted((v for v in published_versions(args.repo) if sort_key(v) < new_key), key=sort_key, reverse=True)
    bases = older[: args.keep]
    latest_stable = next((v for v in older if is_stable(v)), None)
    if latest_stable and latest_stable not in bases:
        bases.append(latest_stable)
    print(f"new {args.version}; bases: {', '.join(bases) or 'none (first release: full APK only)'}")

    args.out.mkdir(parents=True, exist_ok=True)
    new_cert = certificate(args.apksigner, args.apk)
    apk_size = args.apk.stat().st_size
    manifest = {
        "version": args.version,
        "apk": {"name": args.apk.name, "size": apk_size, "sha256": sha256(args.apk), "certificate": new_cert},
        "patches": [],
    }
    work = args.out / "_bases"
    work.mkdir(exist_ok=True)
    for base in bases:
        tag = f"v{base}"
        old_apk = work / f"Scanly-{base}-arm64.apk"
        # An older release without the exact APK name (an early build, an upload that failed) just gets no
        # patch; its users take the full APK. A certificate mismatch below is different and stops the release.
        listed = json.loads(gh("release", "view", tag, "--repo", args.repo, "--json", "assets"))["assets"]
        if old_apk.name not in {asset["name"] for asset in listed}:
            print(f"skipping base {base}: the release has no {old_apk.name}")
            continue
        download = subprocess.run(
            ["gh", "release", "download", tag, "--repo", args.repo, "--pattern", old_apk.name, "--dir", str(work)],
            capture_output=True, text=True,
        )
        if download.returncode != 0 or not old_apk.is_file():
            print(f"skipping base {base}: download failed ({download.stderr.strip()[:200]})")
            continue
        if certificate(args.apksigner, old_apk) != new_cert:
            raise SystemExit(f"{old_apk.name} is signed with a different certificate; users could not install this update")
        patch = args.out / f"Scanly-{args.version}-from-{base}.patch"
        subprocess.run(
            [sys.executable, str(Path(__file__).parents[2] / "tools/apk-patch/make_patch.py"),
             str(old_apk), str(args.apk), str(patch)],
            check=True,
        )
        if patch.stat().st_size > apk_size * args.max_ratio:
            print(f"skipping {patch.name}: {patch.stat().st_size} bytes is not much smaller than the APK")
            patch.unlink()
            continue
        manifest["patches"].append({
            "from": base, "name": patch.name, "size": patch.stat().st_size, "sha256": sha256(patch),
        })
    for leftover in work.iterdir():
        leftover.unlink()
    work.rmdir()
    (args.out / "update-manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
    print(f"{len(manifest['patches'])} patch(es) written to {args.out}")


if __name__ == "__main__":
    main()
