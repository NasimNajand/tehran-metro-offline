#!/usr/bin/env python3
"""Tehran Metro data pipeline: OSM (Overpass) -> app/src/main/assets/metro.json (+ validation report + plot).

Every value comes from the Overpass responses (data-tools/raw/), data-tools/overrides.json, or the
documented estimate formula  rideSeconds = round(haversine_m / speed + dwell).  Nothing is typed in
from memory. Mismatches are REPORTED, never silently fixed.

Usage (from the repo root):
    python3 data-tools/build_metro.py              # use data-tools/raw/*.json when present, else fetch
    python3 data-tools/build_metro.py --refresh    # re-query Overpass for every line (sequential, paused)
    python3 data-tools/build_metro.py --no-validate-jvm --no-plot   # skip the Gradle/matplotlib steps
"""
from __future__ import annotations

import argparse
import collections
import http.client
import json
import math
import re
import subprocess
import sys
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TOOLS = ROOT / "data-tools"
RAW = TOOLS / "raw"
OUT = TOOLS / "out"
ASSET = ROOT / "app/src/main/assets/metro.json"
OVERPASS = "https://overpass-api.de/api/interpreter"
ENDPOINT = OVERPASS  # overridable with --endpoint
USER_AGENT = "TehranMetroOfflineDataTool/1.0 (offline journey planner data build)"
PAUSE_BETWEEN_REQUESTS_S = 15
ATTRIBUTION = "© OpenStreetMap contributors, ODbL"

LINE_RELATIONS = {"1": 19967673, "2": 2431321, "3": 5366249, "4": 443307, "5": 443301, "6": 5697303, "7": 7429356}
EXPECTED_STATIONS = {"1": 32, "2": 22, "3": 24, "4": 22, "5": 11, "6": 4, "7": 10}
STOP_ROLES = {"stop", "stop_entry_only", "stop_exit_only"}
PLATFORM_ROLES = {"platform", "platform_entry_only", "platform_exit_only"}
MAX_GAP_M = 5000
MERGE_SPREAD_WARN_M = 500
FALLBACK_COLOUR = "#808080"
PERSIAN_RE = re.compile(r"[؀-ۿ]")


# ----------------------------------------------------------------------------- Overpass
def query_for(rel_id: int) -> str:
    """One query per line: the relation, its child route relations (if a route_master), all member
    nodes/ways, and any stop_area relations those members belong to."""
    return f"""[out:json][timeout:180];
rel({rel_id})->.m;
(.m; rel(r.m);)->.routes;
node(r.routes)->.n;
way(r.routes)->.w;
rel(bn.n)["public_transport"="stop_area"]->.a1;
rel(bw.w)["public_transport"="stop_area"]->.a2;
(.routes; .a1; .a2;)->.rels;
.rels out body;
.n out body;
.w out body center;
"""


def fetch(rel_id: int) -> dict:
    data = urllib.parse.urlencode({"data": query_for(rel_id)}).encode()
    delay = 30
    for attempt in range(1, 6):
        req = urllib.request.Request(ENDPOINT, data=data, headers={"User-Agent": USER_AGENT})
        try:
            with urllib.request.urlopen(req, timeout=240) as resp:
                return json.loads(resp.read().decode("utf-8"))
        except urllib.error.HTTPError as e:
            retryable = e.code in (429, 502, 503, 504)
            print(f"  Overpass HTTP {e.code} (attempt {attempt})", file=sys.stderr)
            if not retryable or attempt == 5:
                raise
        except (urllib.error.URLError, http.client.HTTPException, OSError) as e:  # incl. RemoteDisconnected, timeouts
            print(f"  Overpass error {type(e).__name__}: {e} (attempt {attempt})", file=sys.stderr)
            if attempt == 5:
                raise
        time.sleep(delay)
        delay *= 2
    raise RuntimeError("unreachable")


