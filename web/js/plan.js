// The Build tab's top-down plan: drag rooms (they snap to each other), resize from the handles,
// tap a yellow + on a wall to attach a room, stairs or balcony there. Pinch or scroll to zoom, drag empty space to pan.
import { T, wallLine, cutsFor, fixturePoint, magnet, snap, elevations } from "./geometry.js";
import { colourOf, css, esc, clamp } from "./ui.js";

// room colours, walls and text come from CSS (--k-room, --plan-wall, …) so the plan follows light and dark
const KINDS = new Set(["room", "hall", "kitchen", "bath", "stairs", "balcony"]);

export class PlanEditor {
  constructor(host, { onSelect, onChange, onAttach } = {}) {
    this.host = host; this.onSelect = onSelect; this.onChange = onChange; this.onAttach = onAttach;
    this.view = { s: 46, tx: 0, ty: 0 };
    this.sel = null; this.bulbs = {};
    this.svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
    host.appendChild(this.svg);
    this.pointers = new Map();
    this.bind();
    new ResizeObserver(() => this.render()).observe(host);
  }

  setHouse(house, floorId, refit = false) {
    this.house = house; this.floorId = floorId;
    if (refit || !this.fitted) { this.fit(); this.fitted = true; }
    this.render();
  }
  setBulbs(bulbs) { this.bulbs = Object.fromEntries(bulbs.map(b => [b.id, b])); this.render(); }
  get floor() { return this.house?.floors.find(f => f.id === this.floorId); }
  select(id) { this.sel = id; if (id) this.focus(id); this.render(); }

  /** Slide (and if needed shrink) the view so a room and its + buttons sit above the inspector sheet. */
  focus(id) {
    const sp = this.floor?.spaces.find(q => q.id === id); if (!sp) return;
    const w = this.host.clientWidth, h = this.host.clientHeight;
    // phones: the inspector covers the lower half; desktop: it docks on the right and the plan shrinks instead
    const top = 76, bottom = matchMedia("(min-width: 1000px)").matches ? h - 100 : h * 0.5;
    const room = 2 * 40;                         // + buttons outside the walls
    const fitS = Math.min((w - room - 20) / sp.w, (bottom - top - room) / sp.d);
    if (this.view.s > fitS) this.view.s = clamp(fitS, 12, 180);
    const s = this.view.s, x0 = this.X(sp.x) - 40, x1 = this.X(sp.x + sp.w) + 40, y0 = this.Y(sp.y) - 40, y1 = this.Y(sp.y + sp.d) + 40;
    if (x0 < 10 || x1 > w - 10) this.view.tx += w / 2 - (x0 + x1) / 2;
    if (y0 < top || y1 > bottom) this.view.ty += (top + bottom) / 2 - (y0 + y1) / 2;
    void s;
  }

  fit() {
    const f = this.floor, w = this.host.clientWidth || 390, h = this.host.clientHeight || 700;
    if (!f || !f.spaces.length) { this.view = { s: 46, tx: w / 2, ty: h * 0.42 }; return; }
    let x0 = Infinity, y0 = Infinity, x1 = -Infinity, y1 = -Infinity;
    for (const s of f.spaces) { x0 = Math.min(x0, s.x); y0 = Math.min(y0, s.y); x1 = Math.max(x1, s.x + s.w); y1 = Math.max(y1, s.y + s.d); }
    // leave room for the top bar, the tools and the tab bar, and for the yellow + buttons around a room
    const top = 80, bottom = 170;
    const s = clamp(Math.min((w - 60) / (x1 - x0 + 1.4), (h - top - bottom) / (y1 - y0 + 1.4)), 14, 140);
    this.view = { s, tx: w / 2 - ((x0 + x1) / 2) * s, ty: top + (h - top - bottom) / 2 - ((y0 + y1) / 2) * s };
  }

  X(x) { return x * this.view.s + this.view.tx; }
  Y(y) { return y * this.view.s + this.view.ty; }
  toPlan(px, py) { return [(px - this.view.tx) / this.view.s, (py - this.view.ty) / this.view.s]; }

