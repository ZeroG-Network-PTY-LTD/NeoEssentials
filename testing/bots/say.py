"""Gives a test bot an order. Usage: python testing/bots/say.py NAME "order"   (see bots.py for orders)"""
import os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
if len(sys.argv) != 3:
    sys.exit(__doc__)
os.makedirs(os.path.join(HERE, "inbox"), exist_ok=True)
with open(os.path.join(HERE, "inbox", sys.argv[1] + ".txt"), "a", encoding="utf-8") as f:
    f.write(sys.argv[2] + "\n")
print("told", sys.argv[1] + ":", sys.argv[2])
