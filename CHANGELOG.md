# Tandem Haptics releases

## 0.4.1 · My cues

- Open **My cues** to confirm your age before viewing personal profiles. Use **Back** to return to the game settings without enabling them.
- Replaced the dedicated mod filter with a Sounds filter. Filter by sounds, clicks or animations across supported mods. Search by mod ID to narrow the results.
- Close personal cues to stop their preview and clear the last event from the header. Opening the world to LAN also revokes access.
- Existing profiles and individual event settings remain compatible.

Replace the previous Tandem JAR. Requires Minecraft Java 1.21.4, Java 21, Fabric Loader 0.16.10+ and Fabric API 0.119.2+ for 1.21.4. No server plugin is required.

## 0.4.0 · First public alpha

- Added separate settings for game events, optional mod integrations and local profiles. Only damage, XP gain and advancements start selected.
- Added a hardware-free waveform preview, independent level and duration controls, and a global limit.
- Added blended vibration. A stronger overlapping event can take over immediately without an intermediate stop.
- Added local Intiface v4 and v3 support for one selected output, with confirmation for rotation and timed linear travel.
- Added private singleplayer learning, a local profile editor and playback markers for compatible controllers.
- Packaged an optional Love Spouse bridge with a simulator, English console messages and a correction to stop-marker cleanup after worker recovery.

The downloadable game client targets Fabric 1.21.4 with Java 21 and Fabric API. Other loader targets are experimental source builds. See [validation notes](BUILD.md) for what was tested.
