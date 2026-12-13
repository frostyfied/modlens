"""Local experiments for Forge and NeoForge Prism instances. Python 3.11+."""
import argparse
import hashlib
import io
import os
import socket
import re
import json
from pathlib import Path
import shutil
import statistics
import subprocess
import time
import tomllib
import uuid
import zipfile


def write_json(path, data):
    temp = path.with_suffix(".tmp")
    temp.write_text(json.dumps(data, indent=2), encoding="utf8")
    temp.replace(path)


def game_dir(instance):
    for name in (".minecraft", "minecraft"):
        if (instance / name / "mods").is_dir():
            return instance / name
    raise ValueError(f"No Prism game directory in {instance}")


def entries(path):
    if path.is_symlink() or (hasattr(path, "is_junction") and path.is_junction()):
        raise ValueError(f"Linked input requires a separate physical copy: {path}")
    if path.is_file():
        yield path
    elif path.is_dir():
        for child in sorted(path.iterdir()):
            yield from entries(child)


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def mod_metadata(jar, include_nested_dependencies=False):
    names = set(jar.namelist())
    path = "META-INF/neoforge.mods.toml" if "META-INF/neoforge.mods.toml" in names else "META-INF/mods.toml"
    meta = tomllib.loads(jar.read(path).decode()) if path in names else {}
    if path == "META-INF/mods.toml":
        for deps in meta.get("dependencies", {}).values():
            for dep in deps:
                dep.setdefault("type", "required" if dep.get("mandatory", True) else "optional")
    manifest = jar.read("META-INF/MANIFEST.MF").decode(errors="replace") if "META-INF/MANIFEST.MF" in names else ""
    version = re.search(r"(?im)^Implementation-Version: (.+)$", manifest)
    versions = {}
    for mod in meta.get("mods", []):
        value = mod.get("version")
        versions[mod["modId"]] = version[1].strip() if value == "${file.jarVersion}" and version else value
    nested = {}
    index = "META-INF/jarjar/metadata.json"
    if index in names:
        for entry in json.loads(jar.read(index)).get("jars", []):
            with zipfile.ZipFile(io.BytesIO(jar.read(entry["path"]))) as inner:
                bundled = mod_metadata(inner, include_nested_dependencies)
                nested.update(bundled["versions"])
                nested.update(bundled["nested"])
                if include_nested_dependencies:
                    for owner, deps in bundled["dependencies"].items():
                        meta.setdefault("dependencies", {}).setdefault(owner, []).extend(deps)
    return {"ids": list(versions), "versions": versions, "nested": nested, "dependencies": meta.get("dependencies", {})}


def numeric_range(version, constraint):
    """Return True/False for exact or interval numeric Maven restrictions, None for loader-only cases."""
    if not constraint or not version:
        return None
    constraint = constraint.strip()
    def parts(value):
        if not re.fullmatch(r"[0-9]+(?:[.][0-9]+)*", value):
            return None
        result = list(map(int, value.split(".")))
        while result and result[-1] == 0:
            result.pop()
        return tuple(result)
    current = parts(str(version))
    if current is None or constraint[:1] not in ("(", "[") or constraint[-1:] not in (")", "]"):
        return None
    bounds = constraint[1:-1].split(",")
    if len(bounds) == 1 and constraint.startswith("[") and constraint.endswith("]"):
        bound = parts(bounds[0].strip())
        return None if bound is None else bound == current
    if len(bounds) != 2:
        return None
    low, high = (v.strip() for v in bounds)
    lo, hi = parts(low), parts(high)
    if (low and lo is None) or (high and hi is None):
        return None
    return (not low or current > lo or (current == lo and constraint[0] == "[")) and (
        not high or current < hi or (current == hi and constraint[-1] == "]"))


def inventory(game):
    files = {}
    mods = {}
    for name in ("mods", "config", "defaultconfigs", "kubejs", "scripts", "datapacks",
                 "resourcepacks", "shaderpacks", "options.txt"):
        for path in entries(game / name):
            files[path.relative_to(game).as_posix()] = digest(path)
            if path.parent != game / "mods" or path.suffix != ".jar":
                continue
            with zipfile.ZipFile(path) as jar:
                mods[path.name] = mod_metadata(jar)
    return {"files": files, "mods": mods}


