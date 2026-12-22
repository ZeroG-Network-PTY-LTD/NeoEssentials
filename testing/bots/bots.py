"""Keeps test bots online on the economy test server and lets you tell them what to do.

Usage:  python testing/bots/bots.py [NAME ...]       (default: TestBuyer TestSeller TestFriend)

Each bot reads orders from testing/bots/inbox/<NAME>.txt (add lines with say.py) and writes what
the server tells it to testing/bots/logs/<NAME>.log. Orders, one per line:
  /pay MrWhiteFlamesYT 10    any command, with the slash
  use X Y Z                  right-click a block (buy from a shop sign, open a crate)
  hit X Y Z                  left-click a block (sell to a shop sign)
  click SLOT [BUTTON] [MODE] click a slot in the open menu (/ah, /crate preview)
  close                      close the open menu
A bot that drops off joins again after 20 seconds. Stop with Ctrl+C.
"""
import os, sys, threading, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from client import Player

HERE = os.path.dirname(os.path.abspath(__file__))
INBOX, LOGS = os.path.join(HERE, "inbox"), os.path.join(HERE, "logs")


def log(name, text):
    line = time.strftime("%H:%M:%S ") + text
    print(name + ": " + text, flush=True)
    with open(os.path.join(LOGS, name + ".log"), "a", encoding="utf-8") as f:
        f.write(line + "\n")


def obey(p, order):
    words = order.split()
    if order.startswith("/"):
        p.command(order[1:])
    elif words[0] in ("use", "hit") and len(words) == 4:
        getattr(p, words[0])(*map(int, words[1:]))
    elif words[0] == "click" and len(words) >= 2:
        p.click(*map(int, words[1:4]))
    elif words[0] == "close":
        p.close()
    else:
        log(p.name, "did not understand: " + order)
        return
    log(p.name, "did: " + order)


def run(name):
    inbox = os.path.join(INBOX, name + ".txt")
    open(inbox, "a").close()
    done = os.path.getsize(inbox)  # orders written while it was offline are skipped
    while True:
        try:
            p = Player(name)
            p.join()
            threading.Thread(target=p.loop, daemon=True).start()
            log(name, "joined")
            seen = 0
            while p.alive:
                with open(inbox, "rb") as f:
                    f.seek(done)
                    new = f.read()
                if new.endswith(b"\n"):
                    done += len(new)
                    for order in new.decode("utf-8").splitlines():
                        if order.strip():
                            obey(p, order.strip())
                for line in p.chat[seen:]:
                    log(name, "got: " + line)
                seen = len(p.chat)
                time.sleep(0.5)
            log(name, "went offline")
        except (OSError, ConnectionError, SystemExit) as e:
            log(name, "could not stay online: " + str(e))
        time.sleep(20)


if __name__ == "__main__":
    os.makedirs(INBOX, exist_ok=True)
    os.makedirs(LOGS, exist_ok=True)
    for name in sys.argv[1:] or ["TestBuyer", "TestSeller", "TestFriend"]:
        threading.Thread(target=run, args=(name,), daemon=True).start()
        time.sleep(2)
    try:
        while True:
            time.sleep(1)
    except KeyboardInterrupt:
        pass
