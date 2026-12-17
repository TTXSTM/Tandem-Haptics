# Tandem Haptics Legacy 0.4.1 for Forge 1.12.2

Legacy works in a private single-player world. The client writes event numbers and pulse settings to a local session file under `config`. The Python observer, `legacy_player.py`, reads that file. Tandem reads game events without recording audio, speech, chat or mod network packets.

Use the JAR and observer from the same release. **Start in preview.** Physical output requires `--live` and a deliberate choice of one output. Use only equipment you control, with the consent of everyone affected. Intimate devices are for adults only. Keep the hardware stop within reach.

| Key | Action |
| --- | --- |
| **F8** | Learn event IDs for 15 seconds with output off. Press again to leave. |
| **F9** | Start or end a session. During learning, this key only closes the list. |
| **F10** | Request a level 1 test pulse lasting 250 ms. Linear output uses a longer round trip. |
| **Hold G** | Listen for nearby mod sound events and follow the selected animation. |
| **G + right-click** | Select a nearby entity before the animation starts. Keep holding **G**. |

## First run in preview

1. Put `tandem-legacy-0.4.1.jar` in the `mods` folder of a separate Forge 1.12.2 instance. Fabric 1.21.4 modules are incompatible with this installation.
2. Install Python 3.11 or later. Open PowerShell in the `bridge` folder. Set `$cfg` to the actual `config` folder for the instance you will launch. The example uses the standard Minecraft directory.

```powershell
$cfg = "$env:APPDATA\.minecraft\config"
py -3 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe legacy_player.py "$cfg"
```

3. Enter a private world, press **F9**, wait half a second and press **F10**. Look for `Preview` in the terminal. The in-game HUD shows the event, requested strength and duration.
4. Press **F9** to end the session. Opening a menu, losing focus, dying, changing players, opening the world to LAN or stalling the game loop for more than three seconds also ends the session. Each session lasts up to 30 minutes. To start over, restart the observer and press **F9** again.
5. Once preview works, connect a device through Intiface Central with protocol v4 or start the [Love Spouse bridge](../bridge/README.md). For live vibration, run the command below, select one output and start a fresh session in the game.

```powershell
.\.venv\Scripts\python.exe legacy_player.py "$cfg" --live
```

If the observer stays silent, check that `$cfg` points to the same instance as the JAR. Start the observer before you press **F9**. The observer waits for a new session.

## Choose a single output

The Love Spouse bridge exposes vibration only. Rotation and linear travel require a compatible feature on a device connected through Intiface v4. Every enabled event, including **F10**, uses the chosen output for that session. To limit output to one animation, disable `damage`, `xp` and `advancement` in `tandem-legacy.txt` and keep only the desired `@` entry in the profile.

Preview one of the following commands first. Neither command connects to hardware.

```powershell
.\.venv\Scripts\python.exe legacy_player.py "$cfg" --output rotate --cap 1
.\.venv\Scripts\python.exe legacy_player.py "$cfg" --output linear --cap 1
```

Before a hardware test, clear the mechanism's path. Add `--live` to the chosen command, verify the output and follow the confirmation prompt. Use `--reverse` for negative rotation or movement toward smaller positions from center, where supported.

| Output | Levels 1, 2 and 3 after the cap | Requirements |
| --- | --- | --- |
| `vibrate` | Up to ⅓, ⅔ or the full scale | A `Vibrate` range starting at zero with at least three steps. |
| `rotate` | Nominally 1/9, 2/9 or ⅓ of the directional range, rounded to device steps with a minimum of one step | Type `ROTATE` to confirm. Reverse requires negative `Rotate` values. |
| `linear` | From center by 5%, 10% or 15% of full travel, then back | Requires `HwPositionWithDuration`. Manually set the mechanism to the displayed center before typing `CENTER`. |

Each linear leg takes 300–375 ms, depending on the device. The round trip takes 600–750 ms even for **F10**. Interrupting a move cancels any unsent return command and ends the session. A mechanism may finish a command it has already received. Verify that it has stopped and check its position before restarting.

The default `--cap 1` limits requests to level 1. The other options are `--cap 2` and `--cap 3`. Actual force varies by device. If a stop command fails, use the hardware stop.

## Blended vibration

When a new event arrives during a vibration, it can extend the current pulse without a stop in between. A stronger event raises the requested level within `--cap`, even when it would finish before the current pulse. A weaker event can extend the duration while preserving the higher level. For example, two 500 ms pulses starting 200 ms apart produce a continuous 700 ms vibration. The HUD shows `extend` when a request changes. With `--cap 1`, the device stays at level 1.

