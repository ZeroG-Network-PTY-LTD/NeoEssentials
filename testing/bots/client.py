"""Offline test player that can run commands, click menu slots, and right/left click blocks (1.21.1)."""
import io, struct, threading, time, zlib
from bot import Bot, read_varint, varint

OPEN_SCREEN, SET_CONTENT, SYSTEM_CHAT = 0x33, 0x13, 0x6C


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
                if pid == 0x26 and len(data) == 8:
                    self.send(0x18, data)
                elif pid == 0x40:
                    stream = io.BytesIO(data[8 * 3 + 4 * 2 + 1:])
                    self.send(0x00, varint(read_varint(stream)))
                elif pid == OPEN_SCREEN:
                    self.container = read_varint(io.BytesIO(data))
                    self.screens += 1
                elif pid == SET_CONTENT:
                    s = io.BytesIO(data)
                    cid = s.read(1)[0]
                    if cid == self.container:
                        self.state_id = read_varint(s)
                elif pid == SYSTEM_CHAT:
                    self.chat.append("".join(ch for ch in data.decode("utf-8", "replace") if ch.isprintable()))
                elif pid == 0x1D:
                    print(self.name, "was disconnected:", data.decode("utf-8", "replace"))
                    self.alive = False
        except (ConnectionError, OSError, zlib.error) as e:
            if self.alive:
                print(self.name, "connection ended:", e)
            self.alive = False

    def click(self, slot, button=0, mode=0):
        payload = bytes([self.container & 0xFF]) + varint(self.state_id) + struct.pack(">hb", slot, button) + varint(mode)
        payload += varint(0) + varint(0)
        self.send(0x0E, payload)

    def close(self):
        self.send(0x0F, varint(self.container or 0))

    def use(self, x, y, z, face=1):
        """Right click on a block (Use Item On)."""
        self.seq += 1
        self.send(0x38, varint(0) + position(x, y, z) + varint(face) + struct.pack(">fff", 0.5, 0.5, 0.5) + b"\x00" + varint(self.seq))

    def hit(self, x, y, z, face=1):
        """Left click on a block (start digging), then cancel, as a quick tap does."""
        self.seq += 1
        self.send(0x24, varint(0) + position(x, y, z) + bytes([face]) + varint(self.seq))
        self.seq += 1
        self.send(0x24, varint(1) + position(x, y, z) + bytes([face]) + varint(self.seq))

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
