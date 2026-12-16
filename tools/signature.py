#!/usr/bin/env python3
"""Write host/signature.bin from the STATUS_COLLECTION array in Descriptor.java.

The computer recognises a Padline phone by its HID report descriptor ending in
these bytes, so run this after changing that collection in the app.
"""
import os
import re

root = os.path.dirname(os.path.dirname(os.path.realpath(__file__)))
source = open(os.path.join(root, "src/io/github/imekinox/padline/Descriptor.java")).read()
body = source.split("STATUS_COLLECTION = {", 1)[1].split("};", 1)[0]
body = re.sub(r"//.*", "", body)
data = bytes(int(value, 16) for value in re.findall(r"0x([0-9A-Fa-f]{2})\b", body))
with open(os.path.join(root, "host/signature.bin"), "wb") as file:
    file.write(data)
print(f"host/signature.bin: {len(data)} bytes")