def preflight(snapshot, side):
    mods = snapshot["mods"]
    owners = {}
    for jar, meta in mods.items():
        for mod_id in meta["ids"]:
            owners.setdefault(mod_id, []).append(jar)
    issues = [f"Duplicate {mod_id}: {jars}" for mod_id, jars in owners.items() if len(jars) > 1]
    versions = {mod_id: version for meta in mods.values() for mod_id, version in meta.get("nested", {}).items()}
    versions.update({mod_id: version for meta in mods.values() for mod_id, version in meta["versions"].items()})
    for jar, meta in mods.items():
        for mod_id, deps in meta["dependencies"].items():
            for dep in deps:
                target = dep["modId"]
                if dep.get("side", "BOTH").upper() not in ("BOTH", side):
                    continue
                if target in ("minecraft", "neoforge", "forge", "java"):
                    continue
                kind = dep.get("type", "required")
                matches = numeric_range(versions.get(target), dep.get("versionRange"))
                if kind == "required" and target in versions and matches is False:
                    issues.append(f"{mod_id} requires {target} {dep.get('versionRange')}; installed {versions[target]}")
                if kind == "required" and target not in versions:
                    issues.append(f"{mod_id} requires {target} {dep.get('versionRange', '')}; verify nested providers")
                if kind == "incompatible" and target in versions and matches is not False:
                    issues.append(f"{mod_id} declares a conflict with {target} in range {dep.get('versionRange', '')}")
    return issues


def disabled_group(mods, requested):
    owners = {}
    for jar, mod in mods.items():
        for mod_id in mod["ids"]:
            if mod_id in owners:
                raise ValueError(f"Duplicate enabled mod ID {mod_id}")
            owners[mod_id] = jar
    missing = set(requested) - owners.keys()
    if missing:
        raise ValueError(f"Unknown or nested mod IDs: {sorted(missing)}")
    selected = {owners[mod_id] for mod_id in requested}
    while True:
        removed = {i for jar in selected for i in mods[jar]["ids"]}
        surviving = {i for jar, info in mods.items() if jar not in selected
                     for i in [*info["ids"], *info.get("nested", {})]}
        removed.update(i for jar in selected for i in mods[jar].get("nested", {}) if i not in surviving)
        extra = {jar for jar, info in mods.items() for deps in info["dependencies"].values()
                 for d in deps if d.get("type", "required") == "required" and d["modId"] in removed}
        if extra <= selected:
            break
        selected.update(extra)
    if "modlens" in removed:
        raise ValueError("This variant would disable the measurement agent")
    return sorted(selected)


def differences(left, right):
    return {k: [left.get(k), right.get(k)] for k in sorted(left.keys() | right.keys())
            if left.get(k) != right.get(k)}


def copy_fixture(instance, target, world):
    source = game_dir(instance)
    if world is not None and (not world or Path(world).name != world or world in (".", "..")):
        raise ValueError("Use a single world folder name")
    if world is not None and not (source / "saves" / world / "level.dat").is_file():
        raise ValueError(f"Missing fixture {world}")
    skip = {"logs", "crash-reports", "modlens-profiles", "screenshots", ".git", "backups"}
    def ignore(directory, names):
        directory = Path(directory)
        ignored = set()
        if directory == source:
            ignored.update(skip)
            ignored.update(n for n in names if n.startswith(("modlens-job", "modlens-result", "modlens-session")))
        if directory == source / "saves":
            ignored.update(n for n in names if n != world)
        for name in set(names) - ignored:
            path = directory / name
            if path.is_symlink() or (getattr(path.stat(follow_symlinks=False), "st_file_attributes", 0) & 1024):
                raise ValueError(f"Trial input contains a link: {path}")
        return ignored
    shutil.copytree(instance, target, ignore=ignore)


def monitor_host():
    try:
        import psutil
    except ImportError:
        return {}
    data = {}
    for p in psutil.process_iter(["pid", "name", "cpu_times", "memory_info", "create_time", "io_counters"], ad_value=None):
        row = p.info
        cpu = row["cpu_times"]
        if cpu and row["memory_info"]:
            counters = row["io_counters"]
            data[str(p.pid)] = [row["name"], row["create_time"], cpu.user + cpu.system, row["memory_info"].rss,
                                counters.read_bytes + counters.write_bytes if counters else None]
    return data


