# Love Spouse bridge for Tandem Haptics

Send a short Minecraft cue to a compatible Love Spouse receiver through a dedicated Linux Bluetooth adapter. The bridge exposes one **vibration** output. A built-in simulator lets you verify the entire game-to-bridge connection without a Bluetooth adapter.

[Choose a setup](#choose-a-setup) · [Run the simulator](#run-the-simulator) · [Install the Linux worker](#install-the-linux-worker) · [Connect two computers](#connect-two-computers) · [Start a live session](#start-a-live-session) · [Troubleshooting](#troubleshooting)

> [!WARNING]
> **Adults only for intimate devices.** Live mode sends unaddressed Bluetooth Low Energy broadcasts. One command can reach **every compatible receiver nearby**, including a stop command. There is no pairing, receiver selection, delivery confirmation or reliable way to discover who is in range. Only use your own equipment in an isolated setting with the informed consent of every affected adult. Keep a physical power switch within reach. If you cannot meet these conditions, stay in simulation.

## Choose a setup

| What you want to test | What to run |
| --- | --- |
| The in-game controls or animation | Choose **H → Device → Preview → Play**. No Python or hardware required. |
| A device already supported by Intiface Central | Connect it in Intiface Central and choose the matching **Intiface v4** or **v3** mode in Tandem. Skip this bridge. |
| The Love Spouse connection without hardware | Run the [simulator](#run-the-simulator) on the gaming computer. |
| Love Spouse with the supported adapter on a Linux gaming computer | Run the worker and bridge locally. Skip the SSH step. |
| Love Spouse with the supported adapter on a separate Linux computer | Run the worker and bridge on Linux. Forward the game port over [SSH](#connect-two-computers). No Python installation is needed on the gaming computer for modern Tandem clients. |

The controls below apply to the Fabric and NeoForge clients. The **Intiface v4** button also works with the direct bridge. It selects a protocol. You do not need to run Intiface Central alongside the bridge. Only one program can listen on the same address and port.

**Hardware scope.** The Linux worker looks for exactly one TP-Link UB5A USB adapter with USB ID `2357:0604`. This identifies the transmitter. It says nothing about receiver compatibility. The bridge does not add rotation or linear travel. For those features use a device that exposes the relevant output in Intiface Central.

## Run the simulator

Download the whole source archive and extract it, or clone the repository. Open a terminal in the `bridge` directory containing `bridge.py`, `protocol.py`, `radio.py` and `requirements.txt`. Use Python **3.11 or later** with `venv`. The dependency file pins `websockets` to 15.0.1.

Close other servers or tunnels using port 12345. If you already have a live session, stop it and verify the hardware is off before starting a simulator.

### Windows PowerShell

```powershell
py -3 --version
py -3 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe bridge.py direct
```

### Linux or macOS

```bash
python3 --version
python3 -m venv .venv
.venv/bin/python -m pip install -r requirements.txt
.venv/bin/python bridge.py direct
```

Wait for **both** lines in the terminal.

```text
SIMULATION / Bluetooth off
Ready ws://127.0.0.1:12345
```

Without `--live` the bridge never opens the radio socket. The simulator and the live bridge both advertise **Love Spouse**. Check the terminal banner each time.

### Check the signal in Minecraft

1. Enter a world with Tandem installed. Press **H**, open **Device** and select **Intiface v4**.
2. Click **Select motor** until the Love Spouse vibration output is selected. Leave **Global limit** at **1/3**.
3. Click **Enable**. With the game focused and no menu open, press **K** once.
4. Look for the following lines in the simulator terminal. The test requests a short pulse at level one followed by a stop.

```text
SIM M1
SIM M0
```

5. Press **H** to end the session. The direct bridge exits when its client disconnects. Run the same command again before the next connection.

A level-one test checks the path from the game to Python. It does not measure receiver compatibility, physical intensity or timing. Pressing **Test motor** or **K** against a live connection can start real movement.

## Install the Linux worker

Skip this section for simulation. You will need a Linux machine with systemd, BlueZ, Python 3.11+, `/usr/bin/python3`, and `/usr/bin/btmgmt` with extended advertising support. The adapter must be powered, dedicated to this worker and free of other advertising sessions. Other installed Bluetooth controllers are ignored unless they have the same USB ID.

Run the Linux simulator setup above on this machine first. If you are using a separate gaming computer, [test the tunnel](#connect-two-computers) in simulation before enabling hardware. End the simulator and return to the `bridge` directory.

### 1. Check the installation and adapter

```bash
/usr/bin/python3 --version
.venv/bin/python -m unittest -v test_bridge
sudo /usr/bin/python3 -I radio.py check
```

The unit tests use a mock radio. The last command checks the adapter without transmitting. A successful check prints a line such as `UB5A hci0, 10 packets, no transmission`. The controller number can vary. This check cannot establish that the receiver will respond.

### 2. Install the local socket and service

Review [radio.py](radio.py), [the socket unit](lovespouse-radio.socket) and [the service unit](lovespouse-radio.service) first. These commands assume a **fresh** installation. If `/opt/lovespouse`, the group or either unit already exists, review that installation before making changes.

Use a trusted, non-root Linux account for the game bridge. Run the block as that account, with `sudo` only where shown. Group membership grants access to the shared radio. The worker runs with Bluetooth management capabilities. The game and `bridge.py` do not need those capabilities.

```bash
sudo groupadd --system tandem-radio
sudo usermod -aG tandem-radio "$USER"
sudo install -d -m 0755 /opt/lovespouse
sudo install -m 0644 radio.py /opt/lovespouse/radio.py
sudo install -m 0644 lovespouse-radio.service lovespouse-radio.socket /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now lovespouse-radio.socket
```

Sign out and back in, or reconnect over SSH. Open the source `bridge` directory again. Confirm `id -nG` includes `tandem-radio` and the socket reports `active`.

```bash
id -nG
systemctl is-active lovespouse-radio.socket
sudo /usr/bin/python3 -I /opt/lovespouse/radio.py check
```

The service starts on demand through [systemd socket activation](https://man7.org/linux/man-pages/man5/systemd.socket.5.html). The local socket is `/run/lovespouse-radio.sock`, owned by `root:tandem-radio` with mode `0660`. Do not make it world-writable. The adapter does not need to stay active when you are only testing the simulator.

## Connect two computers

**Skip this section if Minecraft and Python run on the same machine.** You need an existing SSH connection to the trusted Linux host. Replace `user@your-linux-host` with your own SSH destination. Verify the host identity before connecting.

1. On Linux, run `.venv/bin/python bridge.py direct` from the source `bridge` directory. Leave the simulation terminal open.
2. On the gaming computer, open a separate terminal and run this [local SSH forward](https://man.openbsd.org/ssh.1#L).

```text
ssh -N -o ExitOnForwardFailure=yes -L 127.0.0.1:12345:127.0.0.1:12345 user@your-linux-host
```

3. Leave the SSH terminal open. It can remain silent while forwarding. On the gaming computer, follow [Check the signal in Minecraft](#check-the-signal-in-minecraft). The `SIM` lines appear on **Linux**.
4. End the test with **H**. Keep the tunnel open if you plan to start another bridge session. When finished, stop the bridge first, then press **Ctrl+C** in the SSH terminal.

The game connects to `127.0.0.1:12345` on the gaming computer. SSH forwards that connection to `127.0.0.1:12345` on Linux. Avoid running a second simulator on the gaming computer. Never expose the bridge on a LAN or the public internet.

## Start a live session

> [!IMPORTANT]
> Have the physical power switch ready. Keep a second terminal open on the Linux host for the stop command below. Verify that nobody else in range can be affected. Use the lowest limit for the first check.

1. Check that the simulator has exited, the adapter check succeeded and the hardware is clear of obstructions. If using two computers, keep the SSH tunnel open.
2. From the source `bridge` directory on Linux, run the following command as the trusted account.

```bash
.venv/bin/python bridge.py direct --live
```

3. Read the broadcast warning. Type `LIVE` only when ready to arm this session. Any other input cancels. Wait for `Ready ws://127.0.0.1:12345`.
4. In the game choose **H → Device → Intiface v4 → Select motor**. Select **Love Spouse**, leave the limit at **1/3**, then click **Enable**. All enabled cues can now trigger the selected output. For an isolated test, disable other cues first and press **K** once.
5. Confirm the device stops. Press **H** to end the session and verify the device is off. Starting another live session requires running the command and confirming again.

### Stop immediately

**If the device keeps running, turn it off physically.** A radio transmission is never proof of a physical stop.

- In an active game session press **H**. In the settings screen close it with **Esc**. In the bridge terminal press **Ctrl+C**.
- From the second Linux terminal, a member of `tandem-radio` can request an independent stop and disconnect the bridge owner. This command transmits a stop broadcast even if no session is active.

```bash
/usr/bin/python3 -I /opt/lovespouse/radio.py halt
```

If you want to disable automatic activation later, first end all sessions and verify that the device is powered off. Then run the following on Linux.

```bash
sudo systemctl disable --now lovespouse-radio.socket
sudo systemctl stop lovespouse-radio.service
```

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| `Address already in use` or SSH cannot bind port 12345 | Stop the competing Intiface server, simulator or SSH forward on the machine reporting the error. Keep one connection path. |
| **Offline · retry** or **No outputs · retry** | Look for `Ready` on the bridge host. Check the tunnel if applicable, then select **Intiface v4** and retry. A previous client disconnect may have ended the bridge. |
| The name **Love Spouse** appears but nothing moves | A simulator also advertises this name. `SIM M1` means simulation. If live, stop and check the receiver model and power before trying again. Increasing the limit cannot fix a missing connection. |
| `Expected one UB5A` | Check for exactly one USB adapter with ID `2357:0604`. Disconnect a duplicate before testing. |
| `UB5A busy` or `UB5A is not powered` | End the previous session, allow its stop advertisement to expire, and check that the dedicated adapter is powered. Run `radio.py check` again. |
| `Permission denied` or no radio socket | Confirm group membership in a fresh login and inspect `systemctl status lovespouse-radio.socket`. Keep socket permissions restricted. |
| A live session closes or the worker refuses commands | End the session. Inspect `journalctl -u lovespouse-radio.service -n 40 --no-pager` locally. Check for an adapter change, another owner or unsupported advertising commands. |
| Fast cues blend or skip | Tandem limits output and merges overlapping vibration cues. The bridge keeps the latest pending value and waits 360 ms after a full stop. |
| The console closes after returning to Preview | Direct mode serves one client session. Restart the bridge before reconnecting. |

## Technical notes

- **Connection ownership.** Direct mode binds only to loopback. It rejects WebSocket requests carrying an Origin header, but has no client authentication. The first accepted client controls the session. Only use trusted accounts, applications and mods on both machines.
- **Output.** The game uses the v4 vibration subset. Device 0, feature 0 has values 0–3 by default. Zero requests stop. The advertised command gap is 100 ms. The optional `--patterns` flag exposes nine preset indices. These indices are not a calibrated intensity scale. Leave it off for standard gameplay.
- **Timeouts.** The Linux worker requests a stop on owner loss, after 1.25 seconds without fresh output, or after four seconds of continuous output. A heartbeat alone does not extend motion. After the continuous limit, the worker requires a zero command before resuming. These software limits cannot guarantee delivery over a one-way radio.
- **Advanced emulator.** `bridge.py intiface` is a separate client for an Intiface WebSocket Device Manager at `ws://127.0.0.1:54817`. It emulates a Lovense-compatible output with a synthetic battery value. The included configuration targets Intiface Engine 1.4.8. Standard direct mode does not use this emulator.
- **Forge 1.12.2.** Legacy uses the separate `legacy_player.py` observer on the gaming computer. Run it with the path to the instance's `config` directory for a local preview. The observer requires its own `--live` switch to connect to a v4 endpoint, including a simulated direct bridge. See the [Legacy guide](../legacy/GUIDE.md).

Protocol references include the [Buttplug device feature specification](https://buttplug.io/docs/spec/device_information/), [output commands](https://buttplug.io/docs/spec/output/) and [Love Spouse protocol discussion](https://github.com/buttplugio/docs.buttplug.io/issues/2). The worker accepts fixed modes only. The standalone ZIP contains the bridge and its offline tests.

MIT · TTXSTM. This independent project is unaffiliated with the named hardware vendors and software projects.