def load_raw(refresh: bool, offline: bool = False) -> dict[str, dict]:
    RAW.mkdir(parents=True, exist_ok=True)
    out = {}
    first_request = True
    for line, rel_id in LINE_RELATIONS.items():
        path = RAW / f"{rel_id}.json"
        if offline and not path.exists():
            print(f"offline: no cached response for line {line} (relation {rel_id}) - line will be reported missing")
            continue
        if refresh or not path.exists():
            if not first_request:
                time.sleep(PAUSE_BETWEEN_REQUESTS_S)
            first_request = False
            print(f"Querying Overpass for line {line} (relation {rel_id}) ...")
            path.write_text(json.dumps(fetch(rel_id), ensure_ascii=False, indent=1), encoding="utf-8")
        out[line] = json.loads(path.read_text(encoding="utf-8"))
    return out


# ----------------------------------------------------------------------------- text / geo helpers
_DIGITS = {**{0x06F0 + i: ord("0") + i for i in range(10)}, **{0x0660 + i: ord("0") + i for i in range(10)}}
_CHARMAP = {"ي": "ی", "ى": "ی", "ك": "ک", "ۀ": "ه", "ة": "ه"}
_STRIP = re.compile("[‌‍‎‏ـً-ٰٟ]")


def normalise(name: str, prefixes: list[str]) -> str:
    s = unicodedata.normalize("NFKC", name)
    s = "".join(_CHARMAP.get(c, c) for c in s).translate(_DIGITS)
    s = _STRIP.sub("", s).casefold()
    s = re.sub(r"\s+", " ", s).strip()
    for p in prefixes:
        p = normalise(p, [])
        if p and s.startswith(p + " "):
            s = s[len(p) + 1:]
    return s


def haversine_m(a: tuple[float, float], b: tuple[float, float]) -> float:
    r = 6371008.8
    p1, p2 = math.radians(a[0]), math.radians(b[0])
    dp, dl = p2 - p1, math.radians(b[1] - a[1])
    h = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(math.sqrt(h))


def round_half_up(x: float) -> int:
    return int(math.floor(x + 0.5))


# ----------------------------------------------------------------------------- OSM parsing
class Osm:
    def __init__(self, response: dict):
        self.el = {(e["type"], e["id"]): e for e in response["elements"]}

    def get(self, typ: str, id_: int):
        return self.el.get((typ, id_))

    def coord(self, typ: str, id_: int):
        e = self.get(typ, id_)
        if not e:
            return None
        if typ == "node":
            return (e["lat"], e["lon"])
        c = e.get("center")
        return (c["lat"], c["lon"]) if c else None


def route_relations(osm: Osm, root_id: int):
    """(root relation, [route relations]) - descends into route_master members."""
    root = osm.get("relation", root_id)
    if root is None:
        return None, []
    if root.get("tags", {}).get("type") == "route_master":
        kids = [osm.get("relation", m["ref"]) for m in root["members"] if m["type"] == "relation"]
        return root, [k for k in kids if k and k.get("tags", {}).get("type") == "route"]
    return root, [root] if root.get("tags", {}).get("type") == "route" else []


def ordered_stops(osm: Osm, route: dict, warnings: list[str]):
    """Members in OSM order: roles stop*, else platform* (fallback)."""
    members = route.get("members", [])
    stops = [m for m in members if m.get("role", "") in STOP_ROLES]
    if not stops:
        stops = [m for m in members if m.get("role", "") in PLATFORM_ROLES]
        if stops:
            warnings.append(f"route {route['id']}: no stop members, fell back to platform members")
    return stops


def tag_name_fa(tags: dict) -> str | None:
    return tags.get("name:fa") or tags.get("name")


# ----------------------------------------------------------------------------- station building
class UnionFind:
    def __init__(self):
        self.p: dict = {}

    def find(self, x):
        self.p.setdefault(x, x)
        while self.p[x] != x:
            self.p[x] = self.p[self.p[x]]
            x = self.p[x]
        return x

    def union(self, a, b):
        self.p[self.find(a)] = self.find(b)


