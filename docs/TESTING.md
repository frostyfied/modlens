# Testing Modlens on Windows

## Server Mods Builder

Open **Server pack → Source settings**, choose the client instance or its `mods` folder, and click **Scan**. Python 3.11+ must be available as `python`. The scan matches local Prism `.index` records by file hash. You can also select a `.mrpack` or `modrinth.index.json`. Online lookup sends file hashes to Modrinth only when selected. Files with missing or conflicting evidence appear under **Needs review**. **Auto** keeps these in a draft export. A **Keep** or **Exclude** decision is saved for the file hash in that source folder.

Use **Copy list** or **Save report** for a list without copying JARs. Choose **Review export** and enter a new destination. If a retained mod requires an excluded provider, use the reported filename to review that decision. The export contains `mods/`, `client-only-mods.txt` and `server-mods-report.json`. The report lists any pack configuration or script directories that need separate handling.

Choose **Test export** and select your installed dedicated server, for example `C:\Users\Frost\Desktop\Neo 1.21.1`. Modlens verifies the exported hashes, copies the loader libraries into a disposable server, boots a fresh world with the exported JARs, and shuts it down after readiness. The sibling test directory contains its console log and `server-smoke.json`. This checks startup with fresh configuration. For a client join check, use the CLI with a separate Prism test client containing Modlens:

```powershell
python tools/server_pack.py 'D:\Exports\MyPack' --validate-existing --fixture 'C:\Users\Frost\Desktop\Neo 1.21.1' --validation-out 'D:\Exports\join-check' --client 'D:\Prism\instances\TestClient' --prism 'C:\Program Files\PrismLauncher\prismlauncher.exe'
```

Start with a small **Minecraft 1.21.1, NeoForge 21.1.266** pack and a saved single-player world. This gives you a fast way to distinguish installation trouble from a problem specific to a large pack. Later, repeat the same tests with a copy of a late-game base and a world with unexplored terrain.

## Build and launch

In PowerShell at the repository root, run:

```powershell
java -version
python --version
.\gradlew.bat :core:test :desktop:test :neoforge:build :desktop:installDist
python -m unittest discover -s tools -v
.\desktop\build\install\desktop\bin\desktop.bat
```

To create a Windows launcher with the Modlens M icon and a bundled Java runtime, run this after `:desktop:installDist`. Choose a destination that does not already contain a Modlens app image.

```powershell
jpackage --type app-image --name Modlens --dest build/windows --input desktop/build/install/desktop/lib --main-jar desktop-0.1.0-alpha.jar --main-class com.modlens.desktop.ModlensDesktopApp --icon desktop/src/main/resources/com/modlens/desktop/modlens.ico
.\build\windows\Modlens\Modlens.exe
```

Use JDK 21 and Python 3.11 or later. Python runs the experiment coordinator. For optional host process measurements, install psutil into that same interpreter with `python -m pip install psutil`. Manual benchmarking works without Python.

In Prism, right-click your **test instance**, open its folder, and open its game directory (`.minecraft` or `minecraft`). With the game closed, put **one copy** of `neoforge/build/libs/modlens-0.1.0-alpha.jar` into `mods`. Launch the instance and enter the fixture world. The desktop app should connect and show activity under **Live session**. If it doesn't, click **Discover Instance**, select the running game and click **Connect**. The running game writes `modlens-session.json` in its game directory. The file contains a local connection token, so leave it out of shared reports.

For a dev instance, use a second PowerShell window and run `.\gradlew.bat :neoforge:runClient`. To exercise the physical server distribution, use `.\gradlew.bat :neoforge:runServer` or the packaged JAR on a configured NeoForge server. The dedicated smoke command below uses an already installed server and its existing EULA configuration.

## Manual acceptance checks