def trial(args, snapshot, label, group, report_dir, sequence):
    start = len(sequence)
    try:
        return execute_trial(args, snapshot, label, group, report_dir, sequence)
    except Exception as error:
        if len(sequence) > start and sequence[-1]["status"] in ("launching", "preparing"):
            sequence[-1].update(status="setup-failed", error=str(error))
            write_json(report_dir / "runs.json", sequence)
        raise


def execute_trial(args, snapshot, label, group, report_dir, sequence):
    trial_id = "modlens-trial-" + uuid.uuid4().hex
    source = args.variant_instance if label == "variant" and args.variant_instance else args.instance
    instance = source.parent / trial_id
    record = {"trial": trial_id, "variant": label, "disabled": group, "status": "preparing",
              "instance": str(instance)}
    sequence.append(record)
    journal = report_dir / "runs.json"
    write_json(journal, sequence)
    copy_fixture(source, instance, args.world)
    game = game_dir(instance)
    actual = inventory(game)
    if actual != snapshot:
        raise ValueError("Source pack changed since the experiment began")
    fixture = game / "saves" / args.world
    world_hashes = {p.relative_to(fixture).as_posix(): digest(p) for p in entries(fixture) if p.name != "session.lock"}
    if world_hashes != args.fixture_hashes:
        raise ValueError("World fixture changed between trials")
    for name in group:
        path = game / "mods" / name
        target = path.with_suffix(".jar.disabled")
        if target.exists():
            raise FileExistsError(target)
        path.rename(target)
    config = {"benchmarkId": trial_id, "testName": label, "scenario": args.scenario,
              "warmupDurationSec": args.warmup, "testDurationSec": args.seconds,
              "flightDistanceBlocks": args.distance, "pregenerateChunks": args.pregenerate}
    write_json(game / "modlens-job.json", {"world": args.world, "config": config, "profile": args.profile})
    record.update(status="launching", config=config)
    write_json(journal, sequence)
    started = time.monotonic()
    launch = subprocess.Popen([args.prism, "--launch", trial_id])
    deadline = time.monotonic() + args.timeout
    result = game / "modlens-result.json"
    session = game / "modlens-session.json"
    host = report_dir / (trial_id + "-host.jsonl")
    with host.open("w", encoding="utf8") as stream:
        while time.monotonic() < deadline:
            if result.exists() and not session.exists():
                payload = json.loads(result.read_text(encoding="utf8"))
                if payload["benchmarkId"] != trial_id:
                    raise ValueError("Unexpected result identity")
                write_json(report_dir / (trial_id + ".json"), payload)
                profile = game / "modlens-stack-report.json"
                if args.profile and profile.is_file():
                    shutil.copyfile(profile, report_dir / (trial_id + "-stacks.json"))
                record.update(status="completed", bootToResultSeconds=time.monotonic() - started, avgFps=payload["avgFps"], p99FrameMs=payload["evidence"]["p99FrameMs"],
                              p95Mspt=payload["p95Mspt"], newChunks=payload["generatedChunks"])
                break
            crashes = list((game / "crash-reports").glob("*.txt"))
            latest = game / "logs" / "latest.log"
            signature = getattr(args, "signature", None)
            if signature and latest.is_file():
                with latest.open("rb") as log:
                    log.seek(max(0, latest.stat().st_size - 131072))
                    matches = signature.encode() in log.read()
            else:
                matches = False
            if crashes or (matches and launch.poll() not in (None, 0)):
                # A matching signature must also be present in the recorded crash or log.
                evidence = crashes[0] if crashes else latest
                hit = bool(signature and (matches or signature in evidence.read_text(encoding="utf8", errors="replace")))
                record.update(status="signature-matched" if hit else "crashed", crash=str(evidence))
                break
            if launch.poll() not in (None, 0):
                record.update(status="launcher-exited", exitCode=launch.returncode)
                break
            stage = "world-loading-or-measuring" if (game / "modlens-job-started.json").exists() else "waiting-for-agent"
            if stage != record["status"]:
                record.update(status=stage)
                write_json(journal, sequence)
            processes = monitor_host()
            if processes:
                stream.write(json.dumps({"time": time.time(), "processes": processes}) + "\n")
            time.sleep(1)
        else:
            record.update(status="timeout", lastStage=record["status"])
    write_json(journal, sequence)
    print(label, record["status"], flush=True)
    if getattr(args, "signature", None) and record["status"] == "signature-matched":
        return False
    if record["status"] != "completed":
        raise RuntimeError(f"Trial stopped. Inspect {instance} and {journal}")
    return True


