<div align="center">
  <img src="docs/icon.png" width="104" alt="Tandem Haptics logo">
  <h1>Tandem Haptics</h1>
  <p>Give damage, XP and advancements their own feel in Minecraft Java Edition.</p>
  <p><strong>Fabric 1.21.4</strong> &nbsp;·&nbsp; Java 21 &nbsp;·&nbsp; Client-side &nbsp;·&nbsp; MIT</p>
  <p><a href="https://github.com/TTXSTM/Tandem-Haptics/releases/download/v0.4.1/tandem-haptics-0.4.1.jar"><strong>Download the Fabric mod</strong></a> &nbsp; / &nbsp; <a href="docs/guide.md">Player guide</a> &nbsp; / &nbsp; <a href="bridge/README.md">Love Spouse bridge</a> &nbsp; / &nbsp; <a href="START-RU.md">Русский</a></p>
</div>

Tandem turns events you choose into short pulses. Make XP a light tap, an advancement a longer rise and damage a sharp hit. An animated waveform lets you compare the three before you connect anything. **Hardware output is off at startup.**

![Tandem running in Minecraft Java 1.21.4 with damage selected and the initial three events enabled](docs/screenshots/01-game.png)

[In-game screenshots](docs/screenshots/README.md) · [Animated menu demo with a system font](docs/preview.gif) · [Release notes](CHANGELOG.md)

## Try it in a minute

1. Set up [Fabric](https://fabricmc.net/use/installer/) for **Minecraft Java 1.21.4** with Loader **0.16.10+** and Java 21.
2. Put [Fabric API for 1.21.4](https://modrinth.com/mod/fabric-api/versions?g=1.21.4) **0.119.2+** and [tandem-haptics-0.4.1.jar](https://github.com/TTXSTM/Tandem-Haptics/releases/download/v0.4.1/tandem-haptics-0.4.1.jar) in the same instance’s `mods` folder. Remove older copies of Tandem first.
3. Enter a world, press **H** and leave **Device → Preview** selected. Click **Game → Damage → Preview**. Try changing the time or shape.
4. Click **Play**, then press **K** once in the world. Watch the waveform. Press **H** to stop. Press **H** again to reopen settings.

No server plugin, Python installation or device is needed for this test. If the menu is missing, check the selected launcher installation and the **Miscellaneous** key bindings.

## Pick a connection

| Goal | What to use |
| --- | --- |
| See how a cue will behave | **Preview** in the game. It sends no device commands. |
| Use an output exposed by [Intiface Central](https://intiface.com/central/) | [Connect one output](docs/guide.md#connect-a-device). Choose v4 or v3 to match your local server. |
| Try a simulated Love Spouse connection | [Download the bridge](https://github.com/TTXSTM/Tandem-Haptics/releases/download/v0.4.0/Tandem-Love-Spouse-Bridge-0.4.0.zip) and [run the simulator](bridge/README.md#run-the-simulator). |
| Use the dedicated Love Spouse transmitter | Read the [hardware requirements and broadcast warning](bridge/README.md). Live mode needs a dedicated Linux host and a supported USB adapter. Vibration only. |

> [!WARNING]
> Use only equipment you control, with the informed consent of every adult affected. Intimate devices are for adults only. The optional radio bridge can reach multiple nearby receivers and cannot confirm delivery. Keep a physical stop available. **H** ends the game session.

## Make cues distinct

- **Start with three events.** Only damage, XP gain and new advancements start enabled. Add individual cues for mining, fishing, flight and other actions as you play.
- **Blend overlapping pulses.** A stronger local vibration can take over without a gap. A weaker one can extend the pulse without lowering its peak. Your limit still applies.
- **Tailor the output.** Choose a level, duration and shape for each cue. Rotation and linear movement require additional confirmation and compatible hardware.
- **Choose integrations individually.** Optional hooks cover Waystones, Farmer’s Delight and Simple Voice Chat. [See exactly what each event detects](docs/guide.md#optional-integrations).
- **Build a local profile.** In private singleplayer, open **My cues** and confirm your age for this session. Learn sounds, interactions and compatible animations across mods. Search by mod ID or choose an event type. [Profile guide](docs/guide.md#private-profiles) · [Preset data](presets/README.md)

## Release status

[0.4.1](https://github.com/TTXSTM/Tandem-Haptics/releases/tag/v0.4.1) is a public **alpha**. The Fabric client has loaded in Minecraft 1.21.4. Software tests cover menu controls, timing and simulated devices. Physical response, latency and individual third-party integrations still need testing on each setup.

This repository also includes experimental sources for [Forge 1.12.2](legacy/GUIDE.md), NeoForge 1.21.1 and a Paper relay. They are separate build targets. The Fabric download is for the client only.

[Build and tests](BUILD.md) · [Release notes](CHANGELOG.md) · [Report a problem](https://github.com/TTXSTM/Tandem-Haptics/issues/new) · [MIT license](LICENSE)

When reporting a problem, include your game version, loader, Tandem version and steps that reproduce it in Preview. Remove account names, device identifiers, paths and private profiles from logs before sharing.

### Credits

Maintained by TTXSTM. Generative AI was used extensively for code, documentation and tests, and to create the logo. Tandem does not use a generative AI service at runtime. Independent project, unaffiliated with Mojang, Microsoft, the named mods or device manufacturers.