def build(raw: dict[str, dict], ov: dict, report: "Report"):
    prefixes = ov.get("stripNamePrefixes", [])
    # --- collect stop occurrences per route relation
    areas_of: dict[tuple, list[int]] = collections.defaultdict(list)  # member (type,id) -> stop_area ids
    occ = []   # dicts: line, route, idx, member key, coord, names, area ids
    route_seqs: dict[tuple[str, int], list[int]] = {}  # (line, route id) -> occurrence indices
    line_meta = {}
    for line, resp in raw.items():
        osm = Osm(resp)
        for e in osm.el.values():
            if e["type"] == "relation" and e.get("tags", {}).get("public_transport") == "stop_area":
                for m in e.get("members", []):
                    areas_of[(m["type"], m["ref"])].append(e["id"])
        root, routes = route_relations(osm, LINE_RELATIONS[line])
        line_meta[line] = {"root": root, "routes": routes, "osm": osm}
        if root is None:
            report.problems.append(f"line {line}: relation {LINE_RELATIONS[line]} not found in Overpass response")
            continue
        for route in routes:
            seq = []
            for m in ordered_stops(osm, route, report.notes):
                key = (m["type"], m["ref"])
                el = osm.get(*key)
                tags = (el or {}).get("tags", {})
                area_ids = sorted(set(areas_of.get(key, [])))
                area_tags = [osm.get("relation", a).get("tags", {}) for a in area_ids if osm.get("relation", a)]
                names_fa = [n for n in [tag_name_fa(tags)] + [tag_name_fa(t) for t in area_tags] if n]
                names_en = [n for n in [tags.get("name:en")] + [t.get("name:en") for t in area_tags] if n]
                occ.append({"line": line, "route": route["id"], "key": key, "coord": osm.coord(*key),
                            "fa": names_fa, "en": names_en, "areas": area_ids, "own_fa": tag_name_fa(tags)
                            or (tag_name_fa(area_tags[0]) if area_tags else None)})
                seq.append(len(occ) - 1)
            route_seqs[(line, route["id"])] = seq

    # --- union occurrences: same stop_area, or same normalised Persian name
    uf = UnionFind()
    by_area, by_name = {}, {}
    for i, o in enumerate(occ):
        uf.find(i)
        for a in o["areas"]:
            uf.union(i, by_area.setdefault(a, i))
        if o["own_fa"]:
            o["norm"] = normalise(o["own_fa"], prefixes)
            uf.union(i, by_name.setdefault(o["norm"], i))
    groups = collections.defaultdict(list)
    for i in range(len(occ)):
        groups[uf.find(i)].append(i)

    stations: dict[str, dict] = {}
    occ_station: dict[int, str] = {}
    for members in groups.values():
        areas = sorted({a for i in members for a in occ[i]["areas"]})
        norms = sorted({occ[i]["norm"] for i in members if "norm" in occ[i]})
        if areas:
            sid = f"sa{areas[0]}"
        elif norms:
            sid = "n_" + norms[0].replace(" ", "_")
        else:
            sid = f"osm_{occ[members[0]]['key'][0]}{occ[members[0]]['key'][1]}"
            report.problems.append(f"{sid}: stop without any name or stop_area (line {occ[members[0]]['line']})")
        if len(areas) > 1:
            report.notes.append(f"{sid}: merged several stop_areas {areas} (same normalised name)")
        if len(norms) > 1:
            report.notes.append(f"{sid}: merged several name spellings {norms} (same stop_area)")
        coords = [occ[i]["coord"] for i in members if occ[i]["coord"]]
        fa = collections.Counter(n for i in members for n in occ[i]["fa"])
        en = collections.Counter(n for i in members for n in occ[i]["en"])
        st = {"id": sid,
              "nameFa": fa.most_common(1)[0][0] if fa else "",
              "nameEn": en.most_common(1)[0][0] if en else "",
              "lat": round(sum(c[0] for c in coords) / len(coords), 7) if coords else None,
              "lon": round(sum(c[1] for c in coords) / len(coords), 7) if coords else None,
              "_lines": sorted({occ[i]["line"] for i in members})}
        if len(coords) > 1:
            spread = max(haversine_m(a, b) for a in coords for b in coords)
            if spread > MERGE_SPREAD_WARN_M:
                report.problems.append(f"{sid} ({st['nameFa']}): merged stops are {spread:.0f} m apart (> {MERGE_SPREAD_WARN_M} m) - same name/area on distant stops?")
        if sid in stations:
            raise SystemExit(f"internal error: duplicate station id {sid}")
        stations[sid] = st
        for i in members:
            occ_station[i] = sid

    # --- sequences per route relation, consecutive duplicates collapsed
    seqs: dict[tuple[str, int], list[str]] = {}
    for key, idxs in route_seqs.items():
        out: list[str] = []
        for i in idxs:
            s = occ_station[i]
            if out and out[-1] == s:
                report.notes.append(f"line {key[0]} route {key[1]}: consecutive duplicate stop '{s}' collapsed")
                continue
            out.append(s)
        seqs[key] = out
    return stations, seqs, line_meta


