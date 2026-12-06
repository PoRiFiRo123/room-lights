// House geometry: turns house.json into boxes, bulbs and labels for a 3D view.
// The SAME algorithm lives in Kotlin (androidApp/.../logic/Geometry.kt) and Swift (apple/App/Geometry.swift).
// shared/fixtures/sample-house.json + expected.json keep the three in step: change all three together.
//
// World: x = plan x (east), z = plan y (south), y = up. Metres.

export const T = 0.12;          // wall thickness
export const SLAB = 0.1;        // floor slab thickness
export const RAIL_H = 1.0;      // balcony railing height
export const BULB_OFF = 0.1;    // bulb distance from its wall face
const EPS = 0.05;

/** Elevation (top of slab) of each floor, by id: floors stack in level order. */
export function elevations(house) {
  const out = {};
  let e = 0;
  const floors = [...house.floors].sort((a, b) => a.level - b.level);
  for (const f of floors) { out[f.id] = e; e += f.height + SLAB; }
  return out;
}

/** A wall's line: which axis it runs along, the fixed coordinate of the room's edge, and its span. */
export function wallLine(s, wall) {
  switch (wall) {
    case "n": return { axis: "x", edge: s.y, from: s.x, to: s.x + s.w, inward: 1 };
    case "s": return { axis: "x", edge: s.y + s.d, from: s.x, to: s.x + s.w, inward: -1 };
    case "w": return { axis: "z", edge: s.x, from: s.y, to: s.y + s.d, inward: 1 };
    default:  return { axis: "z", edge: s.x + s.w, from: s.y, to: s.y + s.d, inward: -1 }; // "e"
  }
}

export function cutsFor(floor, s, wall) {
  // Openings in this wall, plus openings in any other room's wall on the same line (a shared wall).
  const me = wallLine(s, wall);
  const cuts = [];
  for (const o of floor.spaces) {
    for (const op of o.openings || []) {
      const l = wallLine(o, op.wall);
      if (l.axis !== me.axis || Math.abs(l.edge - me.edge) > EPS) continue;
      const a = Math.max(l.from + op.at, me.from), b = Math.min(l.from + op.at + op.width, me.to);
      if (b - a > 0.01) cuts.push({ a, b, kind: op.kind, height: op.height, sill: op.sill || 0 });
    }
  }
  cuts.sort((p, q) => p.a - q.a || p.b - q.b);
  return cuts;
}

function box(out, k, f, s, x0, x1, y0, y1, z0, z1) {
  if (x1 - x0 < 0.001 || y1 - y0 < 0.001 || z1 - z0 < 0.001) return;
  out.push({ k, f, s, c: [r3((x0 + x1) / 2), r3((y0 + y1) / 2), r3((z0 + z1) / 2)], z: [r3(x1 - x0), r3(y1 - y0), r3(z1 - z0)] });
}
const r3 = v => Math.round(v * 1000) / 1000;

/** Box along a wall line between positions a..b (along the axis) and heights y0..y1. */
function wallBox(out, k, f, s, line, a, b, y0, y1, thick) {
  const c = line.edge + line.inward * thick / 2;
  if (line.axis === "x") box(out, k, f, s.id, a, b, y0, y1, c - thick / 2, c + thick / 2);
  else box(out, k, f, s.id, c - thick / 2, c + thick / 2, y0, y1, a, b);
}

export function build(house) {
  const elev = elevations(house);
  const boxes = [], labels = [], bulbs = [];
  for (const floor of house.floors) {
    const e = elev[floor.id], H = floor.height;
    for (const s of floor.spaces) {
      // floor slab
      box(boxes, "slab", floor.id, s.id, s.x, s.x + s.w, e - SLAB, e, s.y, s.y + s.d);
      labels.push({ text: s.name, f: floor.id, s: s.id, p: [r3(s.x + s.w / 2), r3(e + 0.05), r3(s.y + s.d / 2)] });
      if (s.kind === "stairs") { stairs(boxes, floor, s, e, H); continue; }
      const rail = s.kind === "balcony";
      const wallH = rail ? RAIL_H : H, thick = rail ? 0.06 : T, kind = rail ? "rail" : "wall";
      for (const wall of ["n", "e", "s", "w"]) {
        const line = wallLine(s, wall);
        let pos = line.from;
        for (const cut of cutsFor(floor, s, wall)) {
          if (cut.a > pos) wallBox(boxes, kind, floor.id, s, line, pos, cut.a, e, e + wallH, thick);
          const a = Math.max(cut.a, pos), b = cut.b;
          if (b > a) {
            if (cut.kind === "window") {
              const top = Math.min(wallH, cut.sill + cut.height);
              wallBox(boxes, kind, floor.id, s, line, a, b, e, e + Math.min(cut.sill, wallH), thick);
              wallBox(boxes, "glass", floor.id, s, line, a, b, e + cut.sill, e + top, 0.03);
              wallBox(boxes, kind, floor.id, s, line, a, b, e + top, e + wallH, thick);
            } else if (!rail) {
              wallBox(boxes, kind, floor.id, s, line, a, b, e + Math.min(cut.height, wallH), e + wallH, thick);
            }
          }
          pos = Math.max(pos, cut.b);
        }
        if (line.to > pos) wallBox(boxes, kind, floor.id, s, line, pos, line.to, e, e + wallH, thick);
      }
    }
  }
  const spaces = {};
  for (const f of house.floors) for (const s of f.spaces) spaces[s.id] = { f, s };
  for (const x of house.fixtures || []) {
    const hit = spaces[x.space];
    if (!hit) continue;
    bulbs.push({ fixture: x.id, bulb: x.bulb || null, f: hit.f.id, s: x.space, wall: x.wall,
                 p: fixturePoint(hit.s, x, elev[hit.f.id], hit.f.height) });
  }
  return { boxes, labels, bulbs, bounds: bounds(boxes) };
}

