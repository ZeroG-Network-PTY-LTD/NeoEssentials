"""A tiny offline-mode Minecraft 1.21.1 client that joins the test server and runs commands.

Usage: python bot.py NAME [--stay SECONDS] [--repeat N] [--gap SECONDS] "command" ...
Commands are sent as the player, without the slash. It answers keep-alives and teleport
confirmations so the server keeps it online, and prints system chat lines it receives as JSON-ish text.
Only what the test needs; not a general client.
"""
import argparse
import io
import socket
import struct
import threading
import time
import uuid
import zlib
import hashlib

PROTOCOL = 767  # 1.21.1


def varint(n):
    out = b""
    n &= 0xFFFFFFFF
    while True:
        b = n & 0x7F
        n >>= 7
        if n:
            out += bytes([b | 0x80])
        else:
            return out + bytes([b])


def read_varint(stream):
    n = shift = 0
    while True:
        b = stream.read(1)
        if not b:
            raise ConnectionError("closed")
        b = b[0]
        n |= (b & 0x7F) << shift
        if not b & 0x80:
            break
        shift += 7
    if n & 0x80000000:
        n -= 1 << 32
    return n


def string(s):
    data = s.encode("utf-8")
    return varint(len(data)) + data


def offline_uuid(name):
    h = bytearray(hashlib.md5(("OfflinePlayer:" + name).encode()).digest())
    h[6] = (h[6] & 0x0F) | 0x30
    h[8] = (h[8] & 0x3F) | 0x80
    return uuid.UUID(bytes=bytes(h))


class SockReader:
    def __init__(self, sock):
        self.sock = sock

    def read(self, n):
        buf = b""
        while len(buf) < n:
            chunk = self.sock.recv(n - len(buf))
            if not chunk:
                return buf
            buf += chunk
        return buf


class Bot:
    def __init__(self, name, host="127.0.0.1", port=25667):
        self.name = name
        self.sock = socket.create_connection((host, port), timeout=60)
        self.reader = SockReader(self.sock)
        self.threshold = -1
        self.state = "login"
        self.lock = threading.Lock()
        self.alive = True
        self.chat = []

    def send(self, packet_id, payload=b""):
        data = varint(packet_id) + payload
        if self.threshold >= 0:
            if len(data) >= self.threshold:
                body = varint(len(data)) + zlib.compress(data)
            else:
                body = varint(0) + data
        else:
            body = data
        with self.lock:
            self.sock.sendall(varint(len(body)) + body)

    def receive(self):
        length = read_varint(self.reader)
        body = self.reader.read(length)
        stream = io.BytesIO(body)
        if self.threshold >= 0:
            data_length = read_varint(stream)
            rest = stream.read()
            data = zlib.decompress(rest) if data_length else rest
            stream = io.BytesIO(data)
        packet_id = read_varint(stream)
        return packet_id, stream.read()

    def join(self):
        self.send(0x00, varint(PROTOCOL) + string("127.0.0.1") + struct.pack(">H", 25667) + varint(2))
        self.send(0x00, string(self.name) + offline_uuid(self.name).bytes)
        while True:
            pid, data = self.receive()
            if self.state == "login":
                if pid == 0x03:
                    self.threshold = read_varint(io.BytesIO(data))
                elif pid == 0x02:
                    self.send(0x03)  # login acknowledged
                    self.state = "config"
                elif pid == 0x04:
                    msg_id = read_varint(io.BytesIO(data))
                    self.send(0x02, varint(msg_id) + b"\x00")
                elif pid == 0x00:
                    raise SystemExit(self.name + " refused at login: " + data.decode("utf-8", "replace"))
            elif self.state == "config":
                if pid == 0x0E:
                    # Known packs: echo back what the server offered.
                    self.send(0x07, data)
                elif pid == 0x04:
                    self.send(0x04, data)
                elif pid == 0x05:
                    self.send(0x05, data)
                elif pid == 0x03:
                    self.send(0x03)
                    self.state = "play"
                    return
                elif pid == 0x02:
                    raise SystemExit(self.name + " disconnected in configuration: " + data.decode("utf-8", "replace"))

    def loop(self):
        try:
            while self.alive:
                pid, data = self.receive()
                if pid == 0x26 and len(data) == 8:      # keep alive
                    self.send(0x18, data)
                elif pid == 0x40:                         # synchronize position: confirm teleport
                    stream = io.BytesIO(data[8 * 3 + 4 * 2 + 1:])
                    self.send(0x00, varint(read_varint(stream)))
                elif pid == 0x1D:                         # disconnect
                    print(self.name + " was disconnected: " + data.decode("utf-8", "replace"))
                    self.alive = False
                elif pid == 0x6C:                         # system chat
                    text = data.decode("utf-8", "replace")
                    self.chat.append(text)
        except (ConnectionError, OSError, zlib.error) as e:
            if self.alive:
                print(self.name + " connection ended: " + str(e))
            self.alive = False

    def command(self, text):
        self.send(0x04, string(text))

    def quit(self):
        self.alive = False
        try:
            self.sock.close()
        except OSError:
            pass


def main():
    p = argparse.ArgumentParser()
    p.add_argument("name")
    p.add_argument("commands", nargs="*")
    p.add_argument("--stay", type=float, default=3)
    p.add_argument("--repeat", type=int, default=1)
    p.add_argument("--gap", type=float, default=0.3)
    p.add_argument("--wait", type=float, default=2, help="seconds online before the first command")
    a = p.parse_args()
    bot = Bot(a.name)
    bot.join()
    threading.Thread(target=bot.loop, daemon=True).start()
    print(a.name + " joined")
    time.sleep(a.wait)
    for _ in range(a.repeat):
        for c in a.commands:
            if not bot.alive:
                break
            bot.command(c)
            time.sleep(a.gap)
    time.sleep(a.stay)
    for line in bot.chat:
        print(a.name + " got: " + line)
    bot.quit()


if __name__ == "__main__":
    main()