  render() {
    const f = this.floor; if (!f) return;
    const w = this.host.clientWidth, h = this.host.clientHeight, s = this.view.s;
    this.svg.setAttribute("viewBox", `0 0 ${w} ${h}`);
    const out = [];
    // grid: 0.5 m minor, 1 m major
    const [gx0, gy0] = this.toPlan(0, 0), [gx1, gy1] = this.toPlan(w, h);
    const step = s < 22 ? 2 : s < 40 ? 1 : 0.5;
    for (let x = Math.floor(gx0 / step) * step; x <= gx1; x += step) out.push(`<line class="${Math.abs(x % 1) < 1e-6 ? "grid-major" : "grid-minor"}" x1="${this.X(x)}" y1="0" x2="${this.X(x)}" y2="${h}"/>`);
    for (let y = Math.floor(gy0 / step) * step; y <= gy1; y += step) out.push(`<line class="${Math.abs(y % 1) < 1e-6 ? "grid-major" : "grid-minor"}" x1="0" y1="${this.Y(y)}" x2="${w}" y2="${this.Y(y)}"/>`);
    // the floor below, faintly, to line things up across floors
    const floors = [...this.house.floors].sort((a, b) => a.level - b.level), i = floors.findIndex(x => x.id === f.id);
    if (i > 0) for (const sp of floors[i - 1].spaces)
      out.push(`<rect x="${this.X(sp.x)}" y="${this.Y(sp.y)}" width="${sp.w * s}" height="${sp.d * s}" class="below"/>`);

    for (const sp of f.spaces) out.push(this.space(f, sp));
    // bulbs
    const elev = elevations(this.house);
    for (const x of this.house.fixtures) {
      if (x.floor !== f.id) continue;
      const sp = f.spaces.find(q => q.id === x.space); if (!sp) continue;
      const p = fixturePoint(sp, x, elev[f.id], f.height);
      const b = this.bulbs[x.bulb], on = b && b.state.state === "ON", c = on ? css(colourOf(b.state)) : "#636366";
      const r = clamp(s * 0.14, 5, 10);
      if (on) out.push(`<circle cx="${this.X(p[0])}" cy="${this.Y(p[2])}" r="${r * 2.6}" fill="${c}" opacity=".22"/>`);
      out.push(`<circle class="bulbdot" data-fixture="${x.id}" cx="${this.X(p[0])}" cy="${this.Y(p[2])}" r="${r}" fill="${c}"/>`);
    }
    // selection tools
    const sel = f.spaces.find(q => q.id === this.sel);
    if (sel) out.push(this.tools(sel));
    this.svg.innerHTML = out.join("");
  }

