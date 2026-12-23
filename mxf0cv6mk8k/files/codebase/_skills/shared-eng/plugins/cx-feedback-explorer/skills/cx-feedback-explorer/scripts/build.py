"""Splice the explorer page.
Usage: python3 build.py <classified.json> <out.html>
classified.json must contain: taxonomyVersion, themes, excludeReasons, rows,
meta: {title, topic, phrases[], negativePatterns[], artifactId}
Row schema: id, source, sourceLabel, date(YYYY-MM-DD), account, accountType, token, gmv|null,
            text, url, excluded(bool), excludeReason|null, theme|null, bucket|null,
            sentiment|null, blocker(bool), native{}
"""

import json
import os
import sys
from html import escape

here = os.path.dirname(os.path.abspath(__file__))
src, out = sys.argv[1], sys.argv[2]
data = json.load(open(src))
for k in ("taxonomyVersion", "themes", "excludeReasons", "rows", "meta"):
    assert k in data, f"classified.json missing {k}"
for r in data["rows"]:
    assert (
        r.get("date") and len(r["date"]) == 10
    ), f"row {r.get('id')} has no YYYY-MM-DD date"
    assert r["excluded"] or (
        r["theme"] in data["themes"]
    ), f"row {r.get('id')} theme not in registry"
tpl = open(os.path.join(here, "..", "templates", "explorer_template.html")).read()
cjs = open(os.path.join(here, "..", "templates", "chartjs_block.txt")).read()
# The payload is spliced into an inline <script>, so a "</script>" anywhere in a
# ticket body, account name or topic would otherwise terminate it early. `<`, `>`
# and `&` only ever occur inside JSON strings, and \uXXXX is valid in both JSON
# and JS string literals, so escaping them leaves the parsed value identical.
# U+2028/U+2029 are escaped for older JS engines that treat them as terminators.
payload = (
    json.dumps(data, ensure_ascii=False)
    .replace("<", "\\u003c")
    .replace(">", "\\u003e")
    .replace("&", "\\u0026")
    .replace("\u2028", "\\u2028")
    .replace("\u2029", "\\u2029")
)
html = (
    tpl.replace("__CHARTJS_INLINE__", cjs)
    .replace("__TITLE__", escape(data["meta"]["title"]))
    .replace("__DATA_JSON__", payload)
)
open(out, "w").write(html)
kept = sum(1 for r in data["rows"] if not r["excluded"])
print(f"built {out}: {len(html)} bytes, {len(data['rows'])} rows ({kept} kept)")