| Feature | Test | Expected evidence |
|---|---|---|
| Startup | Start the desktop app before Minecraft, then reconnect after the title screen. | Startup & Loading shows total boot time and the intervals between lifecycle events. The boot profile covers the part after agent initialization. |
| Live telemetry | Enter a world, move between spawn and a busy base, and watch Live session. | FPS and tick work are separate. Heap, entity and chunk readings update. Entity totals refresh every 100 server ticks. |
| Stationary FPS | Open Benchmarks and select, Stationary Simulation Baseline, 5 s warm-up, 30 s measurement. Keep the game focused. | History gains one row. Double-click it for individual samples, click the milliseconds column to sort and find the worst hitch. Average FPS is 1000 divided by mean frame interval. |
| FPS sanity check | Run twice at a 30 FPS cap, then twice at 60 on an easy scene. Use an independent frame capture for comparison. | Most intervals should move from around 33 ms toward 17 ms if the game sustains the caps. A/B marks differing cap settings incompatible. Frame counts should scale with FPS. |
| Tails and hitches | Set the cap low enough that a short run contains fewer than 100 frames. During a separate long manual run, reproduce a hitch. | Sparse 1% lows and p99 displays show N/A in history. A long frame appears in the raw intervals and increments the count above 50 ms. The low-FPS metric uses the reciprocal of the mean duration of the slowest fraction of intervals. |
| Waypoint and manual gameplay | In a disposable open area, run Automated Waypoint Flight twice from the same anchor. Run Manual Custom Gameplay and move yourself. Cancel another run halfway. | Flight follows the same line. Manual movement stays under player control. Cancellation produces no completed result. Check original position and look direction after flight. For meaningful tests avoid terrain collisions and server movement corrections. |
| Server TPS and responsiveness | Use a running mob farm or machinery fixture. Compare idle and active copies. Attach separately to the dedicated server's session and run a stationary test with the chunk containing the base ticking. | Inspect tick durations, p95/p99 MSPT and achieved TPS. A 20 TPS target has a 50 ms tick budget. On a client connected to a compatible server, **Server round trip** shows periodic request/reply times including networking and scheduling. Dedicated-only captures have no client frames. |
| World generation | Use World Generation Stress on two copies of the same seed and position. Leave preparation off for the fresh run. Enable corridor preparation for the second run. | The server issues one full-chunk request at a time starting 32 chunks east of the anchor. Check raw request-to-ready timings, p95, and generated/existing counts. Preparation finishes before warm-up. The probe samples readiness on server ticks. Counters cover all server chunk-load events during measurement, including neighbors. |
| Host processes | Open Host Processes and wait for two refreshes. Compare Java and another active process. | Accessible process IDs, executable names and CPU share appear. Blank cells indicate unavailable counters. |
| Profiling and attribution | Start a JFR recording at 10 or 20 ms, reproduce the issue, then stop. Open **Inspect sampled stacks**. Filter by render thread, server thread, epoch second, or mod ID and press Enter. | The table identifies the executing class owner and nearest mod on the sampled stack. Select a third-party hotspot and click Test selected mod to prefill an experiment. Shared code and injected vanilla methods can have ambiguous ownership. |
| Hitch marker | During ordinary gameplay press **F8** after a hitch. Rebind “Mark performance hitch” in Minecraft Controls if needed. | The game displays a confirmation and writes a JSON file under the game's modlens-profiles folder. It contains the preceding frame intervals, up to ten seconds or 8192 timestamps. Use the marker epoch to inspect the same seconds in a JFR recording. |
| Diagnostics | Run Diagnostic Analysis after a busy interval and after a calm interval. Open a finding and inspect the underlying measurement and time window. | A backlog and save activity can support a suspicion. Disk latency requires separate evidence. |
| History, comparisons and export | Finish two runs, close and reopen the desktop app, then compare the same pair. Export HTML and Markdown and open each. | Raw measurements and counts reload. Legacy rows are labeled. Differences in scenario, seed, anchor or recorded settings appear as caveats. Similar runs can show separate FPS and MSPT tradeoffs. |
| Manual mod manager | On a disposable pack with Minecraft closed, browse to its mods directory and toggle an optional JAR. Toggle it back. Try the connected running instance. | The file moves between .jar and .jar.disabled and the timestamp updates. The connected instance is locked. A missing session marker cannot prove a game is stopped. Use the Experiments tab for dependency-aware changes. |
| Instrumentation overhead | Repeat the same fixed route with an external frame capture, first without Modlens, then with it installed, then during active JFR profiling. Alternate order across several pairs. | Compare frame-time distributions, tick times and spread. Record the overhead on your machine, especially at a large base. |

An interactive run measures the current world. Use a disposable copy for pre-generation or exploration. Fresh versus pregenerated **disk** behavior requires saving the prepared world, exiting the game and reopening a copy. Immediate preparation may also warm memory caches.

## First paired experiment

1. Close the source instance. Keep Prism installed and signed in. Make sure the test world can be opened without a missing-pack confirmation dialog.
2. In **Experiments**, select the **Prism instance folder** containing instance.cfg, enter the exact folder name from saves, and choose the Prism executable in Launcher settings. Leave mod IDs empty for a first baseline-versus-baseline run.
3. Choose one pair for the first smoke test. Preview dependent mods, then run the pair. Modlens creates a separate sibling Prism instance for each launch, opens the world, measures, saves a result and exits Minecraft.
4. Repeat with the ID of an optional mod. Use two or more pairs. The order alternates between pairs. The report directory appears in the panel, and completed runs are imported into benchmark history.
5. Verify the source mods, configs, and save are intact. Disposable instances retain their worlds and logs for inspection. After closing Minecraft, remove only the generated **modlens-trial-…** instances you no longer need using Prism. Budget disk space for one instance copy per launch.

## Command-line testing

Set these values for your machine. The instance variable points **one level above the game directory**. Use a new output directory per experiment.