export function fixturePoint(s, x, e, H) {
  const inset = T + BULB_OFF;
  if (x.wall === "c") {
    const at = x.at ?? s.w / 2, at2 = x.at2 ?? s.d / 2;
    return [r3(s.x + at), r3(e + H - 0.18), r3(s.y + at2)];
  }
  const line = wallLine(s, x.wall), y = r3(e + x.h);
  const c = r3(line.edge + line.inward * inset), along = r3(line.from + x.at);
  return line.axis === "x" ? [along, y, c] : [c, y, along];
}

function stairs(boxes, floor, s, e, H) {
  const n = Math.max(4, Math.round(H / 0.18)), rise = (H + SLAB) / n;
  const along = (s.dir === "n" || s.dir === "s") ? s.d : s.w;
  const run = along / n;
  for (let i = 0; i < n; i++) {
    const top = e + (i + 1) * rise;
    // steps climb toward s.dir
    let x0 = s.x, x1 = s.x + s.w, z0 = s.y, z1 = s.y + s.d;
    if (s.dir === "n") { z1 = s.y + s.d - i * run; z0 = z1 - run; }
    else if (s.dir === "s") { z0 = s.y + i * run; z1 = z0 + run; }
    else if (s.dir === "w") { x1 = s.x + s.w - i * run; x0 = x1 - run; }
    else { x0 = s.x + i * run; x1 = x0 + run; }
    box(boxes, "step", floor.id, s.id, x0, x1, top - Math.min(rise * 1.6, top - e), top, z0, z1);
  }
}

function bounds(boxes) {
  if (!boxes.length) return { min: [0, 0, 0], max: [4, 3, 4] };
  const min = [Infinity, Infinity, Infinity], max = [-Infinity, -Infinity, -Infinity];
  for (const b of boxes) for (let i = 0; i < 3; i++) {
    min[i] = Math.min(min[i], b.c[i] - b.z[i] / 2); max[i] = Math.max(max[i], b.c[i] + b.z[i] / 2);
  }
  return { min: min.map(r3), max: max.map(r3) };
}

// ---------- editing helpers (also mirrored in Kotlin and Swift) ----------

export const snap = (v, step = 0.05) => Math.round(v / step) * step;

/** A new space attached to `wall` of `s`, centred on it, with a doorway through the shared wall. */
export function attach(s, wall, w, d, kind, id, openId) {
  let x, y;
  if (wall === "n") { x = s.x + (s.w - w) / 2; y = s.y - d; }
  else if (wall === "s") { x = s.x + (s.w - w) / 2; y = s.y + s.d; }
  else if (wall === "w") { x = s.x - w; y = s.y + (s.d - d) / 2; }
  else { x = s.x + s.w; y = s.y + (s.d - d) / 2; }
  const opposite = { n: "s", s: "n", e: "w", w: "e" }[wall];
  const len = (opposite === "n" || opposite === "s") ? w : d;
  const shared = Math.min(len, (wall === "n" || wall === "s") ? s.w : s.d);
  const width = Math.min(kind === "balcony" ? 1.0 : 0.9, Math.max(0.3, shared - 0.2));
  const space = { id, name: niceName(kind), kind, x: r3(snap(x)), y: r3(snap(y)), w, d, openings: [] };
  if (kind === "stairs") space.dir = wall;
  else space.openings.push({ id: openId, wall: opposite, kind: kind === "hall" ? "arch" : "door",
                             at: r3(snap((len - width) / 2)), width, height: 2.1, sill: 0 });
  return space;
}

export function niceName(kind) {
  return { room: "Room", hall: "Hall", kitchen: "Kitchen", bath: "Bathroom", stairs: "Stairs", balcony: "Balcony" }[kind] || "Room";
}

/** Spaces on a floor that overlap `s` by more than a sliver (shown as a warning while editing). */
export function overlaps(floor, s) {
  return floor.spaces.filter(o => o.id !== s.id &&
    Math.min(o.x + o.w, s.x + s.w) - Math.max(o.x, s.x) > 0.1 &&
    Math.min(o.y + o.d, s.y + s.d) - Math.max(o.y, s.y) > 0.1);
}

/** Snap a dragged space to nearby edges of other spaces on the floor (within `reach` metres). */
export function magnet(floor, s, reach = 0.25) {
  let { x, y } = s;
  let bestX = reach, bestY = reach, dx = 0, dy = 0;
  for (const o of floor.spaces) {
    if (o.id === s.id) continue;
    for (const [mine, theirs] of [[x, o.x], [x, o.x + o.w], [x + s.w, o.x], [x + s.w, o.x + o.w]]) {
      const g = Math.abs(theirs - mine); if (g < bestX) { bestX = g; dx = theirs - mine; }
    }
    for (const [mine, theirs] of [[y, o.y], [y, o.y + o.d], [y + s.d, o.y], [y + s.d, o.y + o.d]]) {
      const g = Math.abs(theirs - mine); if (g < bestY) { bestY = g; dy = theirs - mine; }
    }
  }
  return { x: r3(snap(x + dx)), y: r3(snap(y + dy)) };
}
