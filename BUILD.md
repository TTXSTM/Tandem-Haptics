# Building and validating Tandem Haptics 0.4.1

This is an alpha build. The Fabric client loaded in a private Minecraft 1.21.4 test world. Hardware response, timing against rendered frames and support for every animation remain unverified. The other loaders have had offline checks only.

## Build from source

Use JDK 21, a compatible Gradle 8 release, Python 3.11 or later and an internet connection to resolve dependencies. Run these commands from the repository root in a POSIX shell. Supply a local path to Gson 2.11.0 for the final command.

```bash
gradle clean packages
gradle -p neoforge clean build
cp neoforge/build/libs/tandem-neoforge-0.4.1.jar build/distributions/
python3 -m venv .venv
.venv/bin/python -m pip install -r bridge/requirements.txt
.venv/bin/python tests/verify.py --gson /path/to/gson-2.11.0.jar
```

The root `packages` task writes the Fabric client, Paper plugin and legacy Forge client to `build/distributions/`. The Fabric JAR embeds its wire library. Install only the client JAR for that loader. The legacy client targets Java 8 bytecode.

NeoForge uses a separate Gradle project and compiles eight shared classes from the Fabric source tree. Its build uses ModDevGradle and NeoForge 21.1. See `build.gradle` and `neoforge/build.gradle` for the pinned dependencies. Copying the NeoForge JAR into the same directory lets the verifier inspect all four artifacts.

## Repeat the offline checks

The packaging environment used the Eclipse Java compiler (ECJ) and local libraries. The Gradle commands above were not run during packaging. The verification script checks versions, embedded classes, metadata, mixins and language keys. It runs the bridge tests and exercises each modern client's settings, UI, timing and protocol handling separately. The WebSocket tests use a simulator on a temporary local port. No device or server on port 12345 is required.

On Windows, `javac` 25.0.2 reported `AccessDeniedException` while closing JAR files. To use the Java 21 and ECJ path used for the archive checks, append `--ecj /path/to/ecj.jar --java /path/to/java21` to the verification command.

| Component | Evidence for this build |
| --- | --- |
| Fabric 1.21.4 | Compiled against Minecraft 1.21.4, Yarn build 8 and Fabric API 0.119.4. TinyRemapper converted names to intermediary mappings. ASM checked bytecode references. An earlier 0.4.0 game launch confirmed loading alongside Temptation Companions 1.3. No companion mod was loaded for the 0.4.1 screenshots. |
| Fabric and NeoForge | Local tests covered settings, profile import, menus and output limits. A simulated GeckoLib controller exercised markers, loops and cancellation. |
| GeckoLib 4 | Static checks covered the three-argument `processCurrentAnimation(DDZ)V` method in 4.8.4 and the overload with an animation state in newer versions. The checks inspected both return sites used by `PlaybackMixin`. In-game timing still needs validation. |
| Local protocol | WebSocket simulations for v3 and v4 covered single-output selection, movement commands, stopping and disconnection. Each hardware feature still needs a device test. |
| NeoForge 1.21.1 | Compiled against local API signatures. A simulated game loop exercised the HUD. |
| Forge 1.12.2 | Compiled against local API signatures for Java 8. Simulations covered gameplay events, input, GeckoLib 3, fractional ticks, speed changes, loops, timer fallback, cancellation, pause and opening the world to LAN. See the [Legacy guide](legacy/GUIDE.md). |
| Paper and Simple Voice Chat | Compiled against API signatures. A simulated Paper server checked subscription, rate limits and three events. The voice integration has yet to run in-game. |
| Python and HTML | Bridge and observer tests used simulated devices. Node with a simulated DOM tested archive import, filtering, export and Forge settings. The editor still needs a real-browser check. |

Upstream dependencies for the optional voice API, Forge, NeoForge and Paper were unavailable in the packaging environment. Local signatures can miss differences in the real APIs. Those helper classes are excluded from the JARs. Rebuild with the upstream dependencies and test each loader before relying on its integrations. Out-of-game menu previews use the same Studio code with a system font. Minecraft supplies its own font and background.

## In-game preview check

The [gallery](docs/screenshots/README.md) was captured with the published Fabric JAR, Minecraft 1.21.4, Fabric Loader 0.20.1 and Fabric API 0.119.4. A temporary client test harness opened the actual settings screen in a separate offline singleplayer world. Minecraft saved the rendered frames at 1920 × 1080. The HUD shows a screen-only test request at level 1/3 for 250 ms. External connections were disabled. No device, content mod or third-party integration was needed. Physical output timing remains unverified.

## In-game test plan

1. Launch each client separately in a disposable world. Start in Preview, check the fresh defaults and gain XP within a level. Earn an advancement, rejoin and check for duplicate events.
2. On Fabric and NeoForge, check focus loss, GUI scale, accessibility settings, HUD, hotkeys and repeated tests. Compare the selected motor with the server's device list. Disconnect the device during a session and check that output stops.
3. Use a simulator to compare markers at normal and double speed, a loop and an interrupted linear command. For each third-party mod, record exact versions, loader, event ID and a reproducible action. Try an unrelated action, an interrupted animation and an unavailable controller. Verify that private cues require a private world and that Learn mode produces no output.
4. Test the three Paper hooks with their plugins installed and a Fabric client connected. Repeat with each event disabled. Check microphone mute and unmute separately with Simple Voice Chat.
5. On legacy Forge, verify the HUD, the identity of the player who clicked, sound range, release of **G** and shutdown with **F9**. Check both `clip` and `timer` in preview. Use a simulator to verify that interrupting linear movement cancels any return command that has yet to be sent.