def patterns_for_line(line: str, route_rels: list[dict], seqs, report: "Report"):
    """One Route per service pattern: directions (a sequence or its reverse) collapse to one."""
    groups: dict[tuple, list[dict]] = collections.defaultdict(list)
    for r in route_rels:
        seq = seqs[(line, r["id"])]
        groups[min(tuple(seq), tuple(reversed(seq)))].append(r)
    patterns = []
    for canon, rels in groups.items():
        rep = min(rels, key=lambda r: r["id"])  # deterministic representative direction
        patterns.append({"rep": rep, "stations": list(seqs[(line, rep["id"])]), "directions": sorted(r["id"] for r in rels)})
    patterns.sort(key=lambda p: p["rep"]["id"])
    for a in patterns:
        for b in patterns:
            if a is not b and set(a["stations"]) < set(b["stations"]):
                report.notes.append(f"line {line}: pattern {a['rep']['id']} ({len(a['stations'])} stops) is a strict subset of pattern {b['rep']['id']} "
                                    f"({len(b['stations'])} stops) - real short-turn/branch, or inconsistent mapping between directions?")
    return patterns


# ----------------------------------------------------------------------------- overrides
def apply_overrides(stations, routes, ov, report):
    for item in ov.get("mergeStations", []):
        keep, drop = item["keep"], item["drop"]
        if keep not in stations or drop not in stations:
            report.problems.append(f"override mergeStations: unknown id in {item}")
            continue
        stations[keep]["_lines"] = sorted(set(stations[keep]["_lines"]) | set(stations[drop]["_lines"]))
        del stations[drop]
        for r in routes:
            r["stationIds"] = [keep if s == drop else s for s in r["stationIds"]]
        report.notes.append(f"override: merged station {drop} into {keep}")
    for sid, fix in ov.get("stationFixes", {}).items():
        if sid not in stations:
            report.problems.append(f"override stationFixes: unknown station id {sid}")
            continue
        stations[sid].update({k: v for k, v in fix.items() if k in ("nameFa", "nameEn", "lat", "lon")})
        stations[sid]["_fixed"] = True
    for sid in ov.get("removeStations", []):
        if sid not in stations:
            report.problems.append(f"override removeStations: unknown station id {sid}")
            continue
        del stations[sid]
        for r in routes:
            r["stationIds"] = [s for s in r["stationIds"] if s != sid]
        report.notes.append(f"override: removed station {sid}")
    for add in ov.get("addStations", []):
        st = {k: add[k] for k in ("id", "nameFa", "nameEn", "lat", "lon")}
        st["_lines"] = [add["lineId"]]
        st["_fixed"] = True
        stations[st["id"]] = st
        after = add.get("insertAfterStationId")
        hit = False
        for r in routes:
            if r["lineId"] != add["lineId"]:
                continue
            if after is None:
                r["stationIds"].insert(0, st["id"]); hit = True
            elif after in r["stationIds"]:
                r["stationIds"].insert(r["stationIds"].index(after) + 1, st["id"]); hit = True
        if not hit:
            report.problems.append(f"override addStations: {st['id']} not inserted anywhere (line/insertAfter not found)")
    for r in routes:  # re-collapse after edits
        out = []
        for s in r["stationIds"]:
            if not out or out[-1] != s:
                out.append(s)
        r["stationIds"] = out
    for st in stations.values():  # lines per station after edits
        st["_lines"] = sorted({r["lineId"] for r in routes if st["id"] in r["stationIds"]})


