// node shared/make-expected.mjs  -> shared/fixtures/expected.json (run after changing geometry.js on purpose)
import { readFileSync, writeFileSync } from "node:fs";
import { build, attach, magnet } from "../web/js/geometry.js";
const house = JSON.parse(readFileSync(new URL("./fixtures/sample-house.json", import.meta.url)));
const g = build(house);
const counts = {};
for (const b of g.boxes) counts[b.k] = (counts[b.k] || 0) + 1;
const living = house.floors[0].spaces[0];
const out = {
  counts, total: g.boxes.length, bounds: g.bounds,
  first: g.boxes.slice(0, 8),
  glass: g.boxes.filter(b => b.k === "glass"),
  bulbs: g.bulbs.map(b => ({ fixture: b.fixture, p: b.p })),
  labels: g.labels.length,
  attach_e: attach(living, "e", 3, 2.5, "room", "new", "door1"),
  attach_n_stairs: attach(living, "n", 1.2, 3, "stairs", "st", "x"),
  magnet: magnet(house.floors[0], { id: "drag", x: 8.5, y: 0.13, w: 2, d: 2 }),
};
const check = process.argv[2] === "--check";
const path = new URL("./fixtures/expected.json", import.meta.url);
if (check) {
  const want = readFileSync(path, "utf8");
  if (want.trim() !== JSON.stringify(out, null, 1).trim()) { console.error("geometry.js no longer matches expected.json"); process.exit(1); }
  console.log("geometry matches expected.json");
} else { writeFileSync(path, JSON.stringify(out, null, 1) + "\n"); console.log(counts, g.boxes.length); }