- A continuous series lasts at most two seconds from the first request.
- In any ten-second window, the limit is six separate starts and 4.5 seconds of total vibration.
- A new series can start only once 1.8 seconds have passed since the previous start and 400 ms since the previous end.
- Skipped events expire immediately. Switching clips or releasing **G** cancels the associated requests.

To check blending without hardware, start preview, press **F9**, wait half a second and press **F10** twice less than 250 ms apart. Rotation and linear movement continue to use separate starts.

For a compatible vibration observer, `config/tandem-merge.txt` contains the active session number. The observer creates this file automatically. If it does not confirm blending support, the client sends separate pulses using the original format.

## Configure game events

Create `config/tandem-legacy.txt` as UTF-8. Each line contains an event key, strength from 1 to 3 and duration from 150 to 750 ms. To disable an event, replace both numbers with `off`. A fresh installation enables only these three game events.

| Key | Default | Trigger |
| --- | --- | --- |
| `damage` | Level 2 · 380 ms | Combined health and absorption decrease. |
| `xp` | Level 1 · 220 ms | The experience bar or level increases. |
| `advancement` | Level 2 · 500 ms | A new standard advancement notification appears. |

Hidden notifications can prevent the advancement cue. If multiple events coincide in the same tick, the test has priority, followed by damage, advancement and XP. After editing a profile during a session, end the session, restart the observer and press **F9** again.

This example turns XP off and adds two optional interactions.

```text
damage 1 270
xp off
advancement 2 460
double_shift 1 180
interact:example:festival_host 1 310
```

`double_shift` means two presses of **Left Shift** within 550 ms. `interact:example:festival_host` matches your own right-click on that exact entity type. The shorter `interact:example` matches any eligible entity in that namespace. Prefer exact IDs to avoid unwanted cues. The event records the interaction attempt and cannot tell how a dialogue ended.

## Learn IDs without a device

You can leave Python and Intiface closed. The HUD holds the last six distinct IDs in memory. Learning never writes them to disk or sends hardware commands.

1. With the session off in a private world, press **F8**. The HUD displays **Learn · output OFF** with a 15-second countdown. If you see **F9 stop**, end that session first.
2. Hold **G** to list mod sound events within two blocks. An entry such as `example:click` means the client received that sound ID. The `minecraft` namespace is excluded. A sound alone cannot identify its source.
3. Keep holding **G** and right-click an eligible entity within four blocks. The list shows a click key such as `interact:example:host`. If a compatible GeckoLib 3 controller is available, the list also shows active names such as `@example:ArmWave`. Case matters. **no Gecko3** means the controller could not be read. Right-clicking still performs the normal in-game interaction.
4. While holding **G**, look for the clip position in milliseconds next to the active `@ID`. To use the moment displayed as **500 ms**, enter `500` as the fourth field on the animation line. The first marker may range from 0 to 2000 ms. **timer** without a number means the playback clock is unavailable.
5. Release **G** to pause discovery. Copy the IDs before the countdown ends. Put `interact:` keys in `tandem-legacy.txt` and sounds and `@` names in `tandem-sounds.txt`. Set a strength and duration for each. Discovery leaves everything disabled until you configure it.
6. Press **F8** to leave early. During learning, **F9** also closes the list and **F10** is ignored. The list clears on exit, opening a menu, losing focus or opening to LAN.

### Select an entity for your build

Both learning and active sessions exclude players, entities marked as young by Minecraft's `isChild()` and entities for which the flag cannot be read. A third-party mod may leave the flag unset for a young character. For intimate feedback, choose only characters known to be adults. Sound events are processed independently of entity selection.

An interaction that opens a menu ends the session. If that prevents discovery, check the mod's public documentation for IDs. Some SchnurriTV builds use the `sexmod` namespace. If **G + right-click** identifies `sexmod:jenny`, these example entries in `tandem-legacy.txt` assign a cue to that type and disable it for another.

```text
interact:sexmod:jenny 1 240
interact:sexmod:ellie off
```

The broader `interact:sexmod 1 240` rule covers the whole namespace. An exact rule takes precedence, including `off`. If Minecraft returns no ID, the client checks for the `com.schnurritv.sexmod.` package prefix and can apply only the namespace rule. A familiar name alone cannot establish compatibility with a specific release, its animations or sounds.

## Use the Fapcraft 1.1.3 preset