# ----------------------------------------------------------------------------- report
class Report:
    def __init__(self):
        self.problems: list[str] = []  # things the owner must look at
        self.notes: list[str] = []     # structural facts / non-fatal normalisations


def validate_data(stations, routes, report):
    for s in stations.values():
        if not s["nameFa"]:
            report.problems.append(f"{s['id']}: missing name:fa (and name)")
        elif not PERSIAN_RE.search(s["nameFa"]):
            report.problems.append(f"{s['id']}: nameFa '{s['nameFa']}' has no Persian-script letters (fallback to name?)")
        if not s["nameEn"]:
            report.notes.append(f"{s['id']} ({s['nameFa']}): no name:en in OSM (left empty)")
        if s["lat"] is None or s["lon"] is None:
            report.problems.append(f"{s['id']} ({s['nameFa']}): missing coordinates")
    for r in routes:
        for a, b in zip(r["stationIds"], r["stationIds"][1:]):
            sa, sb = stations[a], stations[b]
            if None in (sa["lat"], sb["lat"]):
                continue
            d = haversine_m((sa["lat"], sa["lon"]), (sb["lat"], sb["lon"]))
            if d > MAX_GAP_M:
                report.problems.append(f"route {r['id']} (line {r['lineId']}): {a} -> {b} are {d / 1000:.1f} km apart (> {MAX_GAP_M / 1000:.0f} km)")


def jvm_validate(report) -> str:
    gradlew = ROOT / "gradlew"
    try:
        p = subprocess.run([str(gradlew), "-q", ":data-tools:validator:run", f"--args={ASSET}"],
                           cwd=ROOT, capture_output=True, text=True, timeout=900)
    except (OSError, subprocess.TimeoutExpired) as e:
        report.problems.append(f"MetroNetwork validation could not run: {e}")
        return f"NOT RUN ({e})"
    msg = (p.stdout.strip().splitlines() or [p.stderr.strip()[-400:]])[-1]
    if p.returncode != 0:
        report.problems.append(f"MetroNetwork validation FAILED: {msg}")
        return f"FAILED: {msg}"
    return msg


def print_report(lines_info, stations, routes, report, jvm_result):
    out = []
    w = out.append
    w("")
    w("=" * 100)
    w("VALIDATION TABLE (stations per line = distinct stations over all patterns)")
    w("-" * 100)
    w(f"{'Line':<5}{'OSM relation':<14}{'type':<14}{'routes':>7}{'patterns':>9}{'stations':>9}{'expected':>9}  status")
    for line, info in lines_info.items():
        exp = EXPECTED_STATIONS[line]
        status = "OK" if info["stations"] == exp else f"MISMATCH ({info['stations'] - exp:+d})"
        w(f"{line:<5}{LINE_RELATIONS[line]:<14}{info['type']:<14}{info['routes']:>7}{info['patterns']:>9}{info['stations']:>9}{exp:>9}  {status}")
    w("-" * 100)
    for line, info in lines_info.items():
        w(f"line {line}: OSM name={info['name']!r} ref={info['ref']!r} colour={info['colour']!r}")
        for p in info["pattern_desc"]:
            w(f"    pattern {p}")
    w("")
    transfer_st = [s for s in stations.values() if len(s["_lines"]) > 1]
    w(f"TOTAL: {len(stations)} stations, {len(routes)} routes, {len(transfer_st)} interchange stations")
    w(f"MetroNetwork (JVM) validation: {jvm_result}")
    w("")
    w(f"PROBLEMS TO CHECK ({len(report.problems)}):")
    w("\n".join(f"  ! {p}" for p in report.problems) or "  (none)")
    w("")
    w(f"NOTES ({len(report.notes)}):")
    w("\n".join(f"  - {n}" for n in report.notes) or "  (none)")
    text = "\n".join(out)
    print(text)
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "report.txt").write_text(text + "\n", encoding="utf-8")


