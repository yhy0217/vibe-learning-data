#!/usr/bin/python3

import datetime
import os

BASE_PATH = "carts/src/main/resources/db/migration"
ts = int(datetime.datetime.utcnow().strftime("%Y%m%d%H%M"))
max_inc = 5
while max_inc > 0:
    fn = os.path.join(BASE_PATH, f"v{ts}__carts.sqm")
    if not os.path.exists(fn):
        break

    ts += 1
    max_inc -= 1
    if not max_inc:
        raise Exception("Failed to find an unused migration filename")

print(f"Creating empty file {fn}")
with open(fn, "w") as fp:
    pass
