"""Build a dedicated-server mods folder from a local Forge or NeoForge pack (Python 3.11+)."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import sqlite3
import tempfile
import time
import tomllib
import urllib.request
import zipfile

from experiments import digest, mod_metadata, numeric_range, server_smoke

KEEP = "Server supported"
OPTIONAL = "Server optional"
EXCLUDE = "Client / server-excluded"
REVIEW = "Needs review"


def folder(source):
    root = source.resolve(strict=True)
    for candidate in (root / ".minecraft/mods", root / "minecraft/mods", root / "mods", root):
        if candidate.is_dir() and (candidate != root or root.name.lower() == "mods"
                                   or any(p.name.lower().endswith((".jar", ".jar.disabled")) for p in root.iterdir())):
            return candidate.resolve()
    raise ValueError("Choose an instance, game directory or mods folder")


def hashes(path):
    algorithms = {name: hashlib.new(name) for name in ("sha1", "sha256", "sha512")}
    with path.open("rb") as stream:
        while chunk := stream.read(1024 * 1024):
            for hasher in algorithms.values():
                hasher.update(chunk)
    return {key: h.hexdigest() for key, h in algorithms.items()}


def metadata_index(mods, manifest, warnings):
    index = {}
    def add(algorithm, fingerprint, status, source):
        if status and algorithm in ("sha1", "sha256", "sha512") and fingerprint:
            index.setdefault((algorithm, fingerprint.lower()), []).append((status, source))
    for p in sorted((mods / ".index").glob("*.toml")):
        try:
            data = tomllib.loads(p.read_text(encoding="utf8"))
            download = data.get("download", {})
            side = data.get("side")
            add(download.get("hash-format"), download.get("hash"),
                {"client": EXCLUDE, "server": KEEP, "both": KEEP}.get(side), f"Prism index {p.name}: {side}")
        except (OSError, ValueError, TypeError) as e:
            warnings.append(f"{p.name}: {e}")
    if manifest:
        if manifest.suffix.lower() == ".mrpack":
            with zipfile.ZipFile(manifest) as z:
                data = json.loads(z.read("modrinth.index.json"))
        else:
            data = json.loads(manifest.read_text(encoding="utf8"))
        for entry in data["files"]:
            if not entry["path"].startswith("mods/"):
                continue
            side = entry.get("env", {}).get("server")
            for algorithm, fingerprint in entry.get("hashes", {}).items():
                add(algorithm, fingerprint, {"unsupported": EXCLUDE, "optional": OPTIONAL, "required": KEEP}.get(side),
                    f"Pack index {entry['path']}: server {side}")
    return index


def online_evidence(rows, cache_path, warnings):
    cache_path.parent.mkdir(parents=True, exist_ok=True)
    mapping = {"client_only": EXCLUDE, "singleplayer_only": EXCLUDE, "client_only_server_optional": OPTIONAL,
               "client_or_server": OPTIONAL, "client_or_server_prefers_both": OPTIONAL, "server_only": KEEP,
               "dedicated_server_only": KEEP, "server_only_client_optional": KEEP, "client_and_server": KEEP}
    answers = {}
    with sqlite3.connect(cache_path) as db:
        db.execute("CREATE TABLE IF NOT EXISTS release_side(hash TEXT PRIMARY KEY, env TEXT, seen REAL)")
        for h, env in db.execute("SELECT hash,env FROM release_side WHERE seen>?", (time.time()-7*86400,)):
            answers[h] = env
        missing = sorted({r["sha512"] for r in rows if r["sha512"] not in answers and r["enabled"]})
        for start in range(0, len(missing), 100):
            batch = missing[start:start+100]
            request = urllib.request.Request("https://api.modrinth.com/v3/version_files",
                data=json.dumps({"algorithm": "sha512", "hashes": batch}).encode(),
                headers={"Content-Type": "application/json", "User-Agent": "Modlens/0.1 server-pack-builder"})
            try:
                with urllib.request.urlopen(request, timeout=12) as response:
                    versions = json.load(response)
                for h, version in versions.items():
                    env = version.get("environment")
                    if isinstance(env, list) and len(env) == 1:
                        env = env[0]
                    if h in batch and isinstance(env, str) and env in mapping:
                        answers[h] = env
                        db.execute("INSERT OR REPLACE INTO release_side VALUES(?,?,?)", (h, env, time.time()))
            except (OSError, ValueError) as e:
                warnings.append(f"Online lookup unavailable: {e}")
                break
    for row in rows:
        env = answers.get(row["sha512"])
        if env in mapping:
            row["signals"].append((mapping[env], f"Modrinth exact release: {env}"))


def scan(source, manifest=None, online=False, cache=None):
    mods = folder(source)
    warnings = []
    if manifest is None and (mods.parent / "modrinth.index.json").is_file():
        manifest = mods.parent / "modrinth.index.json"
    index = metadata_index(mods, manifest, warnings)
    rows = []
    for path in sorted(mods.iterdir(), key=lambda p: p.name.lower()):
        if not path.name.lower().endswith((".jar", ".jar.disabled")):
            continue
        if path.is_symlink() or not path.is_file():
            raise ValueError(f"Expected an ordinary mod file: {path.name}")
        ids = hashes(path)
        signals = {signal for alg, h in ids.items() for signal in index.get((alg, h), [])}
        row = dict(filename=path.name, name=path.name, enabled=path.suffix.lower()==".jar", **ids,
                   signals=sorted(signals), mods={}, nested={}, dependencies={}, notes=[], unreadable=False)
        try:
            with zipfile.ZipFile(path) as jar:
                meta = mod_metadata(jar, include_nested_dependencies=True)
                row.update(mods=meta["versions"], nested=meta["nested"], dependencies=meta["dependencies"])
                descriptor = next((name for name in ("META-INF/neoforge.mods.toml", "META-INF/mods.toml") if name in jar.namelist()), None)
                if descriptor:
                    spec = tomllib.loads(jar.read(descriptor).decode())
                    row["name"] = ", ".join(m.get("displayName", m["modId"]) for m in spec.get("mods", []))
                elif "fabric.mod.json" in jar.namelist():
                    row["notes"].append("Fabric descriptor only; check loader compatibility.")
                if len(meta["ids"]) > 1:
                    row["notes"].append("Multiple mod IDs share this JAR.")
        except (OSError, ValueError, KeyError, RuntimeError, zipfile.BadZipFile) as e:
            row.update(unreadable=True)
            row["notes"].append(f"Cannot read mod metadata: {e}")
        rows.append(row)
    if online:
        online_evidence(rows, cache or Path.home()/".modlens"/"release-side.db", warnings)
    for row in rows:
        classes = {status for status, _ in row["signals"]}
        if not row["enabled"]:
            status = "Already disabled"
        elif row["unreadable"] or not classes or (EXCLUDE in classes and len(classes) > 1):
            status = REVIEW
        else:
            status = KEEP if KEEP in classes else next(iter(classes))
        row.update(status=status, include=row["enabled"] and status != EXCLUDE)
        if status == REVIEW:
            row["notes"].append("Conflicting evidence." if len(classes) > 1 else "Check server compatibility.")
    return {"schema": 1, "source": str(mods), "rows": rows, "warnings": warnings,
            "otherPackFiles": [p for p in ("config", "defaultconfigs", "scripts", "kubejs", "datapacks")
                               if (mods.parent / p).is_dir()]}


def resolve(report, decisions):
    included = {}
    issues = []
    for row in report["rows"]:
        choice = decisions.get(row["sha256"], "Auto")
        if choice not in ("Auto", "Keep", "Exclude"):
            raise ValueError(f"Unknown review decision {choice}")
        row["decision"] = choice
        row["include"] = row["enabled"] and (choice == "Keep" or (choice == "Auto" and row["status"] != EXCLUDE))
        if row["include"]:
            if row["unreadable"]:
                issues.append(f"Unreadable selected file: {row['filename']}")
            for mod, version in (row["nested"] | row["mods"]).items():
                included.setdefault(mod, []).append((row, version))
    for mod, providers in included.items():
        if sum(mod in row["mods"] for row, _ in providers) > 1:
            issues.append(f"Duplicate {mod}: " + ", ".join(r["filename"] for r, _ in providers))
    for row in report["rows"]:
        if not row["include"]:
            continue
        for owner, dependencies in row["dependencies"].items():
            for dep in dependencies:
                mod = dep["modId"]
                if dep.get("side", "BOTH").upper() == "CLIENT" or mod in ("java", "minecraft", "neoforge", "forge"):
                    continue
                providers = included.get(mod, [])
                checks = [numeric_range(v, dep.get("versionRange")) for _, v in providers]
                kind = dep.get("type", "required")
                if kind == "required" and (not checks or all(v is False for v in checks)):
                    excluded = [r["filename"] for r in report["rows"] if not r["include"] and mod in (r["mods"] | r["nested"])]
                    issues.append(f"{owner} requires {mod} {dep.get('versionRange','')}. " +
                                  ("Review excluded provider: " + ", ".join(excluded) if excluded else "Check provider and version."))
                elif kind == "incompatible" and providers and (not dep.get("versionRange") or True in checks):
                    issues.append(f"{owner} conflicts with {mod} {dep.get('versionRange','')}")
                elif providers and dep.get("versionRange") and all(check is None for check in checks):
                    message = f"{owner}: verify {mod} {dep['versionRange']} with the loader"
                    if message not in report["warnings"]:
                        report["warnings"].append(message)
    report["issues"] = issues
    report["unresolved"] = [row["filename"] for row in report["rows"]
                            if row["status"] == REVIEW and row["decision"] == "Auto"]
    report["reviewStatus"] = "blocked" if issues else "draft" if report["unresolved"] else "reviewed"
    return report


def client_list(report):
    lines = []
    for row in report["rows"]:
        if row["enabled"] and not row["include"]:
            reason = "Manual exclusion" if row["decision"] == "Exclude" else ", ".join(s for _, s in row["signals"])
            lines.append(f"{row['filename']}\t{reason}")
    return "\n".join(lines) + ("\n" if lines else "")


def export(report, out):
    source = Path(report["source"])
    out = out.resolve()
    if report["issues"]:
        raise ValueError("\n".join(report["issues"]))
    if out.exists() or out.is_relative_to(source):
        raise ValueError("Choose a new export folder outside the source mods folder")
    out.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=out.parent) as temp:
        stage = Path(temp) / "pack"
        mods = stage / "mods"
        mods.mkdir(parents=True)
        for row in report["rows"]:
            if row["include"]:
                target = mods / row["filename"]
                shutil.copyfile(source / row["filename"], target)
                if digest(target) != row["sha256"]:
                    raise ValueError(f"{target.name} changed during export; scan again")
        (stage / "client-only-mods.txt").write_text(client_list(report), encoding="utf8")
        (stage / "server-mods-report.json").write_text(json.dumps(report, indent=2), encoding="utf8")
        stage.rename(out)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("--manifest", type=Path)
    parser.add_argument("--online", action="store_true")
    parser.add_argument("--decisions", type=Path)
    parser.add_argument("--expected", type=Path, help="Scan report whose reviewed hashes must still match")
    parser.add_argument("--export", type=Path)
    parser.add_argument("--fixture", type=Path)
    parser.add_argument("--client", type=Path, help="Optional Prism client with Modlens installed for a join test")
    parser.add_argument("--prism", default="prismlauncher")
    parser.add_argument("--validation-out", type=Path)
    parser.add_argument("--validate-existing", action="store_true", help="Verify and boot a previously exported folder")
    args = parser.parse_args()
    if args.validate_existing:
        if not args.fixture or not args.validation_out:
            parser.error("Validation needs --fixture and --validation-out")
        exported = args.source / "mods"
        if not exported.is_dir() or exported.is_symlink():
            raise ValueError("Missing exported mods folder")
        saved = json.loads((args.source / "server-mods-report.json").read_text(encoding="utf8"))
        expected = {row["filename"]: row["sha256"] for row in saved["rows"] if row["include"]}
        actual = {jar.name: digest(jar) for jar in exported.iterdir() if jar.is_file() and not jar.is_symlink()}
        if actual != expected or len(list(exported.iterdir())) != len(actual):
            raise ValueError("Export contents changed; create a fresh export")
        server_smoke(argparse.Namespace(server=args.fixture, out=args.validation_out, exported_mods=exported,
                                       java="java", timeout=180, client=args.client, prism=args.prism))
        return
    decisions = json.loads(args.decisions.read_text(encoding="utf8")) if args.decisions else {}
    report = resolve(scan(args.source, args.manifest, args.online), decisions)
    if args.expected:
        expected = json.loads(args.expected.read_text(encoding="utf8"))
        def signature(r):
            return [(x["filename"], x["sha256"], x["status"]) for x in r["rows"]]
        if signature(report) != signature(expected) or report["source"] != expected["source"]:
            raise ValueError("Pack or classification changed; scan again before exporting")
    if args.export:
        export(report, args.export)
    if args.fixture:
        if not args.export or not args.validation_out:
            parser.error("--fixture needs --export and --validation-out")
        server_smoke(argparse.Namespace(server=args.fixture, out=args.validation_out, exported_mods=args.export/"mods",
                                       java="java", timeout=180, client=args.client, prism=args.prism))
    else:
        print(json.dumps(report))


if __name__ == "__main__":
    main()