# ----------------------------------------------------------------------------- plot
def plot(stations, routes, colours):
    try:
        import matplotlib
        matplotlib.use("Agg")
        import matplotlib.pyplot as plt
    except ImportError:
        print("matplotlib not installed - skipping plot (see CLAUDE.md for the venv setup)")
        return
    palette = ["#e6194b", "#3cb44b", "#4363d8", "#f58231", "#911eb4", "#008080", "#9a6324"]
    fig, ax = plt.subplots(figsize=(12, 12), dpi=130)
    for n, line in enumerate(sorted(colours)):
        c = palette[n % len(palette)]
        for r in (r for r in routes if r["lineId"] == line):
            pts = [(stations[s]["lon"], stations[s]["lat"]) for s in r["stationIds"] if stations[s]["lat"] is not None]
            ax.plot(*zip(*pts), "-", color=c, lw=1, alpha=0.5)
        pts = [(s["lon"], s["lat"]) for s in stations.values() if line in s["_lines"] and s["lat"] is not None]
        if pts:
            ax.scatter(*zip(*pts), s=28, color=c, label=f"Line {line} ({len(pts)})", zorder=3)
    tr = [(s["lon"], s["lat"]) for s in stations.values() if len(s["_lines"]) > 1 and s["lat"] is not None]
    if tr:
        ax.scatter(*zip(*tr), s=90, facecolors="none", edgecolors="black", linewidths=1.2, label="interchange", zorder=4)
    ax.set_aspect(1 / math.cos(math.radians(35.7)))
    ax.set_xlabel("lon"); ax.set_ylabel("lat"); ax.grid(alpha=0.25); ax.legend(loc="best")
    ax.set_title("Tehran Metro stations from OSM (plot colours are arbitrary, not line colours)\n" + ATTRIBUTION, fontsize=10)
    OUT.mkdir(parents=True, exist_ok=True)
    fig.savefig(OUT / "stations.png")
    print(f"wrote {OUT / 'stations.png'}")