  space(f, sp) {
    const s = this.view.s, x = this.X(sp.x), y = this.Y(sp.y), w = sp.w * s, d = sp.d * s;
    const o = [`<g class="space ${sp.id === this.sel ? "sel" : ""}" data-space="${sp.id}">`];
    o.push(`<rect class="floorfill k-${KINDS.has(sp.kind) ? sp.kind : "room"}" x="${x}" y="${y}" width="${w}" height="${d}" rx="3"/>`);
    if (sp.kind === "stairs") {
      const n = 10, horiz = sp.dir === "e" || sp.dir === "w";
      for (let i = 1; i < n; i++) {
        if (horiz) out(o, `<line x1="${x + (w * i) / n}" y1="${y}" x2="${x + (w * i) / n}" y2="${y + d}" class="stair-line"/>`);
        else out(o, `<line x1="${x}" y1="${y + (d * i) / n}" x2="${x + w}" y2="${y + (d * i) / n}" class="stair-line"/>`);
      }
      const cx = x + w / 2, cy = y + d / 2, L = Math.min(w, d) * 0.32 + (horiz ? w : d) * 0.18;
      const v = { n: [0, -1], s: [0, 1], e: [1, 0], w: [-1, 0] }[sp.dir || "n"];
      o.push(`<path d="M${cx - v[0] * L} ${cy - v[1] * L} L${cx + v[0] * L} ${cy + v[1] * L}" class="accent-line" stroke-width="2.5" stroke-linecap="round"/>`);
      o.push(`<circle cx="${cx + v[0] * L}" cy="${cy + v[1] * L}" r="4" class="accent-dot"/>`);
      o.push(`<rect x="${x}" y="${y}" width="${w}" height="${d}" class="stair-edge"/>`);
    } else {
      const rail = sp.kind === "balcony";
      for (const wall of ["n", "e", "s", "w"]) {
        const line = wallLine(sp, wall), c = line.edge + line.inward * T / 2;
        let pos = line.from;
        const seg = (a, b, cls, sw) => {
          if (b - a < 0.005) return;
          o.push(line.axis === "x"
            ? `<line class="${cls}" x1="${this.X(a)}" y1="${this.Y(c)}" x2="${this.X(b)}" y2="${this.Y(c)}" stroke-width="${sw}"/>`
            : `<line class="${cls}" x1="${this.X(c)}" y1="${this.Y(a)}" x2="${this.X(c)}" y2="${this.Y(b)}" stroke-width="${sw}"/>`);
        };
        const thick = Math.max(2.5, T * s);
        for (const cut of cutsFor(f, sp, wall)) {
          seg(pos, cut.a, rail ? "rail" : "wall", rail ? 2 : thick);
          if (cut.kind === "window") seg(cut.a, cut.b, "win", Math.max(2, thick * 0.45));
          else if (cut.kind === "door" && !rail) {
            // door swing: a quarter circle into this room, hinged at the cut's start
            const r = (cut.b - cut.a) * s, hx = line.axis === "x" ? this.X(cut.a) : this.X(c), hy = line.axis === "x" ? this.Y(c) : this.Y(cut.a);
            const dir = line.inward;
            const ex = line.axis === "x" ? hx + r : hx + dir * r, ey = line.axis === "x" ? hy + dir * r : hy + r;
            const lx = line.axis === "x" ? hx : hx + dir * r, ly = line.axis === "x" ? hy + dir * r : hy;
            o.push(`<path class="door-arc" d="M${line.axis === "x" ? hx + r : hx} ${line.axis === "x" ? hy : hy + r} A${r} ${r} 0 0 ${(line.axis === "x") === (dir > 0) ? 1 : 0} ${lx} ${ly} L${hx} ${hy}"/>`);
            void ex; void ey;
          }
          pos = Math.max(pos, cut.b);
        }
        seg(pos, line.to, rail ? "rail" : "wall", rail ? 2 : thick);
      }
    }
    // labels
    // name and size in the top-left corner, clear of the ceiling bulb in the middle
    const fs = clamp(s * 0.28, 10, 16), pad = Math.max(T * s, 3) + 6;
    if (w > 50 && d > 28) {
      o.push(`<text class="lbl-name" x="${x + pad}" y="${y + pad + fs * 0.85}" font-size="${fs}">${esc(sp.name)}</text>`);
      if (d > 48) o.push(`<text class="lbl-dim" x="${x + pad}" y="${y + pad + fs * 1.95}" font-size="${fs * 0.78}">${sp.w.toFixed(1)} × ${sp.d.toFixed(1)} m</text>`);
    }
    o.push(`</g>`);
    return o.join("");
  }

  tools(sp) {
    const s = this.view.s, x = this.X(sp.x), y = this.Y(sp.y), w = sp.w * s, d = sp.d * s, off = 26;
    const plus = (cx, cy, wall) => `<g class="addbtn" data-add="${wall}" style="cursor:pointer"><circle cx="${cx}" cy="${cy}" r="15"/><path d="M${cx - 6} ${cy}h12M${cx} ${cy - 6}v12"/></g>`;
    const handle = (cx, cy, k) => `<rect class="handle" data-handle="${k}" x="${cx - 8}" y="${cy - 8}" width="16" height="16" rx="5" style="cursor:${k === "e" ? "ew" : k === "s" ? "ns" : "nwse"}-resize"/>`;
    return [plus(x + w / 2, y - off, "n"), plus(x + w + off, y + d / 2, "e"), plus(x + w / 2, y + d + off, "s"), plus(x - off, y + d / 2, "w"),
      handle(x + w, y + d * 0.25, "e"), handle(x + w * 0.25, y + d, "s"), handle(x + w, y + d, "se")].join("");
  }