def experiment(args):
    args.instance = args.instance.resolve()
    if not 0 <= args.warmup <= 600 or not 0 < args.distance <= 8192 or args.seconds > 600:
        raise ValueError("Warmup and duration must be at most 600 seconds and distance between 0 and 8192 blocks")
    if args.pairs < 1 or args.seconds < 5 or args.timeout <= args.seconds + args.warmup:
        raise ValueError("Use at least one pair, 5 measured seconds and a longer timeout")
    game = game_dir(args.instance)
    if (game / "modlens-session.json").exists():
        raise ValueError("Source instance has a session marker. Close Minecraft; check for a stale marker after a crash.")
    snapshot = inventory(game)
    if not any("modlens" in m["ids"] for m in snapshot["mods"].values()):
        raise ValueError("Install the rebuilt Modlens agent in the source instance")
    variant = snapshot
    if args.variant_instance:
        if args.signature or args.interaction:
            raise ValueError("Use a second pack revision with paired comparisons")
        args.variant_instance = args.variant_instance.resolve()
        variant_game = game_dir(args.variant_instance)
        if (variant_game / "modlens-session.json").exists():
            raise ValueError("Close the variant instance first")
        variant = inventory(variant_game)
    groups = {"baseline": [], "variant": disabled_group(variant["mods"], args.disable)}
    if args.signature and args.interaction:
        raise ValueError("Choose either crash isolation or interaction measurement")
    if args.screen:
        if not args.disable or args.interaction or args.signature or args.variant_instance:
            raise ValueError("Screen one or more candidate mod IDs in one pack")
        groups = {"baseline": [], **{"without " + i: disabled_group(snapshot["mods"], [i]) for i in args.disable}}
        if len(groups) * args.pairs > args.budget:
            raise ValueError(f"Screen needs {len(groups) * args.pairs} launches; raise --budget or narrow candidates")
    if args.interaction:
        if len(set(args.disable)) != 2 or set(args.disable) & {"baseline", "both"}:
            raise ValueError("Use two mod IDs for an interaction")
        groups = {"baseline": [], **{i: disabled_group(snapshot["mods"], [i]) for i in args.disable},
                  "both": groups["variant"]}
    print(json.dumps(groups, indent=2), flush=True)
    if args.preview:
        print(f"{len(groups) * args.pairs} launches for a complete performance comparison")
        return
    output = args.out.resolve()
    if output == args.instance or args.instance in output.parents:
        raise ValueError("Put reports outside the source instance")
    if not args.world or Path(args.world).name != args.world or args.world in (".", ".."):
        raise ValueError("Select a world folder under saves")
    fixture = game / "saves" / args.world
    if not (fixture / "level.dat").is_file():
        raise ValueError("World level.dat missing")
    source_manifest = dict(snapshot, world={p.relative_to(fixture).as_posix(): digest(p) for p in entries(fixture)
                                            if p.name != "session.lock"},
                           launcher={p.name: digest(p) for p in (args.instance / "instance.cfg",
                                                                  args.instance / "mmc-pack.json") if p.is_file()})
    if args.variant_instance:
        source_manifest["variant"] = variant
    args.fixture_hashes = source_manifest["world"]
    spec = dict(instance=str(args.instance), world=args.world, groups=groups, pairs=args.pairs, seconds=args.seconds,
                warmup=args.warmup, distance=args.distance, scenario=args.scenario, signature=args.signature, profile=args.profile, pregenerate=args.pregenerate, variantInstance=str(args.variant_instance))
    output.mkdir(parents=True, exist_ok=args.resume)
    manifest_file, spec_file = output / "manifest.json", output / "experiment.json"
    if args.resume:
        if json.loads(manifest_file.read_text(encoding="utf8")) != source_manifest or json.loads(spec_file.read_text(encoding="utf8")) != spec:
            raise ValueError("Resume requires the original pack and experiment settings")
        runs_file = output / "runs.json"
        runs = json.loads(runs_file.read_text(encoding="utf8")) if runs_file.exists() else []
    else:
        write_json(manifest_file, source_manifest)
        write_json(spec_file, spec)
        runs = []
    if args.signature:
        isolate_crash(args, snapshot, output, runs)
        return
    completed = [row for row in runs if row["status"] == "completed"]
    position = 0
    for pair in range(args.pairs):
        order = list(groups) if pair % 2 == 0 else list(reversed(groups))
        for label in order:
            if position >= len(completed):
                trial(args, variant if label == "variant" else snapshot, label, groups[label], output, runs)
            position += 1
    summary = {}
    for label in groups:
        rows = [row for row in runs if row["variant"] == label and row["status"] == "completed"]
        baseline = [row for row in runs if row["variant"] == "baseline" and row["status"] == "completed"]
        summary[label] = {}
        pairs = []
        for row, base in zip(rows, baseline):
            captures = [json.loads((output / (r["trial"] + ".json")).read_text(encoding="utf8")) for r in (base, row)]
            a, b = captures
            fields = ("scenario", "worldSeed", "dimension", "startCoordinates")
            comparable = all(a.get(k) == b.get(k) for k in fields) and a["evidence"].get("settings") == b["evidence"].get("settings")
            pairs.append((base, row, comparable, captures))
        for key in ("avgFps", "p99FrameMs", "p95Mspt", "newChunks"):
            deltas = []
            for base, row, comparable, captures in pairs:
                coverage = all(r["renderFrameCount"] >= (100 if key == "p99FrameMs" else 1)
                               if key in ("avgFps", "p99FrameMs") else r["serverTickCount"] > 0 for r in captures)
                if comparable and coverage:
                    deltas.append(row[key] - base[key])
            if len(deltas) < len(pairs):
                verdict = "incompatible or missing measurements"
            elif len(deltas) < 2:
                verdict = "single pair"
            elif min(deltas) < 0 < max(deltas):
                verdict = "inconsistent direction"
            elif max(deltas) == min(deltas) == 0:
                verdict = "no measured difference"
            else:
                verdict = "consistent observed direction"
            summary[label][key] = {"pairedDeltas": deltas, "medianDelta": statistics.median(deltas) if deltas else None,
                                   "range": [min(deltas), max(deltas)] if deltas else None, "assessment": verdict}
    write_json(output / "comparison.json", summary)
    if args.screen:
        labels = [label for label in groups if label != "baseline"]
        rank = sorted(labels, key=lambda label: (summary[label]["p99FrameMs"]["medianDelta"] is None,
                                                 summary[label]["p99FrameMs"]["medianDelta"]))
        write_json(output / "screen.json", [{"variant": label, "testedFiles": groups[label],
                   "pairedP99DeltaMs": summary[label]["p99FrameMs"]} for label in rank])
    if args.interaction:
        first, second = args.disable
        interaction = {metric: [ab - a - b for ab, a, b in zip(summary["both"][metric]["pairedDeltas"],
                       summary[first][metric]["pairedDeltas"], summary[second][metric]["pairedDeltas"])]
                       for metric in summary["both"] if all(len(summary[label][metric]["pairedDeltas"]) == args.pairs
                                                               for label in groups)}
        write_json(output / "interaction.json", {"combinedMinusIndividualDeltas": interaction,
                                                "disabledGroups": groups})


