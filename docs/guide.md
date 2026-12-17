# Tandem Haptics player guide

[Install the Fabric client](../README.md#try-it-in-a-minute) · [Connect a device](#connect-a-device) · [Private profiles](#private-profiles) · [Troubleshooting](#troubleshooting)

## First test

Enter a world and press **H**. Check the status at the top of the panel. **Preview** means the waveform stays on screen and the mod sends no commands to hardware. Open **Game** and select a row by its name. The small switch at the right of that row controls whether the event can fire during play.

| Default event | Level | Time | Easy way to identify it |
| --- | ---: | ---: | --- |
| Damage | 3 | 430 ms | A sharp response to losing health |
| XP gained | 1 | 220 ms | A brief tap when you collect XP |
| Advancement | 2 | 550 ms | A longer pulse for a new advancement |

The requested level is capped by **Global limit**, which starts at 1/3. To compare levels on screen, select **Device → Preview → Vibration**, choose **Blend**, raise the preview limit to 3/3 and click **Example**. The sequence requests levels 1, 3 and 1. The waveform rises to 3 and holds that peak until the series ends. Return to 1/3 before selecting hardware.

For a repeatable game test, enable **Jump** and disable the three defaults. Click **Play**, jump once, then press **H**. Press **H** again and restore the defaults you want. Click the reset arrow on a selected event to restore its original values.

![A screen-only test pulse and the waveform displayed at the top of the game](screenshots/04-hud.png)

| Control | What it does |
| --- | --- |
| **H** | Opens the menu when idle. Ends a running session or learning window. |
| **K** | Tests a pulse during play. With live output enabled this can move hardware. During animation learning it records a marker instead. |
| **Esc** in the settings | Closes the menu and stops the current preview. |
| **Preview** at the bottom of the screen | Plays the selected cue on screen, even for an event that is disabled. |
| **Test motor** | Sends a real command to the selected output. Check the device first. |
| **Play** or **Enable** | Starts an on-screen or a live session, respectively. |

## Shape and timing

Use the slider for a duration from 150 to 750 ms. Vibration and rotation can use steady, rising or fading levels when the output allows enough time for changes. Choose **Gap 520 ms** for separate pulses. With **Blend**, overlapping local vibration cues use the higher peak and later end time, subject to the limits below.

A vibration series lasts at most two seconds. A new series may be delayed after a full stop. The direct bridge waits at least 360 ms. The client permits at most six starts and 4.5 seconds of output per ten seconds. Server events are limited to one every five seconds. Server cues, rotation and linear travel stay separate. A 30-minute session limit applies.

## Connect a device

![Device controls in Preview, showing the default cap, playback modes and supported output types](screenshots/02-device.png)

**Adults only for intimate devices.** Use equipment you own and have permission to operate. Make sure everyone affected agrees. Keep a physical power switch accessible. Verify the stop action before relying on any software control.

1. Choose one connection path. For a supported device, connect it in [Intiface Central](https://intiface.com/central/) and start its local server. For the dedicated Love Spouse bridge, follow the [bridge instructions](../bridge/README.md) instead.
2. In **H → Device**, select **Intiface v4** or **Intiface v3** to match the server. Use **v4** for the direct bridge. The client connects to `ws://127.0.0.1:12345` only. Keep the service on loopback.
3. Press **Select motor** to cycle through the outputs. Check the displayed name and type. Start at 1/3. All enabled events use that same output. A device with app or remote control may expose no compatible output.
4. Disable unwanted events. With the device clear of obstructions, click **Test motor** once. Check that the selected output responds and stops. End the test immediately if a different device responds.
5. Click **Enable** for a live session. Press **H** in play to end it. If you lose focus, leave the world or disconnect, verify the hardware is off before reconnecting.

| Output | What to check |
| --- | --- |
| Vibration | Start at 1/3 of the advertised scale. Some devices have a minimum value above that limit. |
| Rotation | Confirm direction and clearance each session. Speed is capped at one third of the advertised range. Reversal requires a reversible output. |
| Linear | Position the mechanism at its midpoint before confirming. The target moves 5%, 10% or 15% of total travel from center, then back. Each leg takes 300–500 ms subject to device limits. |

**Stopping matters.** A v3 stop applies to the whole selected device. A linear move can finish after a software stop. Check the mechanism and restore its midpoint manually before arming another session. Radio transmission cannot confirm physical movement or a physical stop.

## Optional integrations

| Integration | Event observed | Limits |
| --- | --- | --- |
| Waystones | Block use and item use, separately | Detects an interaction. A teleport can still fail. |
| Farmer’s Delight | Right-click on the cutting board or cooking pot | Each block has its own switch. |
| Simple Voice Chat | Microphone mute and unmute on Fabric | No voice audio is captured. |
| GeckoLib 4 | Animation changes on a selected nearby entity | Requires a compatible controller and a private profile. Some renderers expose no usable data. |
| Experimental Paper relay | EssentialsX teleport warmup, AuraSkills level and mcMMO level | Requires the separate server plugin and enabled client switches. Server messages identify an event only. |

## Private profiles

Personal events are opt-in for adults in a private singleplayer world with LAN sharing off. They are disabled when the session ends. The Fabric mod does not include third-party mods, worlds or preset files.

1. Open **H → My cues**. If you are 18 or older, confirm for this session. Choose **Back** to leave without granting access. Choose **Learn** and perform an interaction during the next 15 seconds.
2. To select a modded living entity, right-click it before the action. Stay within six blocks for animation detection. The first controller sample establishes a baseline. Nearby sounds can be detected within two blocks and may have other sources.
3. While learning, press **K** when the current frame and **K mark** appear to record a marker in 50 ms steps within the first two seconds. Learning sends no device command. Press **H** to finish.
4. Reopen **My cues**, confirm again and select **Recent**. **C** means a click, **S** a sound and **A** an animation. Enable only the desired rows. Use the delay button to change the first marker. Turn off unrelated defaults while testing.
5. Choose **Device → Preview → Play** and repeat the action. With a compatible playback clock, the **frame** indicator follows speed changes and loops. **Timer** uses only the first marker from the observed start. Late markers and interrupted clips may be skipped.

Use the filter button to cycle through **All**, **Recent**, **Enabled**, **Animations**, **Clicks** and **Sounds**. Enter a namespace such as `example:` to narrow any list to one mod. The × beside **Learn** revokes access and stops the current preview.

To use existing rules, follow the [preset guide](../presets/README.md). To inspect a trusted mod archive locally, download the source ZIP, extract it and open `bridge/profile-studio.html` in a recent browser. The editor reads metadata without running the mod. Back up your instance’s `config` folder before installing changes.

A simple `tandem-sounds.txt` contains an ID, level, duration and optional first animation marker in milliseconds.

```text
example:bell 1 200
@example:animation.Wave 2 340 500
```

An optional `tandem-timeline.txt` line for the same animation adds a clip length followed by ordered markers. This example has a 1.4 second clip with two cues.

```text
@example:animation.Wave 1400 500 1050
```

Changing the first marker in the menu replaces the sequence with one point until reset. Level, duration and shape adjustments retain the sequence. Device latency and mechanical travel can shift the physical response. Local rules in `tandem-v2.properties` override imported defaults. Treat all local profile files as private.

## Troubleshooting

| Symptom | Next check |
| --- | --- |
| H does nothing | Verify the installation's `mods` folder. Check the game version, Fabric API, duplicate JARs and key conflicts in Controls. |
| A command from another mod is unknown | Check that the other mod loaded in this exact installation and world. Tandem adds no spawn command. |
| Preview works but the output list is empty | Match the protocol version, connect the device in the local server and retry. Stop other services using port 12345. |
| All events feel equally strong | Check the global limit. Preview the difference at 3/3 on screen before considering any hardware change. |
| A test works but an event is missing | Check the row switch, selected mode and session. Trigger just one event. Open menus, timing limits and unsupported hooks can suppress a cue. |
| The wrong device moves | Stop immediately with its physical switch. End the session and disconnect the bridge. Do not retry until you can isolate the intended device. |

[Report a reproducible issue](https://github.com/TTXSTM/Tandem-Haptics/issues/new) with versions and steps. Keep device identifiers, private profiles and personal paths out of reports.
