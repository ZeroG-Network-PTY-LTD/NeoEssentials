"""Offline test player that can run commands, click menu slots, and right/left click blocks (26.1.x)."""
import io, struct, threading, time, zlib
from bot import Bot, read_varint, varint

OPEN_SCREEN, SET_CONTENT, SYSTEM_CHAT = 0x3B, 0x12, 0x79


def position(x, y, z):
    return struct.pack(">Q", ((x & 0x3FFFFFF) << 38) | ((z & 0x3FFFFFF) << 12) | (y & 0xFFF))


class Player(Bot):
    def __init__(self, name):
        super().__init__(name)
        self.container = None
        self.state_id = 0
        self.screens = 0
        self.seq = 0

    def loop(self):
        try:
            while self.alive:
                pid, data = self.receive()
                if self.common(pid, data):
                    continue
                if pid == OPEN_SCREEN:
                    self.container = read_varint(io.BytesIO(data))
                    self.screens += 1
                elif pid == SET_CONTENT:
                    s = io.BytesIO(data)
                    cid = read_varint(s)
                    if cid == self.container:
                        self.state_id = read_varint(s)
                elif pid == SYSTEM_CHAT:
                    self.chat.append("".join(ch for ch in data.decode("utf-8", "replace") if ch.isprintable()))
        except (ConnectionError, OSError, zlib.error) as e:
            if self.alive:
                print(self.name, "connection ended:", e)
            self.alive = False

    def click(self, slot, button=0, mode=0):
        payload = varint(self.container) + varint(self.state_id) + struct.pack(">hb", slot, button) + varint(mode)
        payload += varint(0) + b"\x00"  # no changed slots, no carried item
        self.send(0x12, payload)

    def close(self):
        self.send(0x13, varint(self.container or 0))

    def use(self, x, y, z, face=1):
        """Right click on a block (Use Item On)."""
        self.seq += 1
        self.send(0x42, varint(0) + position(x, y, z) + varint(face) + struct.pack(">fff", 0.5, 0.5, 0.5) + b"\x00\x00" + varint(self.seq))

    def hit(self, x, y, z, face=1):
        """Left click on a block (start digging), then cancel, as a quick tap does."""
        self.seq += 1
        self.send(0x29, varint(0) + position(x, y, z) + bytes([face]) + varint(self.seq))
        self.seq += 1
        self.send(0x29, varint(1) + position(x, y, z) + bytes([face]) + varint(self.seq))

    def said(self, text):
        return [c for c in self.chat if text in c]


def online(name):
    p = Player(name)
    p.join()
    threading.Thread(target=p.loop, daemon=True).start()
    return p


def wait_screen(p, before, timeout=5):
    end = time.time() + timeout
    while p.screens == before and time.time() < end:
        time.sleep(0.05)
    time.sleep(0.3)
    return p.screens > before