def isolate_crash(args, snapshot, output, runs):
    # Search for a minimal set of enabled candidate IDs reproducing the exact signature.
    candidates = list(dict.fromkeys(args.disable))
    if not candidates:
        raise ValueError("Supply candidate IDs with --disable for signature isolation")
    def reproduces(enabled):
        disabled = disabled_group(snapshot["mods"], set(candidates) - set(enabled))
        for row in runs:
            if row["disabled"] == disabled and row["status"] in ("signature-matched", "completed"):
                return row["status"] == "signature-matched"
        if len(runs) >= args.budget:
            raise RuntimeError("Run budget reached; results and candidate groups are in runs.json")
        return not trial(args, snapshot, "enabled " + ",".join(enabled), disabled, output, runs)
    if not reproduces(candidates) or reproduces([]):
        raise ValueError("The baseline must match the signature and disabling all candidates must resolve it")
    active = candidates[:]
    divisions = 2
    while len(active) > 1:
        size = (len(active) + divisions - 1) // divisions
        for start in range(0, len(active), size):
            subset = active[:start] + active[start + size:]
            if subset and reproduces(subset):
                active = subset
                divisions = max(2, divisions - 1)
                break
        else:
            if divisions >= len(active):
                break
            divisions = min(len(active), divisions * 2)
    write_json(output / "isolation.json", {"matchingSignature": args.signature, "enabledCandidates": active,
                                          "disabledFiles": disabled_group(snapshot["mods"], set(candidates) - set(active))})


