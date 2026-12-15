// The light control sheet: one bulb, a group, a room, a floor or the whole house.
import { $, $$, esc, icon, hsv, toHsv, kelvin, colourOf, css, clamp, throttle, haptic, openSheet, closeSheet, sheetOpen } from "./ui.js";

const SWATCHES = ["#ff453a", "#ff9f0a", "#ffd60a", "#30d158", "#64d2ff", "#0a84ff", "#bf5af2", "#ff375f"];
const WHITES = [["Warm", 2700], ["Neutral", 4000], ["Daylight", 6000]];

let current = null;   // { target, mode, el }
export let busyUntil = 0;
const hold = (ms = 1200) => { busyUntil = Date.now() + ms; };

/** Combined state of the bulbs in a target: on if any is on, the first lit bulb leads. */
export function summary(bulbs) {
  const on = bulbs.filter(b => b.state.state === "ON");
  const lead = (on[0] || bulbs[0])?.state || { state: "OFF", brightness: 255, color_mode: "color_temp", color_temp: 4000, effect: "none" };
  return { ...lead, state: on.length ? "ON" : "OFF", onCount: on.length, count: bulbs.length };
}

export function openControl(app, target) {
  current = { target, mode: null };
  const body = openSheet(`<div id="ctrlRoot"></div>`, { onClose: () => { current = null; } });
  current.el = $("#ctrlRoot", body);
  render(app);
}

/** Called after every refresh: redraw the open panel unless a finger is on it. */
export function refreshControl(app) {
  if (!current || !sheetOpen() || Date.now() < busyUntil) return;
  render(app);
}