```powershell
$instance = 'D:\Prism\instances\MyTestPack'
$world = 'BenchmarkWorld'
$prism = 'C:\Program Files\PrismLauncher\prismlauncher.exe'
$candidate = 'replace_with_a_mod_id'
python tools/experiments.py snapshot "$instance" before.json
python tools/experiments.py preflight "$instance" --side CLIENT
python tools/experiments.py run "$instance" "$world" --prism "$prism" --disable $candidate --pairs 2 --out run-one --preview
python tools/experiments.py run "$instance" "$world" --prism "$prism" --disable $candidate --pairs 2 --out run-one --profile
python tools/experiments.py snapshot "$instance" after.json
python tools/experiments.py diff before.json after.json
```

| Experiment | How to exercise it |
|---|---|
| Dependencies and revisions | Disable a library used by another mod and inspect the preview. Snapshot two pack revisions and run **diff**. **preflight** checks duplicate IDs, missing dependencies, sides on declarations, and simple numeric version ranges. For a paired comparison use **--variant-instance** with a second closed Prism instance containing an identical world fixture. |
| Several suspects | Use **--disable mod_a mod_b mod_c --screen --budget 16**. Inspect screen.json for ranked paired p99 deltas and the exact dependent JARs tested. A shared dependency group limits what can be attributed to a single mod. |
| Interactions | Use **--disable mod_a mod_b --interaction**. Inspect interaction.json for the combined change minus the two individual changes per pair. Check whether dependency closure made two groups identical before interpreting this value. |
| Slow generation | Use **--scenario WORLD_GEN_STRESS --distance 2048**. Repeat in a new output directory with **--pregenerate**. Compare equivalent completed requests and how many finished during the measurement period. |
| Startup crash isolation | Choose candidate IDs from the diff between a working and failing pack. Use **--disable mod_a mod_b --signature "distinctive error text" --budget 16**. Baseline must reproduce the signature and disabling all candidates must allow the benchmark to finish. A different failure or timeout stops the search. Inspect isolation.json, the tested groups and the crash reports. |
| Interrupted runs | Close the coordinator during a trial. Close any still-running trial game. Repeat the same command and output path with **--resume**. Successful trials are reused. Interrupted work receives a fresh clone. The pack or fixture changing should reject resume. |
| Host contention | With psutil installed before capture, run **host** on the trial's host JSONL file. Restrict with **--start** and **--end** using epoch seconds. Compare CPU share, resident memory and available I/O counters for Java and other processes. CPU uses one fully busy core as 100%. |
| Profile correlation | Add **--profile** to each trial, then run **stacks** on its stacks JSON. Use **--thread "Server thread"** or **--start** and **--end** to select a window. Compare the same seconds with the host capture. GPU timing and per-mod FPS costs require independent evidence. |
| Performance budgets | Run **gate run-one --max-frame-p99 35 --max-tick-p95 50**. Try an unrealistically tight threshold and verify a nonzero exit code. **--min-new-chunks-sec** also checks generation throughput. |
| Dedicated readiness and joining | Run **server-smoke** with a closed installed server fixture. Add **--client** pointing to a closed Prism client with the rebuilt agent, and **--prism** if needed. The command copies the server, binds it on loopback, waits for ready, launches the copied client, records a short run after joining, and sends stop to the test server. |
| Release checks | **suite** accepts a JSON file containing ordered argument lists. It stops at the first command that exits unsuccessfully. Use new output folders for each release. Preflight messages are advisory. Gate thresholds fail the suite. |

Examples from the repository root:

```powershell
python tools/experiments.py gate run-one --max-frame-p99 35 --max-tick-p95 50
python tools/experiments.py server-smoke D:\Fixtures\NeoForgeServer --client "$instance" --prism "$prism" --out server-check
python tools/experiments.py suite release-checks.json
```

A minimal release-checks.json, assuming Prism is on PATH:

```json
{
  "steps": [
    ["run", "D:\\Prism\\instances\\MyTestPack", "BenchmarkWorld", "--pairs", "2", "--out", "release-runs"],
    ["gate", "release-runs", "--max-frame-p99", "35", "--max-tick-p95", "50"]
  ]
}
```

## Reading a result

Start with runs.json for the launch outcome, manifest.json for the tested files and fixture hashes, and comparison.json for the paired deltas. Individual trial JSON files contain the benchmark settings and chronological frame, tick, chunk and response samples. Check the **direction and spread across pairs**. Lower frame time and MSPT are improvements. Higher FPS and chunk throughput are improvements. Repeat a baseline-versus-baseline series to measure ordinary variation.

If a trial times out, inspect its Prism console, logs/latest.log, crash-reports folder and the stage in runs.json. A launcher prompt, missing dependency, blocked server login, world compatibility screen or stalled world load can all prevent a measurement. A timeout produces no performance verdict. Close any leftover trial game before resuming. A CPU profile is statistical, the per-process monitor depends on OS permissions, and a mod removal can change the workload itself. Keep the fixture representative of the pack you intend to release.