def host_report(path, start, end):
    previous = {}
    totals = {}
    elapsed = 0
    old_time = None
    with path.open(encoding="utf8") as stream:
        for line in stream:
            sample = json.loads(line)
            when, processes = sample["time"], sample["processes"]
            if start <= when <= end and old_time is not None and old_time >= start:
                elapsed += when - old_time
                for pid, (name, birth, cpu, rss, *counts) in processes.items():
                    old = previous.get(pid)
                    if old and old[1] == birth:
                        key = (pid, name, birth)
                        usage = totals.setdefault(key, [0, 0, None])
                        usage[0] += max(0, cpu - old[2])
                        usage[1] = max(usage[1], rss)
                        if counts and counts[0] is not None and len(old) > 4 and old[4] is not None:
                            usage[2] = (usage[2] or 0) + max(0, counts[0] - old[4])
            previous, old_time = processes, when
    if not totals:
        raise ValueError("No adjacent host samples in window; install psutil before capture")
    print("CPU % of one core | peak RSS MiB | I/O MiB | PID | process")
    for (pid, name, _), (cpu, rss, io_bytes) in sorted(totals.items(), key=lambda entry: -entry[1][0]):
        io_mb = "N/A" if io_bytes is None else f"{io_bytes / 1048576:.1f}"
        print(f"{100 * cpu / elapsed:8.1f} {rss / 1048576:14.1f} {io_mb:>8} {pid:>8} {name}")


def release_gate(directory, max_frame, max_tick, min_chunks):
    runs = json.loads((directory / "runs.json").read_text(encoding="utf8"))
    if not runs or not (directory / "comparison.json").is_file():
        raise ValueError("Experiment incomplete")
    failed = []
    for row in runs:
        if row["status"] != "completed":
            continue
        r = json.loads((directory / (row["trial"] + ".json")).read_text(encoding="utf8"))
        if max_frame is not None and (r["renderFrameCount"] < 100 or row["p99FrameMs"] > max_frame):
            failed.append((row["trial"], "p99 frame time"))
        if max_tick is not None and (not r["serverTickCount"] or row["p95Mspt"] > max_tick):
            failed.append((row["trial"], "p95 MSPT"))
        if min_chunks is not None and (r["durationMs"] <= 0 or row["newChunks"] * 1000 / r["durationMs"] < min_chunks):
            failed.append((row["trial"], "new chunks per second"))
    print(json.dumps(failed))
    return 1 if failed else 0