function render(app) {
  const { target, el } = current;
  const bulbs = app.bulbsFor(target);
  if (!bulbs.length && target.kind === "bulb") { closeSheet(); return; }
  const s = summary(bulbs), on = s.state === "ON";
  const isScene = s.effect && s.effect !== "none" && s.effect !== "music";
  // Google bulbs can't run scenes or music: hide those when every bulb here is one
  const fx = bulbs.some(b => b.effects !== false);
  const modes = fx ? ["colour", "white", "scenes", "music"] : ["colour", "white"];
  let mode = current.mode || (s.effect === "music" ? "music" : isScene ? "scenes" : s.color_mode === "rgb" ? "colour" : "white");
  if (!modes.includes(mode)) mode = "colour";
  const c = colourOf(s), pct = Math.round((s.brightness || 255) / 2.55);
  el.style.setProperty("--glow", `${c.r},${c.g},${c.b}`);
  const meta = target.kind === "bulb" ? esc(bulbs[0].room) + (bulbs[0].connected ? "" : " · not reachable")
    : `${s.onCount} of ${s.count} on${target.meta ? " · " + esc(target.meta) : ""}`;

  let pane = "";
  if (mode === "colour") {
    const hv = s.color_mode === "rgb" && s.color ? toHsv(s.color) : { h: 30, s: .7 };
    const ang = (hv.h - 90) * Math.PI / 180, rad = hv.s * 50;
    // the wheel's conic gradient runs from 90deg (east) the other way round: map hue to angle
    const a = (-(hv.h) * Math.PI / 180);
    pane = `<div class="wheel" id="wheel"><div class="knob" style="left:${50 + Math.cos(a) * rad}%;top:${50 + Math.sin(a) * rad}%;background:${css(hsv(hv.h, hv.s))}"></div></div>
      <div class="swatches">${SWATCHES.map(h => `<button class="sw" style="background:${h}" data-sw="${h}" aria-label="colour ${h}"></button>`).join("")}</div>`;
    void ang;
  } else if (mode === "white") {
    const k = s.color_mode === "color_temp" ? s.color_temp : 4000;
    pane = `<div class="tslider" id="tslider"><div class="knob" style="left:${((k - 2700) / 3800) * 100}%;background:${css(kelvin(k))}"></div></div>
      <div class="presets">${WHITES.map(([n, kk]) => `<button data-k="${kk}">${n}<br><span style="color:var(--text-2);font-weight:500">${kk}K</span></button>`).join("")}</div>`;
  } else if (mode === "scenes") {
    pane = `<div class="scenes">${(app.scenes || []).map(sc => {
      const active = on && s.effect === sc.name;
      return `<button class="scene ${active ? "on" : ""}" data-scene="${esc(sc.name)}" style="--sc:${sc.color.r},${sc.color.g},${sc.color.b}"><i></i><span>${esc(sc.name)}</span></button>`;
    }).join("")}</div>
      <div style="color:var(--text-2);font-size:13px;text-align:center;margin-top:12px">Dynamic scenes run on the bulb. Brightness still works.</div>`;
  } else {
    const live = on && s.effect === "music";
    pane = `<div class="music-box"><div class="eq ${live ? "live" : ""}"><i></i><i></i><i></i><i></i><i></i><i></i></div>
      <button class="bt ${live ? "" : "prominent"}" id="musicBtn" style="width:100%">${icon(live ? "close" : "music")} ${live ? "Stop music sync" : "Sync to music"}</button>
      <div style="color:var(--text-2);font-size:13px;text-align:center">Colours follow what Frame hears. Every bulb here moves together.</div></div>`;
  }

  const members = target.kind !== "bulb" && bulbs.length > 1 ? `<div class="members">${bulbs.map(b => {
    const bc = colourOf(b.state), bon = b.state.state === "ON";
    return `<button class="chip ${bon ? "on" : ""}" data-member="${b.id}"><i style="background:${bon ? css(bc) : "var(--text-3)"}"></i>${esc(b.name)}</button>`;
  }).join("")}</div>` : "";

  const extra = target.kind === "bulb" ? `<div class="btn-row">
      <button class="bt" data-act="blink">${icon("blink")} Blink</button>
      <button class="bt" data-act="edit">${icon("pencil")} Edit</button></div>`
    : target.kind === "group" ? `<div class="btn-row"><button class="bt" data-act="editgroup">${icon("pencil")} Edit group</button></div>` : "";

  el.innerHTML = `
    <div class="sheet-head">
      <div class="head-ico ${on ? "on" : ""}" style="--c:${css(c)}">${icon(target.icon || "bulb")}</div>
      <div class="grow"><h3>${esc(target.title)}</h3><div class="meta">${meta}</div></div>
      <button class="switch ${on ? "on" : ""}" id="pw" aria-label="Power"></button>
    </div>
    <div class="ctrl">
      <div class="vslider ${on ? "" : "off"}" id="vs"><div class="fill" style="height:${pct}%"></div><div class="pct">${on ? pct + "%" : "Off"}</div><div class="bulb">${icon("bulb")}</div></div>
      <div>${fx ? "" : `<div class="note" style="margin:0 0 12px">Through Google Home: colours snap to the nearest named colour, and each change takes a second or two.</div>`}<div class="seg">${modes.map(m => `<button class="${m === mode ? "on" : ""}" data-mode="${m}">${m[0].toUpperCase() + m.slice(1)}</button>`).join("")}</div>${pane}</div>
    </div>${members}${extra}`;

  const send = throttle(cmd => app.send(target, cmd), 110);
  $("#pw", el).onclick = () => { haptic(); app.send(target, { state: on ? "OFF" : "ON" }); };
  $$("[data-mode]", el).forEach(b => b.onclick = () => { current.mode = b.dataset.mode; render(app); });

  // brightness pill
  const vs = $("#vs", el), fill = $(".fill", vs), lbl = $(".pct", vs);
  drag(vs, (x, y, r) => {
    hold();
    const p = clamp(Math.round((1 - (y - r.top) / r.height) * 100), 1, 100);
    vs.classList.remove("off"); fill.style.height = p + "%"; lbl.textContent = p + "%";
    send({ state: "ON", brightness: Math.round(p * 2.55) });
  });

  const wheel = $("#wheel", el);
  if (wheel) drag(wheel, (x, y, r) => {
    hold();
    const dx = x - (r.left + r.width / 2), dy = y - (r.top + r.height / 2);
    const rad = Math.min(1, Math.hypot(dx, dy) / (r.width / 2));
    const h = ((-Math.atan2(dy, dx) * 180 / Math.PI) + 360) % 360;
    const k = $(".knob", wheel), a = Math.atan2(dy, dx);
    k.style.left = 50 + Math.cos(a) * rad * 50 + "%"; k.style.top = 50 + Math.sin(a) * rad * 50 + "%";
    const col = hsv(h, rad, 1); k.style.background = css(col);
    el.style.setProperty("--glow", `${col.r},${col.g},${col.b}`);
    send({ state: "ON", color: col });
  });
  $$("[data-sw]", el).forEach(b => b.onclick = () => {
    const h = b.dataset.sw; haptic();
    app.send(target, { state: "ON", color: { r: parseInt(h.slice(1, 3), 16), g: parseInt(h.slice(3, 5), 16), b: parseInt(h.slice(5, 7), 16) } });
  });
  const ts = $("#tslider", el);
  if (ts) drag(ts, (x, y, r) => {
    hold();
    const f = clamp((x - r.left) / r.width, 0, 1), k = Math.round((2700 + f * 3800) / 50) * 50;
    const kn = $(".knob", ts); kn.style.left = f * 100 + "%"; kn.style.background = css(kelvin(k));
    send({ state: "ON", color_temp: k });
  });
  $$("[data-k]", el).forEach(b => b.onclick = () => { haptic(); app.send(target, { state: "ON", color_temp: +b.dataset.k }); });
  $$("[data-scene]", el).forEach(b => b.onclick = () => { haptic(); app.send(target, { state: "ON", effect: b.dataset.scene }); });
  const mb = $("#musicBtn", el);
  if (mb) mb.onclick = () => { haptic(); app.send(target, on && s.effect === "music" ? { effect: "none" } : { state: "ON", effect: "music" }); };
  $$("[data-member]", el).forEach(b => b.onclick = () => {
    const bb = bulbs.find(x => x.id === b.dataset.member); haptic();
    app.send({ kind: "bulb", id: bb.id }, { state: bb.state.state === "ON" ? "OFF" : "ON" });
  });
  $$("[data-act]", el).forEach(b => b.onclick = () => app.action(b.dataset.act, target));
}

/** Pointer drag that reports page coordinates and the element's rect; fires on press too. */
function drag(elm, fn) {
  elm.addEventListener("pointerdown", e => {
    e.preventDefault(); elm.setPointerCapture(e.pointerId);
    const r = elm.getBoundingClientRect(); fn(e.clientX, e.clientY, r);
    const move = ev => fn(ev.clientX, ev.clientY, r);
    const up = () => { elm.removeEventListener("pointermove", move); elm.removeEventListener("pointerup", up); elm.removeEventListener("pointercancel", up); hold(900); };
    elm.addEventListener("pointermove", move); elm.addEventListener("pointerup", up); elm.addEventListener("pointercancel", up);
  });
}