Back up any existing profile files. For [Fapcraft 1.1.3](https://github.com/ReverseEngineeringEnthusiasts/Jenny-Mod-Fapcraft/releases/tag/v1.1.3), copy both `tandem-sounds.txt` and `tandem-timeline.txt` from the [Forge preset folder](../presets/Fapcraft-Forge-1.12.2) into the instance's `config` folder. The prepared Fapcraft pack already contains both files.

The preset contains 53 markers for 33 clips, derived from that release's resources. The packaged Legacy reader accepted all 33 IDs and 53 markers in an offline check. In-game behavior and device timing remain unverified. IDs and animation data can differ between builds with similar names.

## Select a sound or an animation marker

The modern and legacy clients share the `config/tandem-sounds.txt` format. Use only the entries you need for the installed version. The `sound_profile.py` tool reads a local JAR's sound list without running its classes. Replace these examples with IDs from your installation.

```text
example:dance.step 1 230
@example:ArmWave 2 340 500
```

**Sound.** Hold **G** as the sound plays. Tandem checks for the selected ID within two blocks of the player. A line containing only a sound ID defaults to level 1 and 340 ms. Several scenes or nearby entities may share an ID.

**Animation.** Preserve capitalization in `@namespace:ExactAnimationName`. Hold **G** and right-click the entity within four blocks **before** the desired animation starts. Keep holding **G**. Tandem follows only the most recently selected entity for up to 90 seconds while it remains within four blocks. It skips a pass already in progress at the first observation.

**First marker.** In `@example:ArmWave 2 340 500` the request is a level 2 pulse for 340 ms at the 500 ms marker. The optional fourth field applies only to `@` entries and defaults to zero. Set the type of movement when starting the observer.

**Multiple markers.** Each row of `tandem-timeline.txt` contains the ID, clip length, first marker and subsequent markers. All times are in milliseconds. A readable clip clock supports up to 32 markers per pass. The first marker must match the one in `tandem-sounds.txt`. Changing that marker alone leaves only the first point active. Missed markers never form a queue.

**`clip` on the HUD.** With a compatible GeckoLib 3 controller, Tandem checks playback time, the start offset and speed every game tick. At double speed, a 500 ms marker arrives after roughly 250 ms. At half speed it takes about a second. Each marker can fire once per pass. A new pass starts only when the controller actually resets. Rate limits still apply.

**`timer` on the HUD.** If the animation name is available without a playback clock, the client waits the configured delay from the detected start using elapsed time. Only the first marker can fire. Speed changes and loops are ignored in this mode.

**Cancellation.** Interrupting a clip, changing targets, releasing **G** or leaving the active world cancels a pending cue. For an issued pulse, the client requests a stop at its next check. A cue is skipped if more than one controller reports the same name or if the check is over 250 ms late.

**Timing and compatibility.** The marker schedules a movement request. Game ticks, transport latency and the physical actuator affect the result. The experimental reader requires `software.bernie.geckolib3.core.IAnimatable` and a GeckoLib 3 factory with one existing data entry. It never creates a controller. Shared factories with multiple entries, custom animation engines, missing APIs or changes to internal fields can prevent detection.

Keep each configuration file under 32 KiB and use trusted profiles. The local `tandem-session.txt` file carries session commands. Keep it private and restrict write access to your own account.

## Validation and developer references

The Legacy client was compiled to Java 8 bytecode against local Forge API signatures. A simulated client exercised health and XP changes, advancement notifications, local click checks, proximity, holding and releasing **G**, session shutdown on LAN, and the **F8** timer and filters for players and young entities. The tests also checked that learning clears its list and creates no session file.

Animation tests covered 0.5× and 2× playback, speed changes, loops, fractional ticks, timer fallback, lateness of 250 and 251 ms, interruption, pause, target changes and replacement of an animation instance. Vibration tests covered extensions, strength changes, rate and duration limits, cancellation on a clip change and loss of the observer's acknowledgement. The Python observer was tested against a v4 simulator. Full Forge gameplay, third-party integrations and hardware response remain unverified.

The timing model was checked against [AnimatedGeoModel for 1.12](https://raw.githubusercontent.com/bernie-g/geckolib/1.12/src/main/java/software/bernie/geckolib3/model/AnimatedGeoModel.java) and the [GeckoLib 3 AnimationController](https://raw.githubusercontent.com/bernie-g/geckolib-core/master/src/main/java/software/bernie/geckolib3/core/controller/AnimationController.java). Exact builds may differ. Related references include [Forge 1.12 interaction events](https://raw.githubusercontent.com/MinecraftForge/MinecraftForge/1.12.x/src/main/java/net/minecraftforge/event/entity/player/PlayerInteractEvent.java), [sound events](https://raw.githubusercontent.com/MinecraftForge/MinecraftForge/1.12.x/src/main/java/net/minecraftforge/client/event/sound/PlaySoundEvent.java) and the [GeckoLib 3 factory](https://github.com/bernie-g/geckolib-core/blob/master/src/main/java/software/bernie/geckolib3/core/manager/AnimationFactory.java).