def server_smoke(args):
    source = args.server.resolve()
    out = args.out.resolve()
    if source == out or source in out.parents or (source / "modlens-session.json").exists():
        raise ValueError("Use a closed dedicated server and an output folder outside it")
    if not (source / "eula.txt").is_file() or "eula=true" not in (source / "eula.txt").read_text().splitlines():
        raise ValueError("Use an already configured Forge or NeoForge server fixture")
    if any(p.is_symlink() or getattr(p.stat(follow_symlinks=False), "st_file_attributes", 0) & 1024
           for p in source.rglob("*")):
        raise ValueError("Dedicated fixture contains a linked path")
    out.mkdir(parents=True, exist_ok=False)
    trial_dir = out / "server"
    exported_mods = getattr(args, "exported_mods", None)
    if exported_mods is None:
        shutil.copytree(source, trial_dir, ignore=shutil.ignore_patterns("logs", "crash-reports", "modlens-session.json"))
    else:
        # Isolate the installation and launch a fresh world with the exact exported JARs.
        trial_dir.mkdir()
        shutil.copytree(source / "libraries", trial_dir / "libraries")
        shutil.copyfile(source / "eula.txt", trial_dir / "eula.txt")
        shutil.copytree(exported_mods, trial_dir / "mods")
    argname = "win_args.txt" if os.name == "nt" else "unix_args.txt"
    argfiles = list(trial_dir.glob("libraries/net/neoforged/neoforge/*/" + argname))
    argfiles.extend(trial_dir.glob("libraries/net/minecraftforge/forge/*/" + argname))
    if len(argfiles) != 1:
        raise ValueError("Expected a single installed Forge or NeoForge server version")
    properties = trial_dir / "server.properties"
    with socket.socket() as port_check:
        port_check.bind(("127.0.0.1", 0))
        port = port_check.getsockname()[1]
    with properties.open("a", encoding="utf8") as props:
        props.write(f"\nserver-ip=127.0.0.1\nserver-port={port}\nenable-query=false\nenable-rcon=false\n")
    command = [args.java]
    if (trial_dir / "user_jvm_args.txt").exists():
        command.append("@user_jvm_args.txt")
    command += ["@" + str(argfiles[0].relative_to(trial_dir)), "nogui"]
    report = {"status": "launching", "port": port}
    deadline = time.monotonic() + args.timeout
    started = time.monotonic()
    with (out / "server-console.log").open("w", encoding="utf8") as log:
        server = subprocess.Popen(command, cwd=trial_dir, stdin=subprocess.PIPE, stdout=log,
                                  stderr=subprocess.STDOUT, text=True)
        try:
            latest = trial_dir / "logs" / "latest.log"
            while time.monotonic() < deadline:
                if server.poll() is not None:
                    raise RuntimeError("Server exited before ready")
                if latest.exists() and "Done (" in latest.read_text(encoding="utf8", errors="replace"):
                    break
                time.sleep(1)
            else:
                raise TimeoutError("server ready")
            report.update(status="ready", readySeconds=time.monotonic() - started)
            if args.client:
                source_client = args.client.resolve()
                if (game_dir(source_client) / "modlens-session.json").exists():
                    raise ValueError("Close source client")
                trial_id = "modlens-trial-" + uuid.uuid4().hex
                client = source_client.parent / trial_id
                copy_fixture(source_client, client, None)
                game = game_dir(client)
                write_json(game / "modlens-job.json", {"joinServer": True, "config": {"benchmarkId": trial_id,
                           "testName": "Dedicated server join", "scenario": "MANUAL_FREEPLAY",
                           "warmupDurationSec": 2, "testDurationSec": 10}})
                report.update(client=str(client), status="waiting-for-join")
                subprocess.Popen([args.prism, "--launch", trial_id, "--server", f"127.0.0.1:{port}"])
                result = game / "modlens-result.json"
                while time.monotonic() < deadline and server.poll() is None:
                    if result.is_file():
                        payload = json.loads(result.read_text(encoding="utf8"))
                        if payload["benchmarkId"] != trial_id:
                            raise ValueError("Unexpected client run")
                        write_json(out / "client-result.json", payload)
                        report["status"] = "joined"
                        break
                    time.sleep(1)
                else:
                    raise TimeoutError("client join or measurement")
        except (OSError, RuntimeError, ValueError) as error:
            report.update(status="failed", stage=report["status"], error=str(error))
            raise
        finally:
            if server.poll() is None:
                try:
                    server.stdin.write("stop\n")
                    server.stdin.flush()
                    server.wait(timeout=60)
                except (OSError, subprocess.TimeoutExpired):
                    server.terminate()
                    server.wait()
            write_json(out / "server-smoke.json", report)
    print(json.dumps(report, indent=2))


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    sub = cli.add_subparsers(dest="action", required=True)
    snap = sub.add_parser("snapshot")
    snap.add_argument("instance", type=Path)
    snap.add_argument("out", type=Path)
    diff = sub.add_parser("diff")
    diff.add_argument("left", type=Path)
    diff.add_argument("right", type=Path)
    check = sub.add_parser("preflight")
    check.add_argument("instance", type=Path)
    check.add_argument("--side", choices=["CLIENT", "SERVER"], default="CLIENT")
    host = sub.add_parser("host")
    host.add_argument("capture", type=Path)
    host.add_argument("--start", type=float, default=0)
    host.add_argument("--end", type=float, default=float("inf"))
    stacks = sub.add_parser("stacks")
    stacks.add_argument("report", type=Path)
    stacks.add_argument("--thread", default="")
    stacks.add_argument("--start", type=float, default=0)
    stacks.add_argument("--end", type=float, default=float("inf"))
    gate = sub.add_parser("gate")
    gate.add_argument("directory", type=Path)
    gate.add_argument("--max-frame-p99", type=float)
    gate.add_argument("--max-tick-p95", type=float)
    gate.add_argument("--min-new-chunks-sec", type=float)
    smoke = sub.add_parser("server-smoke")
    smoke.add_argument("server", type=Path)
    smoke.add_argument("--out", type=Path, required=True)
    smoke.add_argument("--client", type=Path)
    smoke.add_argument("--java", default="java")
    smoke.add_argument("--prism", default="prismlauncher")
    smoke.add_argument("--timeout", type=int, default=600)
    sub.add_parser("suite").add_argument("file", type=Path)
    run = sub.add_parser("run")
    run.add_argument("instance", type=Path)
    run.add_argument("world")
    run.add_argument("--prism", default="prismlauncher")
    run.add_argument("--disable", nargs="*", default=[])
    run.add_argument("--scenario", choices=["IDLE_STATIONARY", "FLIGHT_WAYPOINT", "WORLD_GEN_STRESS"], default="IDLE_STATIONARY")
    run.add_argument("--distance", type=float, default=350)
    run.add_argument("--pairs", type=int, default=2)
    run.add_argument("--seconds", type=int, default=30)
    run.add_argument("--warmup", type=int, default=10)
    run.add_argument("--timeout", type=int, default=600)
    run.add_argument("--out", type=Path, required=True)
    run.add_argument("--screen", action="store_true")
    run.add_argument("--pregenerate", action="store_true")
    run.add_argument("--profile", action="store_true")
    run.add_argument("--variant-instance", type=Path)
    run.add_argument("--interaction", action="store_true")
    run.add_argument("--preview", action="store_true")
    run.add_argument("--resume", action="store_true")
    run.add_argument("--signature", help="Narrow a startup failure matching this literal error line")
    run.add_argument("--budget", type=int, default=16)
    args = cli.parse_args()
    if args.action == "server-smoke":
        return server_smoke(args)
    if args.action == "suite":
        import sys
        suite = json.loads(args.file.read_text(encoding="utf8"))
        for step in suite["steps"]:
            if not isinstance(step, list) or not step or step[0] not in ("run", "gate", "preflight", "server-smoke"):
                raise ValueError("Suite steps must be run, preflight or gate argument lists")
            subprocess.run([sys.executable, __file__, *step], check=True)
        return
    if args.action == "stacks":
        rows = json.loads(args.report.read_text(encoding="utf8"))["stacks"]
        grouped = {}
        for row in rows:
            if args.start <= row["epochSecond"] <= args.end and args.thread.lower() in (row.get("thread") or "").lower():
                key = (row.get("thread"), row["leafOwner"], row["nearestMod"])
                grouped[key] = grouped.get(key, 0) + row["samples"]
        print("Samples | thread | executing owner | nearest mod")
        for k, n in sorted(grouped.items(), key=lambda item: -item[1]):
            print(n, *k, sep=" | ")
        return
    if args.action == "gate":
        return release_gate(args.directory, args.max_frame_p99, args.max_tick_p95, args.min_new_chunks_sec)
    if args.action == "host":
        host_report(args.capture, args.start, args.end)
        return
    if args.action == "preflight":
        print(json.dumps(preflight(inventory(game_dir(args.instance)), args.side), indent=2))
        return
    if args.action == "snapshot":
        write_json(args.out, inventory(game_dir(args.instance)))
    elif args.action == "diff":
        left, right = (json.loads(p.read_text(encoding="utf8"))["files"] for p in (args.left, args.right))
        print(json.dumps(differences(left, right), indent=2))
    else:
        experiment(args)


if __name__ == "__main__":
    raise SystemExit(main())

