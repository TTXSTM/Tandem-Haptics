# Animation presets

Each preset pairs animation IDs with timing markers for one build of a mod. Start in **Preview** to check the timing on screen without connecting a device. These files contain configuration data only. Install the matching mod separately.

## Choose a preset

Match the mod version, Minecraft version and loader. Several ports share the same mod ID and cannot run together. Use a separate game instance for each port.

| Preset folder | Minecraft and loader | Source build | Clips | Markers |
| --- | --- | --- | ---: | ---: |
| `TC-Fabric-1.21.4` | 1.21.4 Fabric | Temptation Companions 1.3 | 73 | 110 |
| `Fapcraft-Forge-1.12.2` | 1.12.2 Forge | Fapcraft 1.1.3 | 33 | 53 |
| `Jenny-NeoForge-1.21.1` | 1.21.1 NeoForge | JennysMod 1.1.0 by Mine335 | 33 | 53 |
| `PleasureCraft-Fabric-1.21.4` | 1.21.4 Fabric | PleasureCraft `a015b66` | 18 | 26 |
| `NeoJenny-NeoForge-1.21.1` | 1.21.1 NeoForge | NeoJenny `fa1e761` | 33 | 53 |

The five presets contain 190 clip entries and 295 markers. Some ports share clips, so the totals include repeats across builds.

## Install the two files

1. Close the game and open the game directory for the instance you intend to use.
2. Back up any existing `tandem-sounds.txt` and `tandem-timeline.txt` in its `config` folder.
3. Copy **both files from one preset folder** directly into `config`. If the instance already has this pair, skip this step.
4. Start the game. On Fabric and NeoForge, saved changes to individual cues take precedence over the imported defaults.

The final paths are `config/tandem-sounds.txt` and `config/tandem-timeline.txt`. A nested preset folder inside `config` will go unread.

## Check the timing

### Fabric and NeoForge

1. Enter a private singleplayer world with LAN sharing off.
2. Press **H**, open **My cues** and confirm you are 18 or older for this session. Check the preset name in the header after confirmation.
3. Use the **Enabled** filter to review the clips. For a clean test, disable unrelated cues, including damage, XP gain and advancements.
4. Choose **Device → Preview → Play**. Right-click the target entity within six blocks before the animation starts. Watch the preview as the animation plays.
5. Press **H** to end the session. Press **H** again to edit the settings.

### Forge 1.12.2

Follow the [Legacy setup guide](../legacy/GUIDE.md) and run the matching Python observer in preview mode. In a private singleplayer world, use **F8** to inspect IDs before starting a session. Press **F9** to start. Hold **G** and right-click the target within four blocks before the animation starts. Keep holding **G** during playback. Press **F9** again to end the session.

## How to read the files

All times are in milliseconds from the start of one pass through a clip. A marker requests an output change. Actual response depends on the device and its connection.

| File | Columns, in order |
| --- | --- |
| `tandem-sounds.txt` | Animation ID, strength level, pulse duration, first marker |
| `tandem-timeline.txt` | Same animation ID, clip length, first marker, any additional markers |

The timeline adds markers only to clips already listed in the first file. With playback timing available, Tandem can follow up to 32 markers per pass. The first marker must fall within the first two seconds. Later markers can extend beyond that window.

If only the first marker fires, check whether the client can read the playback clock. Without that clock Tandem uses a timer for the first marker only. Editing the first marker in the modern client also leaves a single marker. Reset that cue in the editor to restore the preset sequence.

## How the presets were built

The [timing tool](../bridge/timing_profile.py) selects animation variants at different speeds and skips idle states, walking, combat and ambiguous IDs. It excludes standalone sound cues and clicks. It looks for timing evidence in this order.

1. An event timestamp in the animation data.
2. A message timestamp whose alignment with movement is inferred.
3. An estimate from matching changes of direction on at least two animation tracks.

Presets start at strength level 1 or 2. Marker spacing informs pulse duration. The initial vibration cap is one third of the advertised range. Overlapping pulses can merge, and rate or duration limits can suppress individual pulses.

The checks covered file consistency and controller playback in software. A clip can exist in the source files without being reachable in game. Mechanical latency has not been calibrated for individual devices.

## Source revisions

These GitHub repository names and revisions identify the exact inputs. The first three presets use animation data from release JARs whose checksums were verified. The last two use JSON files from the specified commits. Other builds can change IDs or timing.

| Project | Repository | Tag or commit |
| --- | --- | --- |
| Temptation Companions | `nxrtwee/Temptation-Companions` | `1.3` |
| Fapcraft | `ReverseEngineeringEnthusiasts/Jenny-Mod-Fapcraft` | `v1.1.3` |
| JennysMod | `Mine335/JennysMod1.21.1` | `v1.1.0` |
| PleasureCraft | `Saml-ISM/PleasureCraft` | `a015b665ceabcf0e94cb2d6e9303e3b72575dbe0` |
| NeoJenny | `nicetraining/PooPooWumboDoodyCraft-source` | `fa1e7614926f0d289a4c2c8ea63aac8b9af9b823` |

Third-party mods and their assets belong to their respective authors. No third-party mod binaries, models or animation files are included in these presets.
