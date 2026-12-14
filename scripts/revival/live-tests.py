#!/usr/bin/env python3
"""Runs RevivalPaper's live-server tests on a throwaway server.

Build first:
    ./gradlew createPaperclipJar :purpur-server:revivalLiveTestPlugin

The run gets a fresh temporary server folder (offline mode, flat world, accepted EULA) with the
RevivalLiveTests plugin and a random nonce. The plugin drives two fake players through the real packet
handlers and logs REVIVAL_LIVE_PASS / REVIVAL_LIVE_FAIL lines carrying that nonce; this script fails unless
REVIVAL_LIVE_DONE <nonce> appears and no failure does. The Mojang server jar and libraries Paperclip
unpacks are cached in purpur-server/build/revival-live/ so later runs start offline.

    live-tests.py --suite perf

runs the performance smoke test instead: one player among mobs at night, once with the stock revival.yml and
once with revival-perf-on.yml (every performance switch on). Those runs also fail on any ERROR line.

    live-tests.py --suite nameplates

runs only the nameplate and name mask scenarios, which the default run ends with.
"""

import argparse
import pathlib
import secrets
import shutil
import socket
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
LIBS = ROOT / "purpur-server/build/libs"
CACHE = ROOT / "purpur-server/build/revival-live"
TIMEOUT = 600
PERF_ON = pathlib.Path(__file__).with_name("revival-perf-on.yml")
# The switches that are JVM flags rather than revival.yml keys; the perf-on run sets them too
PERF_ON_FLAGS = ["-Drevival.disable-vanilla-profiler=true", "-Drevival.disable-vanilla-debug-feature=true", "-Drevival.enable-fma=true"]


def free_port() -> int:
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        return probe.getsockname()[1]


def run(server_jar: pathlib.Path, plugin: pathlib.Path, suite: str = "combat", perf_on: bool = False,
        keep_going: bool = False) -> bool:
    server = pathlib.Path(tempfile.mkdtemp(prefix="revival-live-"))
    for shared in ("cache", "libraries", "versions"):
        (CACHE / shared).mkdir(parents=True, exist_ok=True)
        (server / shared).symlink_to(CACHE / shared, target_is_directory=True)
    (server / "plugins").mkdir()
    shutil.copy(plugin, server / "plugins" / plugin.name)
    (server / "eula.txt").write_text("eula=true\n")
    if perf_on:
        shutil.copy(PERF_ON, server / "revival.yml")
    elif suite == "combat":
        # The combat checks are 1.7.10 numbers; a world that names no profile now gets hcfr, and no item is legacy
        # unless it is listed or marked, so list the swords the checks fight with, as HCF Revival does
        (server / "revival.yml").write_text(
            "world-settings:\n  default:\n    legacy-combat:\n      knockback-profile: legacy-1.7\n"
            "      weapons: ['#minecraft:swords']\n")
    (server / "server.properties").write_text(
        f"server-ip=127.0.0.1\nserver-port={free_port()}\nonline-mode=false\n"
        "level-type=minecraft:flat\ngenerator-settings={\"layers\":[{\"block\":\"minecraft:bedrock\",\"height\":1},"
        "{\"block\":\"minecraft:stone\",\"height\":3}],\"biome\":\"minecraft:plains\"}\n"
        "generate-structures=false\nview-distance=2\nsimulation-distance=2\n"
        "spawn-protection=0\nmax-players=4\npvp=true\n"
        "enable-query=false\nenable-rcon=false\n")

    nonce = secrets.token_hex(8)
    log = server / "live-tests.log"
    print(f"Running {suite} live tests{' with every performance switch on' if perf_on else ''} in {server}", flush=True)
    with log.open("w") as stream:
        try:
            subprocess.run(
                ["java", f"-Drevival.livetest.nonce={nonce}", f"-Drevival.livetest.suite={suite}",
                 f"-Drevival.livetest.perf-on={str(perf_on).lower()}", *(PERF_ON_FLAGS if perf_on else []),
                 f"-Drevival.livetest.keep-going={str(keep_going).lower()}",
                 "-Dpaper.disableMigrationDelay=true",
                 "-Dterminal.jline=false", "-Dterminal.ansi=false", "-Xms512M", "-Xmx2G",
                 "-jar", str(server_jar), "--nogui"],
                cwd=server, stdin=subprocess.DEVNULL, stdout=stream, stderr=subprocess.STDOUT,
                timeout=TIMEOUT, check=False)
        except subprocess.TimeoutExpired:
            print(f"Server did not finish within {TIMEOUT}s")

    output = log.read_text(errors="replace")
    (CACHE / "logs").mkdir(parents=True, exist_ok=True)
    saved = CACHE / "logs" / f"live-{suite}{'-on' if perf_on else ''}.log"
    shutil.copy(log, saved)  # for CI to upload
    for line in output.splitlines():
        if f"REVIVAL_LIVE_PASS {nonce}" in line:
            print(f"PASS {line.split(nonce, 1)[1].strip()}")
    if keep_going:
        missed = [line.split(nonce, 1)[1].strip() for line in output.splitlines() if f"REVIVAL_LIVE_MISS {nonce}" in line]
        print("\n".join(f"MISS {miss}" for miss in missed))
        print(f"{output.count(f'REVIVAL_LIVE_PASS {nonce}')} passed, {len(missed)} missed")
    failed = f"REVIVAL_LIVE_FAIL {nonce}" in output
    done = f"REVIVAL_LIVE_DONE {nonce}" in output
    if suite == "perf" and " ERROR]" in output:
        print("The server logged an error")
        failed = True
    if failed or not done:
        if not keep_going:
            print(output[-15000:])
        print(f"FAILED. Log: {log}")
        return False
    shutil.rmtree(server)  # a passing run's world is no use to anyone, and a hundred of them fill a disk
    print(f"All live tests passed. Log: {saved}")
    return True


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--suite", choices=("combat", "perf", "nameplates"), default="combat")
    parser.add_argument("--keep-going", action="store_true",
                        help="count failed checks and run the rest, instead of stopping at the first")
    args = parser.parse_args()
    suite = args.suite
    jars = sorted(LIBS.glob("purpur-paperclip-*.jar"))
    plugin = LIBS / "revival-live-tests.jar"
    if not jars or not plugin.is_file():
        print("Build first: ./gradlew createPaperclipJar :purpur-server:revivalLiveTestPlugin", file=sys.stderr)
        return 1
    if suite == "perf":
        return 0 if run(jars[-1], plugin, suite) and run(jars[-1], plugin, suite, perf_on=True) else 1
    return 0 if run(jars[-1], plugin, suite, keep_going=args.keep_going) else 1


if __name__ == "__main__":
    sys.exit(main())