  bind() {
    const el = this.svg;
    let drag = null;
    const pt = e => { const r = el.getBoundingClientRect(); return [e.clientX - r.left, e.clientY - r.top]; };
    el.addEventListener("pointerdown", e => {
      el.setPointerCapture(e.pointerId);
      this.pointers.set(e.pointerId, pt(e));
      if (this.pointers.size === 2) { // pinch
        const [a, b] = [...this.pointers.values()];
        drag = { kind: "pinch", d0: Math.hypot(a[0] - b[0], a[1] - b[1]), s0: this.view.s, mid: [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2], tx0: this.view.tx, ty0: this.view.ty };
        return;
      }
      const t = e.target.closest("[data-add],[data-handle],[data-space],[data-fixture]");
      const [px, py] = pt(e);
      const f = this.floor;
      if (t?.dataset.add) { drag = { kind: "add", wall: t.dataset.add }; return; }
      if (t?.dataset.handle) {
        const sp = f.spaces.find(q => q.id === this.sel);
        drag = { kind: "resize", h: t.dataset.handle, sp, w0: sp.w, d0: sp.d, p0: [px, py] }; return;
      }
      const spaceId = t?.dataset.space || (t?.dataset.fixture && this.house.fixtures.find(x => x.id === t.dataset.fixture)?.space);
      if (spaceId) {
        const sp = f.spaces.find(q => q.id === spaceId);
        drag = { kind: "move", sp, x0: sp.x, y0: sp.y, p0: [px, py], moved: false }; return;
      }
      drag = { kind: "pan", p0: [px, py], tx0: this.view.tx, ty0: this.view.ty, moved: false };
    });
    el.addEventListener("pointermove", e => {
      if (!this.pointers.has(e.pointerId)) return;
      this.pointers.set(e.pointerId, pt(e));
      if (!drag) return;
      const [px, py] = pt(e), s = this.view.s;
      if (drag.kind === "pinch" && this.pointers.size === 2) {
        const [a, b] = [...this.pointers.values()];
        const ns = clamp(drag.s0 * Math.hypot(a[0] - b[0], a[1] - b[1]) / drag.d0, 12, 180);
        const mid = [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2];
        this.view.s = ns;
        this.view.tx = mid[0] - (drag.mid[0] - drag.tx0) * ns / drag.s0;
        this.view.ty = mid[1] - (drag.mid[1] - drag.ty0) * ns / drag.s0;
        this.render(); return;
      }
      if (drag.kind === "pan") {
        if (Math.hypot(px - drag.p0[0], py - drag.p0[1]) > 4) drag.moved = true;
        this.view.tx = drag.tx0 + px - drag.p0[0]; this.view.ty = drag.ty0 + py - drag.p0[1]; this.render();
      } else if (drag.kind === "move") {
        if (!drag.moved && Math.hypot(px - drag.p0[0], py - drag.p0[1]) < 6) return;
        if (!drag.moved) { drag.moved = true; if (this.sel !== drag.sp.id) { this.sel = drag.sp.id; this.onSelect?.(drag.sp.id); } }
        drag.sp.x = drag.x0 + (px - drag.p0[0]) / s; drag.sp.y = drag.y0 + (py - drag.p0[1]) / s;
        const m = magnet(this.floor, drag.sp); drag.sp.x = m.x; drag.sp.y = m.y;
        this.render();
      } else if (drag.kind === "resize") {
        const dx = (px - drag.p0[0]) / s, dy = (py - drag.p0[1]) / s;
        if (drag.h !== "s") drag.sp.w = clamp(Math.round(snap(drag.w0 + dx) * 100) / 100, 0.6, 40);
        if (drag.h !== "e") drag.sp.d = clamp(Math.round(snap(drag.d0 + dy) * 100) / 100, 0.6, 40);
        this.render();
      }
    });
    const end = e => {
      this.pointers.delete(e.pointerId);
      if (!drag) return;
      const d = drag; drag = this.pointers.size === 1 && d.kind === "pinch" ? null : (this.pointers.size ? drag : null);
      if (this.pointers.size) return;
      drag = null;
      if (d.kind === "add") this.onAttach?.(this.sel, d.wall);
      else if (d.kind === "move") { if (d.moved) this.onChange?.(true); else { this.sel = d.sp.id; this.onSelect?.(d.sp.id); this.render(); } }
      else if (d.kind === "resize") this.onChange?.(true);
      else if (d.kind === "pan" && !d.moved) { this.sel = null; this.onSelect?.(null); this.render(); }
    };
    el.addEventListener("pointerup", end); el.addEventListener("pointercancel", end);
    el.addEventListener("wheel", e => {
      e.preventDefault();
      const [px, py] = pt(e), k = Math.exp(-e.deltaY * 0.0015), ns = clamp(this.view.s * k, 12, 180);
      this.view.tx = px - (px - this.view.tx) * ns / this.view.s; this.view.ty = py - (py - this.view.ty) * ns / this.view.s;
      this.view.s = ns; this.render();
    }, { passive: false });
  }
}

function out(arr, s) { arr.push(s); }
