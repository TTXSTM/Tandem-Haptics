"""Dedicated USB BLE worker. Only fixed presets can cross the local socket."""
import argparse
import os
from pathlib import Path
import selectors
import signal
import socket
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parent
SOCKET = "/run/lovespouse-radio.sock"
LIVE = Path("/run/lovespouse/live")
IDLE_LIMIT = 1.25
BURST_LIMIT = 4.0
REFRESH = 2.3
STOP_EXPIRY = 2.5
ADV_ID = "1"
USB = ("2357", "0604")
# iOS service UUID commands verified against the two published protocol tables.
TAILS = "6e9c3d 6f152c 6c8e1e 6d070f 6ab87b 6b316a 68aa58 692349 66d4b1 675da0".split()


def packets():
    return [(bytes.fromhex("02011a1b03f9084923aecbc1d1" + tail)
             + bytes(range(11, 26))).hex() for tail in TAILS]


def adapter():
    found = []
    for dev in Path("/sys/class/bluetooth").glob("hci[0-9]*"):
        for usb in dev.resolve().parents:
            if (usb / "idVendor").is_file() and (usb / "idProduct").is_file():
                if tuple((usb / key).read_text().strip() for key in ("idVendor", "idProduct")) == USB:
                    found.append(dev.name[3:])
                break
    if len(found) != 1 or not found[0].isdigit():
        raise RuntimeError("Expected one UB5A")
    return found[0]


class Radio:
    def __init__(self):
        self.data = packets()
        self.index = adapter()
        self.mode = 0
        self.last = self.start = self.last_tx = 0.0
        self.stopped = 0.0
        self.blocked = False
        self.own = False

    def mgmt(self, *args):
        if adapter() != self.index:
            raise RuntimeError("Bluetooth adapter changed")
        result = subprocess.run(
            ["/usr/bin/btmgmt", "--index", self.index, *args],
            # btmgmt polls stdin. systemd's /dev/null cannot be registered in epoll.
            input="", stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
            env={"LC_ALL": "C", "PATH": "/usr/bin:/bin"}, timeout=2, check=True)
        return result.stdout

    def free(self):
        return "Instances list with 0 items" in self.mgmt("advinfo")

    def ready(self):
        if not self.own and not self.free():
            raise RuntimeError("UB5A busy")
        if "current settings: powered" not in self.mgmt("info"):
            raise RuntimeError("UB5A is not powered")

    def emit(self, mode):
        if self.own:
            try:
                self.mgmt("rm-adv", ADV_ID)
            except (subprocess.SubprocessError, OSError):
                # Timeout of the previous instance may have already removed it.
                if not self.free():
                    raise
            self.own = False
        elif not self.free():
            raise RuntimeError("UB5A busy")
        if mode:
            LIVE.touch()
        self.own = True
        # 160 units of 0.625 ms. No secondary PHY, managed flags or extra AD fields.
        out = self.mgmt("add-ext-adv-params", "-r", "160", "-x", "160", "-t",
                        "4" if mode else "2", ADV_ID)
        if "Instance added" not in out:
            raise RuntimeError("UB5A rejected the advertising parameters")
        out = self.mgmt("add-ext-adv-data", "-d", self.data[mode], ADV_ID)
        if "Instance added" not in out:
            raise RuntimeError("UB5A rejected the packet")
        self.last_tx = time.monotonic()

    def stop(self, force=False):
        if self.mode or (LIVE.exists() and not self.stopped) or force:
            for attempt in range(3):
                try:
                    self.emit(0)
                    self.mode = 0
                    self.stopped = time.monotonic()
                    return
                except (OSError, RuntimeError, subprocess.SubprocessError):
                    if attempt == 2:
                        raise
                    time.sleep(.12)

    def set(self, mode):
        if not mode:
            self.stop()
            self.blocked = False
            return
        if self.blocked:
            raise RuntimeError("Send zero before restarting")
        if mode != self.mode:
            if not self.mode:
                # Give a previous stop an opportunity to reach the receiver.
                time.sleep(max(0, self.stopped + .35 - time.monotonic()))
                self.start = time.monotonic()
            self.emit(mode)
            self.mode = mode
        self.last = time.monotonic()

    def tick(self):
        now = time.monotonic()
        if self.mode:
            if now - self.start >= BURST_LIMIT:
                self.blocked = True
                self.stop()
            elif now - self.last >= IDLE_LIMIT:
                self.stop()
            elif now - self.last_tx >= REFRESH:
                self.emit(self.mode)
        elif self.stopped and now - self.stopped >= STOP_EXPIRY:
            if not self.free():
                raise RuntimeError("Timed advertisement did not expire")
            LIVE.unlink(missing_ok=True)
            self.stopped = 0.0
            self.own = False


