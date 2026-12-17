#!/usr/bin/env python3
"""One local game session. Bluetooth is disabled unless --live is explicit."""
import argparse
import asyncio
import json
import signal
import socket
import time
from websockets.asyncio.client import connect
from websockets.asyncio.server import serve
from websockets.exceptions import ConnectionClosed, WebSocketException
from protocol import Buttplug, GAP_MS, HANDSHAKE, lovense
from radio import SOCKET

HOST = "127.0.0.1"
GAME_PORT = 12345
INTIFACE_WS_URL = "ws://127.0.0.1:54817"
OPTIONS = dict(max_size=32768, max_queue=8, ping_interval=5, ping_timeout=4,
               close_timeout=1, compression=None, open_timeout=5)


class Link:
    """Single radio owner. Dry runs never open the radio socket."""
    def __init__(self, dry):
        self.dry = dry
        self.sock = None
        self.lock = asyncio.Lock()
        self.pending = None
        self.wake = asyncio.Event()
        self.next_tx = 0.0
        self.moving = False
        self.limited = False

    async def open(self):
        if not self.dry:
            self.sock = socket.socket(socket.AF_UNIX, socket.SOCK_SEQPACKET)
            self.sock.setblocking(False)
            await asyncio.wait_for(asyncio.get_running_loop().sock_connect(self.sock, SOCKET), 3)
            await self.exchange(b"OPEN")

    async def exchange(self, msg):
        if self.dry:
            if msg.startswith(b"M"):
                print("SIM", msg.decode(), flush=True)
            return
        loop = asyncio.get_running_loop()
        await asyncio.wait_for(loop.sock_sendall(self.sock, msg), 3)
        reply = await asyncio.wait_for(loop.sock_recv(self.sock, 32), 4)
        if reply == b"LIMIT":
            if not self.limited:
                print("Continuous output limit reached. Send zero before resuming.", flush=True)
            self.limited = True
        elif reply != b"OK":
            raise ConnectionError("Bridge stopped or adapter busy. Close other sessions.")

    async def output(self, mode):
        if mode:
            if not self.limited:
                self.pending = mode
                self.wake.set()
            return
        self.pending = None
        self.wake.clear()
        async with self.lock:
            if self.moving or self.limited:
                await self.exchange(b"M0")
            self.limited = False
            self.moving = False
            self.next_tx = time.monotonic() + .36

    async def pump(self):
        """Keep only the latest setpoint. STOP cancels it and bypasses rate limits."""
        while True:
            try:
                await asyncio.wait_for(self.wake.wait(), .7)
            except asyncio.TimeoutError:
                async with self.lock:
                    await self.exchange(b"PING")
                continue
            await asyncio.sleep(max(0, self.next_tx - time.monotonic()))
            async with self.lock:
                self.wake.clear()
                mode, self.pending = self.pending, None
                if mode is not None and not self.limited:
                    self.moving = True
                    await self.exchange(f"M{mode}".encode("ascii"))
                    self.next_tx = time.monotonic() + GAP_MS / 1000

    def close(self):
        if self.sock is not None:
            self.sock.close()  # Local worker stops on EOF, including abnormal exit.


async def direct(link, patterns, port=GAME_PORT):
    busy = False
    finished = asyncio.Event()

    async def session(ws):
        nonlocal busy
        if busy:
            await ws.close(1013, "Already in use")
            return
        busy = True
        try:
            print("Game connected.", flush=True)
            bp = Buttplug(link.output, patterns)
            async for frame in ws:
                await ws.send(await bp.frame(frame))
        except ConnectionClosed:
            pass
        finally:
            try:
                await link.output(0)
            finally:
                finished.set()
                print("Game disconnected.", flush=True)

    async with serve(session, HOST, port, origins=[None], **OPTIONS) as server:
        print(f"Ready ws://{HOST}:{server.sockets[0].getsockname()[1]}", flush=True)
        await finished.wait()


async def intiface(link):
    delay = 1
    while True:
        try:
            # A reverse SSH forward connects this loopback address to the game PC.
            async with connect(INTIFACE_WS_URL, proxy=None, **OPTIONS) as ws:
                await ws.send(json.dumps(HANDSHAKE))
                print("Connected to Intiface. Start device discovery.", flush=True)
                delay = 1
                async for frame in ws:
                    await ws.send(await lovense(frame, link.output))
        except (OSError, WebSocketException, asyncio.TimeoutError, ValueError):
            pass
        finally:
            await link.output(0)
        if not link.dry:
            print("Connection ended. Start a new live session manually.", flush=True)
            return
        print(f"Waiting for Intiface Central. Retrying in {delay} s.", flush=True)
        await asyncio.sleep(delay)
        delay = min(10, delay * 2)


async def run(args):
    end = asyncio.Event()
    loop = asyncio.get_running_loop()
    if hasattr(signal, "SIGHUP"):
        for sig in (signal.SIGINT, signal.SIGTERM, signal.SIGHUP):
            loop.add_signal_handler(sig, end.set)
    link = Link(not args.live)
    try:
        await link.open()
        print("SIMULATION / Bluetooth off" if not args.live else
              "LIVE / Hardware output enabled. Press Ctrl+C to end the session.", flush=True)
        tasks = [asyncio.create_task(link.pump()), asyncio.create_task(end.wait()),
                 asyncio.create_task(direct(link, args.patterns, args.port) if args.mode == "direct"
                                     else intiface(link))]
        try:
            done, _ = await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
            for task in done:
                task.result()
        finally:
            for task in tasks:
                task.cancel()
            await asyncio.gather(*tasks, return_exceptions=True)
    finally:
        link.close()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=["direct", "intiface"])
    parser.add_argument("--live", action="store_true", help="Enable the real Linux radio for this session")
    parser.add_argument("--port", type=int, default=GAME_PORT, choices=[0, GAME_PORT], help="0 reserves an ephemeral simulation port")
    parser.add_argument("--patterns", action="store_true")
    args = parser.parse_args()
    if args.live and args.port == 0:
        parser.error("ephemeral ports are simulation-only")
    if args.live and input("Broadcast can reach every compatible device nearby. Only in isolation with consent. Type LIVE to arm: ") != "LIVE":
        raise SystemExit("Cancelled")
    if args.patterns and args.mode != "direct":
        parser.error("--patterns requires direct mode")
    try:
        asyncio.run(run(args))
    except KeyboardInterrupt:
        pass
    except (OSError, asyncio.TimeoutError) as exc:
        raise SystemExit(f"Session ended. {exc}")