# ----------------------------------------------------------------------------- main
def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--refresh", action="store_true", help="re-query Overpass even if raw files exist")
    ap.add_argument("--endpoint", default=OVERPASS, help="Overpass interpreter URL (default: overpass-api.de)")
    ap.add_argument("--offline", action="store_true", help="never query Overpass; use data-tools/raw only, report missing lines")
    ap.add_argument("--no-validate-jvm", action="store_true")
    ap.add_argument("--no-plot", action="store_true")
    args = ap.parse_args()
    global ENDPOINT
    ENDPOINT = args.endpoint

    ov = json.loads((TOOLS / "overrides.json").read_text(encoding="utf-8"))
    d = {"headwaySeconds": 360, "walkSeconds": 180, "speedMetersPerSecond": 11, "dwellSeconds": 30, **ov.get("defaults", {})}
    report = Report()
    raw = load_raw(args.refresh, args.offline)
    stations, seqs, meta = build(raw, ov, report)

    routes, lines_info = [], {}
    for line in LINE_RELATIONS:
        m = meta.get(line)
        if m is None:
            report.problems.append(f"line {line}: NO DATA (relation {LINE_RELATIONS[line]} not fetched)")
            lines_info[line] = {"type": "-", "name": None, "ref": None, "colour": None, "routes": 0, "patterns": 0, "pattern_desc": []}
            continue
        root, rels = m["root"], m["routes"]
        tags = (root or {}).get("tags", {})
        colour = tags.get("colour") or next((r["tags"]["colour"] for r in rels if r.get("tags", {}).get("colour")), None)
        colour = ov.get("lineColours", {}).get(line) or colour
        if not colour:
            colour = FALLBACK_COLOUR
            report.problems.append(f"line {line}: no colour in OSM or overrides, used placeholder {FALLBACK_COLOUR}")
        pats = patterns_for_line(line, rels, seqs, report) if rels else []
        if root is not None and not rels:
            report.problems.append(f"line {line}: relation has no route members (type={tags.get('type')!r})")
        for p in pats:
            routes.append({"id": f"{line}-{p['rep']['id']}", "lineId": line, "colour": colour, "stationIds": p["stations"],
                           "osmRelationId": p["rep"]["id"], "osmDirectionsMerged": p["directions"]})
        lines_info[line] = {"type": tags.get("type", "?"), "name": tags.get("name"), "ref": tags.get("ref"), "colour": colour,
                            "routes": len(rels), "patterns": len(pats), "pattern_desc": [
                                f"{p['rep']['id']}: {len(p['stations'])} stops, directions merged: {p['directions']}" for p in pats]}

    apply_overrides(stations, routes, ov, report)

    # times, after overrides so that edited/added/removed stations are respected
    hw_by_line = ov.get("headwaySecondsByLine", {})
    for r in routes:
        r["headwaySeconds"] = int(hw_by_line.get(r["lineId"], d["headwaySeconds"]))
        r["headwayEstimated"] = r["lineId"] not in hw_by_line
        ride = []
        for a, b in zip(r["stationIds"], r["stationIds"][1:]):
            sa, sb = stations[a], stations[b]
            dist = haversine_m((sa["lat"], sa["lon"]), (sb["lat"], sb["lon"])) if None not in (sa["lat"], sb["lat"]) else 0.0
            ride.append(round_half_up(dist / d["speedMetersPerSecond"] + d["dwellSeconds"]))
        r["rideSeconds"] = ride
        r["estimated"] = True
    for line, info in lines_info.items():
        info["stations"] = len({s for r in routes if r["lineId"] == line for s in r["stationIds"]})

    # transfers: every pair of lines serving a station; plus branch changes between patterns of one line
    walk_ov = {(t["stationId"], *sorted((t["fromLineId"], t["toLineId"]))): t["walkSeconds"] for t in ov.get("walkSecondsByTransfer", [])}
    transfers = []
    for s in stations.values():
        lines = s["_lines"]
        pats_per_line = collections.Counter(r["lineId"] for r in routes if s["id"] in r["stationIds"])
        pairs = [(a, b) for i, a in enumerate(lines) for b in lines[i + 1:]]
        pairs += [(l, l) for l in lines if pats_per_line[l] > 1]
        for a, b in pairs:
            key = (s["id"], *sorted((a, b)))
            transfers.append({"stationId": s["id"], "fromLineId": a, "toLineId": b,
                              "walkSeconds": int(walk_ov.get(key, d["walkSeconds"])), "estimated": key not in walk_ov})
    for key in walk_ov:
        if not any((t["stationId"], *sorted((t["fromLineId"], t["toLineId"]))) == key for t in transfers):
            report.problems.append(f"override walkSecondsByTransfer {key} matches no transfer")
    n_branch = sum(1 for t in transfers if t["fromLineId"] == t["toLineId"])
    if n_branch:
        report.notes.append(f"{n_branch} same-line transfers (branch changes) emitted at stations served by several patterns of one line")

    validate_data(stations, routes, report)

    doc = {
        "schemaVersion": 1,
        "attribution": ATTRIBUTION,
        "source": {"overpass": OVERPASS, "lineRelations": LINE_RELATIONS,
                   "estimateFormula": f"rideSeconds = round(haversine_m / {d['speedMetersPerSecond']} m/s + {d['dwellSeconds']} s dwell)"},
        "stations": [{"id": s["id"], "nameFa": s["nameFa"], "nameEn": s["nameEn"], "lat": s["lat"], "lon": s["lon"]} for s in stations.values()],
        "routes": routes,
        "transfers": transfers,
    }
    ASSET.parent.mkdir(parents=True, exist_ok=True)
    ASSET.write_text(json.dumps(doc, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print(f"wrote {ASSET}")

    jvm = "SKIPPED" if args.no_validate_jvm else jvm_validate(report)
    print_report(lines_info, stations, routes, report, jvm)
    if not args.no_plot:
        plot(stations, routes, {l: None for l in lines_info if lines_info[l]['patterns']})
    return 2 if jvm.startswith("FAILED") else 0


if __name__ == "__main__":
    sys.exit(main())
