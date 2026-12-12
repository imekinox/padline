#!/usr/bin/env python3
"""Write host/descriptor.bin from the DESCRIPTOR array in MainActivity.java.

The computer recognises a Padline phone by these bytes, so run this after
changing the descriptor in the app.
"""
import os
import re

root = os.path.dirname(os.path.dirname(os.path.realpath(__file__)))
source = open(os.path.join(root, "src/io/github/imekinox/padline/MainActivity.java")).read()
body = source.split("DESCRIPTOR = {", 1)[1].split("};", 1)[0]
body = re.sub(r"//.*", "", body)
data = bytes(int(value, 16) for value in re.findall(r"0x([0-9A-Fa-f]{2})\b", body))
with open(os.path.join(root, "host/descriptor.bin"), "wb") as file:
    file.write(data)
print(f"host/descriptor.bin: {len(data)} bytes")