def serve(listener):
    sel = selectors.DefaultSelector()
    sel.register(listener, selectors.EVENT_READ)
    radio = Radio()
    active = True
    owner = None

    def terminate(*_):
        nonlocal active
        active = False

    def drop(sock):
        nonlocal owner
        if sock is owner:
            owner = None
            radio.stop()
            radio.blocked = False
        sel.unregister(sock)
        sock.close()

    for sig in (signal.SIGTERM, signal.SIGINT):
        signal.signal(sig, terminate)
    try:
        if LIVE.exists():
            radio.own = True
            radio.stop()
        while active:
            radio.tick()
            for key, _ in sel.select(.05):
                sock = key.fileobj
                if sock is listener:
                    client, _ = listener.accept()
                    client.settimeout(.2)
                    sel.register(client, selectors.EVENT_READ)
                    continue
                if sock.fileno() < 0:
                    continue
                try:
                    msg = sock.recv(32)
                except OSError:
                    msg = b""
                if not msg:
                    drop(sock)
                    continue
                reply = b"INVALID"
                if msg == b"HALT":
                    if owner is not None and owner is not sock:
                        drop(owner)
                    if radio.mode or not radio.stopped or time.monotonic() - radio.stopped > .3:
                        radio.stop(force=True)
                    reply = b"OK"
                elif msg == b"OPEN" and owner is None:
                    radio.ready()
                    owner = sock
                    reply = b"OK"
                elif msg == b"OPEN":
                    reply = b"BUSY"
                elif sock is owner and msg == b"PING":
                    reply = b"OK"
                elif sock is owner and len(msg) == 2 and msg[:1] == b"M" and msg[1:] in b"0123456789":
                    if radio.blocked and msg != b"M0":
                        reply = b"LIMIT"
                    else:
                        radio.set(int(msg[1:]))
                        reply = b"OK"
                try:
                    sock.sendall(reply)
                except OSError:
                    drop(sock)
                else:
                    if sock is not owner or msg == b"HALT" or reply == b"INVALID":
                        drop(sock)
    finally:
        radio.stop()
        sel.close()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=["serve", "recover", "check", "halt"])
    args = parser.parse_args()
    if args.action == "check":
        radio = Radio()
        radio.ready()
        print(f"UB5A hci{radio.index}, {len(radio.data)} packets, no transmission")
    elif args.action == "recover":
        if LIVE.exists():
            radio = Radio()
            radio.own = True
            radio.stop()
            time.sleep(STOP_EXPIRY)
            radio.tick()
    elif args.action == "halt":
        with socket.socket(socket.AF_UNIX, socket.SOCK_SEQPACKET) as sock:
            sock.settimeout(6)
            sock.connect(SOCKET)
            sock.sendall(b"HALT")
            if sock.recv(32) != b"OK":
                sys.exit("STOP failed")
        print("STOP sent, active bridge disconnected.")
    else:
        if os.environ.get("LISTEN_PID") != str(os.getpid()) or os.environ.get("LISTEN_FDS") != "1":
            sys.exit("Requires the systemd socket")
        with socket.socket(fileno=3) as listener:
            serve(listener)


if __name__ == "__main__":
    main()
