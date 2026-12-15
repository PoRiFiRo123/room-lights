// Room Lights web app. Tabs: Home (3D house), Lights, Groups, Build (plan + 3D), Settings.
// The Android and iPhone apps follow this one: same screens, same behaviour.
import { $, $$, esc, icon, ICONS, api, toast, openSheet, closeSheet, sheetOpen, initSheet, colourOf, css, uid, haptic, debounce, sigBars, clamp } from "./ui.js";
import { openControl, refreshControl, summary, busyUntil } from "./controls.js";
import { HouseView } from "./scene.js";
import { PlanEditor } from "./plan.js";
import { draw as drawScene } from "./sceneart.js";
import { attach, overlaps, niceName, snap } from "./geometry.js";
import { ACCENTS, accentSetting, customAccent, isDark, setAccent, setTheme, themeSetting } from "./theme.js";

// Build (the house-plan editor) moved into Settings so Scenes fits the 5-tab bar on phones.
const TABS = [["home", "Home", "home"], ["lights", "Lights", "bulb"], ["scenes", "Scenes", "sparkle"], ["groups", "Groups", "group"], ["settings", "Settings", "gear"]];
const KINDS = [["room", "Room"], ["hall", "Hall"], ["kitchen", "Kitchen"], ["bath", "Bath"], ["stairs", "Stairs"], ["balcony", "Balcony"]];
const WALL_NAMES = { n: "North", e: "East", s: "South", w: "West", c: "Ceiling" };
const DEFAULT_SIZE = { room: [3.5, 3.2], hall: [1.4, 3.0], kitchen: [3.0, 3.0], bath: [2.2, 2.0], stairs: [1.2, 3.0], balcony: [3.0, 1.4] };

const S = {
  tab: localStorage.getItem("rl.tab") || "home",
  status: { bulbs: [], groups: [], house_rev: -1 },
  house: null,
  homeFloor: localStorage.getItem("rl.floor") || null,
  buildFloor: null,
  buildMode: "plan",
  sel: null,
  undo: [],
  dirty: false, saving: false, offline: false,
};
let view3d = null, plan = null;

// ---------------------------------------------------------------- data
async function refresh() {
  try {
    const st = await api("GET", "/api/status");
    S.offline = false; $("#offline").classList.remove("show");
    if (Date.now() >= busyUntil) S.status = st;
    if (!S.house || (st.house_rev !== S.house.rev && !S.dirty && !S.saving)) {
      S.house = await api("GET", "/api/house");
      if (!S.buildFloor || !S.house.floors.some(f => f.id === S.buildFloor)) S.buildFloor = S.house.floors[0]?.id;
      if (S.homeFloor && !S.house.floors.some(f => f.id === S.homeFloor)) S.homeFloor = null;
      onHouse();
    }
    onState();
  } catch (e) {
    S.offline = true; $("#offline").textContent = e.message; $("#offline").classList.add("show");
  }
}

function onState() {
  ambient();
  view3d?.setBulbs(S.status.bulbs);
  plan?.setBulbs(S.status.bulbs);
  refreshControl(app);
  sideSummary();
  if (S.tab === "lights") renderLights();
  else if (S.tab === "scenes") renderScenes();
  else if (S.tab === "groups") renderGroups();
  else if (S.tab === "home") renderHomeStrip();
}
function onHouse() {
  view3d?.setHouse(S.house);
  if (S.tab === "build") renderBuild(); else if (S.tab === "home") renderHome();
}

/** Lights that are on tint the whole background, softly. */
function ambient() {
  const on = S.status.bulbs.filter(b => b.state.state === "ON").slice(0, 4).map(b => css(colourOf(b.state)));
  const pos = ["20% 10%", "85% 25%", "30% 85%", "80% 80%"];
  $("#ambient").style.background = on.length
    ? on.map((c, i) => `radial-gradient(40% 35% at ${pos[i]}, ${c.replace("rgb", "rgba").replace(")", ",.35)")}, transparent 70%)`).join(",")
    : "radial-gradient(50% 40% at 50% 0%, rgba(var(--accent-rgb),.12), transparent 70%)";
}

// ---------------------------------------------------------------- the app object the control sheet talks to
const app = {
  get scenes() { return S.status.scenes || []; },
  bulbsFor(t) {
    const all = S.status.bulbs;
    if (t.kind === "bulb") return all.filter(b => b.id === t.id);
    if (t.kind === "all") return all;
    if (t.kind === "group") { const g = S.status.groups.find(x => x.id === t.id); return g ? all.filter(b => g.bulbs.includes(b.id)) : []; }
    const ids = new Set((S.house?.fixtures || []).filter(x => (t.kind === "space" ? x.space : x.floor) === t.id).map(x => x.bulb));
    return all.filter(b => ids.has(b.id));
  },
  async send(target, cmd) {
    // optimistic: change the local copy at once, the Pi catches up
    for (const b of app.bulbsFor(target)) {
      Object.assign(b.state, cmd);
      if (cmd.color) { b.state.color_mode = "rgb"; if (!cmd.effect) b.state.effect = "none"; }
      if (cmd.color_temp) { b.state.color_mode = "color_temp"; if (!cmd.effect) b.state.effect = "none"; }
    }
    onState();
    try {
      const r = await api("POST", "/api/control", { target: { kind: target.kind, id: target.id }, cmd });
      if (Date.now() >= busyUntil) { S.status.bulbs = r.bulbs; onState(); }
    } catch (e) { toast(e.message); }
  },
  action(name, target) {
    const b = S.status.bulbs.find(x => x.id === target.id);
    if (name === "blink") api("POST", `/api/bulbs/${b.id}/identify`).then(() => toast("Blinking")).catch(e => toast(e.message));
    if (name === "edit") editBulb(b);
    if (name === "editgroup") groupEditor(S.status.groups.find(g => g.id === target.id));
  },
};

const spaceOf = id => { for (const f of S.house?.floors || []) for (const s of f.spaces) if (s.id === id) return { f, s }; return {}; };
const spaceIcon = k => ({ room: "sofa", hall: "door", kitchen: "sparkle", bath: "sparkle", stairs: "stairs", balcony: "sun" }[k] || "sofa");
function openSpace(id) {
  const { f, s } = spaceOf(id); if (!s) return;
  openControl(app, { kind: "space", id, title: s.name, meta: f.name, icon: spaceIcon(s.kind) });
}
function openBulb(id) {
  const b = S.status.bulbs.find(x => x.id === id); if (!b) return;
  openControl(app, { kind: "bulb", id, title: b.name, icon: "bulb" });
}
function openGroup(g) { openControl(app, { kind: "group", id: g.id, title: g.name, icon: g.icon || "bulb" }); }

// ---------------------------------------------------------------- tab bar
function tabbar() {
  const bar = $("#tabbar");
  bar.innerHTML = `<div class="bubble"></div>` + TABS.map(([id, label, ic]) =>
    `<button class="tab ${id === S.tab ? "on" : ""}" data-tab="${id}" aria-label="${label}">${icon(ic)}<span>${label}</span></button>`).join("");
  $$(".tab", bar).forEach(t => t.onclick = () => go(t.dataset.tab));
  // desktop: the same tabs as a glass sidebar, with a live summary
  const side = $("#sidebar");
  side.innerHTML = `<div class="brand"><span class="mark">${icon("bulb")}</span><b>Lights</b></div>
    ${TABS.map(([id, label, ic]) => `<button class="nav ${id === S.tab ? "on" : ""}" data-tab="${id}">${icon(ic)}${label}</button>`).join("")}
    <div class="grow"></div>
    <div class="summary"><div class="n" id="sideN">–</div><div class="l" id="sideL">lights on</div>
      <button class="bt" id="sideAll">${icon("power")} All off</button></div>
    <button class="bt prominent add" id="sideAdd">${icon("plus")} Add bulb</button>`;
  $$(".nav", side).forEach(t => t.onclick = () => go(t.dataset.tab));
  $("#sideAll").onclick = () => { const t = { kind: "all" }; haptic(); app.send(t, { state: summary(app.bulbsFor(t)).state === "ON" ? "OFF" : "ON" }); };
  $("#sideAdd").onclick = addBulbFlow;
  requestAnimationFrame(moveBubble);
}
function sideSummary() {
  const n = $("#sideN"); if (!n) return;
  const all = S.status.bulbs, on = all.filter(b => b.state.state === "ON").length;
  n.textContent = all.length ? `${on} of ${all.length}` : "0";
  $("#sideL").textContent = all.length ? "lights on" : "No lights yet";
  $("#sideAll").innerHTML = `${icon("power")} ${on ? "All off" : "All on"}`;
}
function moveBubble() {
  const t = $(`.tab[data-tab="${S.tab}"]`), bubble = $("#tabbar .bubble");
  if (!t || !bubble) return;
  bubble.style.left = t.offsetLeft + "px"; bubble.style.width = t.offsetWidth + "px";
}
function go(tab) {
  if (tab === S.tab) { if (tab === "home") view3d?.fit(); return; }
  haptic(); closeSheet();
  S.tab = tab; localStorage.setItem("rl.tab", tab);
  $$(".tab, .sidebar .nav").forEach(t => t.classList.toggle("on", t.dataset.tab === tab)); moveBubble();
  render();
}
function render() {
  if (S.tab !== "home" && S.tab !== "build") view3d?.stop();
  ({ home: renderHome, lights: renderLights, scenes: renderScenes, groups: renderGroups, build: renderBuild, settings: renderSettings })[S.tab]();
}

// ---------------------------------------------------------------- Home
function ensure3d(host) {
  if (!view3d) {
    view3d = new HouseView(host, { onPick: pick3d });
    view3d.setTheme(isDark());
    if (S.house) view3d.setHouse(S.house);
    view3d.setBulbs(S.status.bulbs);
  } else view3d.attach(host);
  view3d.start();
  return view3d;
}
function pick3d(hit) {
  if (S.tab === "build") { if (hit.space) { selectSpace(hit.space); } return; }
  if (hit.type === "bulb" && hit.bulb) openBulb(hit.bulb);
  else if (hit.type === "space") openSpace(hit.space);
}

function renderHome() {
  const v = $("#view");
  v.className = "view full"; v.dataset.tab = "home";
  const floors = [...(S.house?.floors || [])].sort((a, b) => a.level - b.level);
  const empty = !S.house || !floors.some(f => f.spaces.length);
  v.innerHTML = `<div class="stage" id="stage"></div>
    <div class="hud-top">
      <div class="hud-title glass"><h1>Home</h1><div class="sub" id="homeSub"></div></div>
      ${floors.length > 1 ? `<div class="floors glass">${[["", "All"], ...floors.map(f => [f.id, f.name.replace(/ floor$/i, "")])].map(([id, n]) =>
        `<button class="${(S.homeFloor || "") === id ? "on" : ""}" data-floor="${id}">${esc(n)}</button>`).join("")}</div>` : ""}
    </div>
    ${empty ? `<div class="empty" style="position:absolute;left:0;right:0;top:28%;z-index:5">
        <div class="big">${icon("build")}</div><h3>Build your home</h3>
        <p>Draw your rooms, then put each bulb on its wall.<br>Tap a light in 3D to change it.</p>
        <div class="btn-row" style="max-width:340px;margin:18px auto 0"><button class="bt prominent" id="goBuild">${icon("build")} Start building</button></div></div>`
      : `<div class="hint glass" id="hint">Tap a light or a room</div>`}
    <div class="hud-bottom"><div class="strip" id="strip"></div></div>`;
  const vv = ensure3d($("#stage"));
  vv.showLabels = true; vv.floorFilter = S.homeFloor; vv.selected = null;
  if (S.house) vv.rebuild();
  $$("[data-floor]", v).forEach(b => b.onclick = () => {
    S.homeFloor = b.dataset.floor || null; localStorage.setItem("rl.floor", S.homeFloor || "");
    $$("[data-floor]", v).forEach(x => x.classList.toggle("on", x === b)); vv.setFloor(S.homeFloor); renderHomeStrip();
  });
  $("#goBuild")?.addEventListener("click", () => go("build"));
  setTimeout(() => $("#hint")?.remove(), 3500);
  renderHomeStrip();
}

function renderHomeStrip() {
  const strip = $("#strip"); if (!strip) return;
  const all = S.status.bulbs, on = all.filter(b => b.state.state === "ON").length;
  $("#homeSub").textContent = all.length ? (on ? `${on} light${on > 1 ? "s" : ""} on` : "All off") : "No lights yet";
  const tiles = [];
  tiles.push(tileHTML({ kind: "all", title: on ? "Turn all off" : "Turn all on", sub: `${all.length} lights`, icon: "power", bulbs: all, key: "all" }));
  for (const g of S.status.groups) tiles.push(tileHTML({ kind: "group", id: g.id, title: g.name, icon: g.icon, bulbs: app.bulbsFor({ kind: "group", id: g.id }), key: "g:" + g.id }));
  for (const f of S.house?.floors || []) {
    if (S.homeFloor && f.id !== S.homeFloor) continue;
    for (const s of f.spaces) {
      const bs = app.bulbsFor({ kind: "space", id: s.id }); if (!bs.length) continue;
      tiles.push(tileHTML({ kind: "space", id: s.id, title: s.name, icon: spaceIcon(s.kind), bulbs: bs, key: "s:" + s.id }));
    }
  }
  strip.innerHTML = tiles.join("");
  wireTiles(strip);
}

function tileHTML({ kind, id, title, sub, icon: ic, bulbs, key }) {
  const s = summary(bulbs), on = s.state === "ON", c = colourOf(s);
  const effectName = s.effect && s.effect !== "none" ? (s.effect === "music" ? "Music" : s.effect) : null;
  const status = sub || (on ? (effectName || `${s.onCount === s.count ? "" : s.onCount + " on · "}${Math.round(s.brightness / 2.55)}%`) : bulbs.length ? "Off" : "No lights");
  const warn = bulbs.some(b => !b.connected);
  return `<button class="tile ${on ? "on" : ""}" style="--c:${css(c)}" data-kind="${kind}" data-id="${esc(id || "")}" data-key="${key}">
    <div class="ico" data-toggle="1">${icon(ic || "bulb")}</div><div class="tx"><div class="t">${esc(title)}</div><div class="s">${esc(status)}</div></div>
    ${warn ? `<span class="warn" title="not reachable"></span>` : ""}</button>`;
}
// Tap = run onTap; press and hold (~500ms) = run onHold. A drag/scroll cancels the hold.
function attachTapHold(el, onTap, onHold) {
  let timer = null, held = false, sx = 0, sy = 0;
  const clear = () => { if (timer) { clearTimeout(timer); timer = null; } };
  el.addEventListener("pointerdown", e => {
    held = false; sx = e.clientX; sy = e.clientY;
    timer = setTimeout(() => { held = true; clear(); onHold(); }, 500);
  });
  el.addEventListener("pointermove", e => { if (timer && (Math.abs(e.clientX - sx) > 10 || Math.abs(e.clientY - sy) > 10)) clear(); });
  ["pointerup", "pointercancel", "pointerleave"].forEach(ev => el.addEventListener(ev, clear));
  el.addEventListener("click", () => { if (held) { held = false; return; } onTap(); });
}

function wireTiles(root) {
  $$(".tile[data-kind]", root).forEach(t => {
    const kind = t.dataset.kind, id = t.dataset.id || null;
    const target = { kind, id };
    const toggle = () => { haptic(); app.send(target, { state: summary(app.bulbsFor(target)).state === "ON" ? "OFF" : "ON" }); };
    const openMenu = () => {
      if (kind === "bulb") openBulb(id);
      else if (kind === "space") openSpace(id);
      else if (kind === "group") openGroup(S.status.groups.find(g => g.id === id));
      else openControl(app, { kind: "all", id: null, title: "Everything", icon: "power" });
    };
    attachTapHold(t, toggle, openMenu);   // tap toggles, long-press opens colour/brightness/scenes (all tiles, Home too)
  });
}

// ---------------------------------------------------------------- Lights
function renderLights() {
  const v = $("#view");
  if (v.dataset.tab !== "lights" || !$("#lightsBody")) {
    v.className = "view"; v.dataset.tab = "lights";
    v.innerHTML = `<div class="wrap"><div class="large-title"><div><h1>Lights</h1><div class="sub" id="lightsSub"></div></div>
      <button class="bt round" id="addBulb" aria-label="Add bulb">${icon("plus")}</button></div><div id="lightsBody"></div></div>`;
    $("#addBulb").onclick = addBulbFlow;
  }
  const bulbs = S.status.bulbs, on = bulbs.filter(b => b.state.state === "ON").length;
  $("#lightsSub").textContent = bulbs.length ? `${on} of ${bulbs.length} on` : "";
  if (!bulbs.length) {
    $("#lightsBody").innerHTML = `<div class="empty"><div class="big">${icon("bulb")}</div><h3>No lights yet</h3><p>Switch a new bulb on, then add it here.</p>
      <div class="btn-row" style="max-width:300px;margin:18px auto 0"><button class="bt prominent" id="add2">${icon("plus")} Add bulb</button></div></div>`;
    $("#add2").onclick = addBulbFlow; return;
  }
  const placed = new Set(), out = [];
  for (const f of [...(S.house?.floors || [])].sort((a, b) => a.level - b.level)) {
    const rooms = [];
    for (const s of f.spaces) {
      const bs = app.bulbsFor({ kind: "space", id: s.id }); if (!bs.length) continue;
      bs.forEach(b => placed.add(b.id));
      const sm = summary(bs);
      rooms.push(`<div class="section-h"><div><h2>${esc(s.name)}</h2></div>
          <button class="switch ${sm.state === "ON" ? "on" : ""}" data-space-toggle="${s.id}" aria-label="${esc(s.name)} power"></button></div>
        <div class="tiles">${bs.map(b => tileHTML({ kind: "bulb", id: b.id, title: b.name, bulbs: [b], key: "b:" + b.id })).join("")}</div>`);
    }
    if (rooms.length) out.push((S.house.floors.length > 1 ? `<div class="floor-caps">${esc(f.name)}</div>` : "") + rooms.join(""));
  }
  const loose = bulbs.filter(b => !placed.has(b.id));
  if (loose.length) out.push(`<div class="section-h"><div><h2>Not placed yet</h2><div class="meta">Put them on a wall in Build</div></div></div>
    <div class="tiles">${loose.map(b => tileHTML({ kind: "bulb", id: b.id, title: b.name, bulbs: [b], key: "b:" + b.id })).join("")}</div>`);
  $("#lightsBody").innerHTML = out.join("");
  wireTiles($("#lightsBody"));
  $$("[data-space-toggle]").forEach(b => b.onclick = () => {
    const t = { kind: "space", id: b.dataset.spaceToggle }; haptic();
    app.send(t, { state: summary(app.bulbsFor(t)).state === "ON" ? "OFF" : "ON" });
  });
}

// ---------------------------------------------------------------- Groups
// ---------------------------------------------------------------- Scenes
// A tab of animated scene cards. The grid is built once (canvases keep animating); polls only move the
// "Playing" badge. Tap a card to run that scene on the chosen target.
let sceneRaf = 0;
function sceneTargets() {
  const out = [{ kind: "all", id: null, title: "All lights" }];
  S.status.groups.forEach(g => out.push({ kind: "group", id: g.id, title: g.name }));
  for (const f of S.house.floors || []) for (const s of f.spaces || [])
    if (app.bulbsFor({ kind: "space", id: s.id }).length) out.push({ kind: "space", id: s.id, title: s.name });
  if (S.status.bulbs.length > 1) S.status.bulbs.filter(b => b.effects !== false).forEach(b => out.push({ kind: "bulb", id: b.id, title: b.name }));
  return out;
}
const tkey = t => `${t.kind}:${t.id ?? ""}`;
function renderScenes() {
  const v = $("#view"), targets = sceneTargets(), scenes = S.status.scenes || [];
  if (!targets.some(t => tkey(t) === S.sceneTarget)) S.sceneTarget = "all:";
  const key = targets.map(tkey).join() + "|" + scenes.map(s => s.name).join();
  if (v.dataset.tab !== "scenes" || v.dataset.key !== key) {
    v.className = "view"; v.dataset.tab = "scenes"; v.dataset.key = key;
    v.innerHTML = `<div class="wrap"><div class="large-title"><div><h1>Scenes</h1><div class="sub">Moods that run on the bulb itself</div></div></div>
      ${targets.length > 1 ? `<div class="scene-targets">${targets.map(t => `<button class="chip" data-st="${tkey(t)}">${esc(t.title)}</button>`).join("")}</div>` : ""}
      <div class="scene-grid">${scenes.map(sc => `<button class="scene-card" data-sn="${esc(sc.name)}" aria-label="${esc(sc.name)}">
        <canvas></canvas><span class="nm">${esc(sc.name)}</span><span class="playing">${icon("music")} Playing</span></button>`).join("")}</div></div>`;
    $$("[data-st]", v).forEach(b => b.onclick = () => { haptic(); S.sceneTarget = b.dataset.st; updateScenes(); });
    $$("[data-sn]", v).forEach(b => b.onclick = () => {
      haptic();
      const t = targets.find(x => tkey(x) === S.sceneTarget) || targets[0];
      app.send({ kind: t.kind, id: t.id }, { state: "ON", effect: b.dataset.sn });
      updateScenes();
    });
    startSceneArt();
  }
  updateScenes();
}
function updateScenes() {
  const v = $("#view"); if (v.dataset.tab !== "scenes") return;
  $$("[data-st]", v).forEach(b => b.classList.toggle("on", b.dataset.st === S.sceneTarget));
  const [kind, id] = S.sceneTarget.split(":"), s = summary(app.bulbsFor({ kind, id: id || null }));
  const playing = s.state === "ON" ? s.effect : null;
  $$("[data-sn]", v).forEach(b => b.classList.toggle("on", b.dataset.sn === playing));
}
function startSceneArt() {
  cancelAnimationFrame(sceneRaf);
  const reduce = matchMedia("(prefers-reduced-motion: reduce)").matches;
  let last = 0;
  const frame = now => {
    if (S.tab !== "scenes") return;
    if (now - last > 33 || reduce) {   // ~30 fps is plenty for these
      last = now;
      const list = S.status.scenes || [], vh = innerHeight;
      $$(".scene-card", $("#view")).forEach((card, i) => {
        const r = card.getBoundingClientRect(), sc = list[i];
        if (!sc || (!reduce && (r.bottom < 0 || r.top > vh))) return;   // only draw what's on screen
        const cv = card.firstElementChild, dpr = Math.min(2, devicePixelRatio || 1), w = cv.clientWidth, h = cv.clientHeight;
        if (!w || !h) return;
        if (cv.width !== Math.round(w * dpr)) { cv.width = Math.round(w * dpr); cv.height = Math.round(h * dpr); }
        const ctx = cv.getContext("2d"); ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
        drawScene(ctx, w, h, reduce ? 3 : now / 1000 + i * 0.37, sc.anim, sc.color, sc.accent);
      });
    }
    if (!reduce) sceneRaf = requestAnimationFrame(frame);
  };
  sceneRaf = requestAnimationFrame(frame);
}

function renderGroups() {
  const v = $("#view");
  if (v.dataset.tab !== "groups" || !$("#groupsBody")) {
    v.className = "view"; v.dataset.tab = "groups";
    v.innerHTML = `<div class="wrap"><div class="large-title"><div><h1>Groups</h1><div class="sub">Any bulbs, from any room, as one light</div></div>
      <button class="bt round" id="newGroup" aria-label="New group">${icon("plus")}</button></div><div id="groupsBody"></div></div>`;
    $("#newGroup").onclick = () => groupEditor(null);
  }
  const gs = S.status.groups;
  if (!gs.length) {
    $("#groupsBody").innerHTML = `<div class="empty"><div class="big">${icon("group")}</div><h3>Make a group</h3>
      <p>Pick two or more bulbs. Change the group's colour and every bulb in it follows.</p>
      <div class="btn-row" style="max-width:300px;margin:18px auto 0"><button class="bt prominent" id="ng2" ${S.status.bulbs.length < 2 ? "disabled" : ""}>${icon("plus")} New group</button></div></div>`;
    $("#ng2").onclick = () => groupEditor(null); return;
  }
  $("#groupsBody").innerHTML = `<div class="tiles" style="grid-template-columns:repeat(auto-fill,minmax(160px,1fr))">${gs.map(g => {
    const bs = app.bulbsFor({ kind: "group", id: g.id }), s = summary(bs), on = s.state === "ON";
    const cols = bs.filter(b => b.state.state === "ON").map(b => css(colourOf(b.state)));
    const blob = cols.length ? `radial-gradient(circle at 25% 30%, ${cols[0]}, transparent 60%)` + (cols[1] ? `, radial-gradient(circle at 80% 75%, ${cols[1]}, transparent 60%)` : "") : "none";
    return `<button class="gcard ${on ? "" : "off"}" data-g="${g.id}"><div class="blob" style="background:${blob}"></div>
      <div style="display:flex;justify-content:space-between;align-items:flex-start">
        <div class="tile ${on ? "on" : ""}" style="padding:0;min-height:0;background:none;border:0;--c:${cols[0] || "var(--accent)"}"><div class="ico" data-gtoggle="${g.id}">${icon(g.icon || "bulb")}</div></div>
        <div class="dots">${bs.slice(0, 6).map(b => `<i style="background:${b.state.state === "ON" ? css(colourOf(b.state)) : ""}"></i>`).join("")}</div></div>
      <div><div class="gname">${esc(g.name)}</div><div class="gmeta">${bs.length} bulbs · ${on ? (s.effect && s.effect !== "none" ? (s.effect === "music" ? "Music" : s.effect) : Math.round(s.brightness / 2.55) + "%") : "Off"}</div></div></button>`;
  }).join("")}</div>`;
  $$("[data-g]").forEach(c => {
    const g = gs.find(x => x.id === c.dataset.g), t = { kind: "group", id: g.id };
    attachTapHold(c, () => { haptic(); app.send(t, { state: summary(app.bulbsFor(t)).state === "ON" ? "OFF" : "ON" }); }, () => openGroup(g));
  });
}

function groupEditor(g) {
  const chosen = new Set(g?.bulbs || []);
  let ic = g?.icon || "bulb";
  const body = openSheet(`<div class="sheet-head"><div class="grow"><h3>${g ? "Edit group" : "New group"}</h3><div class="meta">Change it once, every bulb follows</div></div></div>
    <label class="field"><span>Name</span><input id="gName" value="${esc(g?.name || "")}" placeholder="Movie night, Desk pair…" maxlength="40"></label>
    <div class="caps" style="margin:8px 6px">Icon</div>
    <div class="kinds" id="gIcons">${ICONS.map(i => `<button data-ic="${i}" class="${i === ic ? "on" : ""}" aria-label="${i}">${icon(i)}</button>`).join("")}</div>
    <div class="caps" style="margin:18px 6px 8px">Bulbs</div>
    <div class="list" id="gList">${S.status.bulbs.map(b => `<button class="row btn" data-b="${b.id}"><span class="check ${chosen.has(b.id) ? "on" : ""}"></span>
      <div class="grow"><div class="t">${esc(b.name)}</div><div class="s">${esc(b.room)}</div></div></button>`).join("")}</div>
    <div class="btn-row"><button class="bt prominent" id="gSave">${g ? "Save" : "Create group"}</button></div>
    ${g ? `<div class="btn-row"><button class="bt danger" id="gDel">${icon("trash")} Delete group</button></div>` : ""}`);
  $$("[data-ic]", body).forEach(b => b.onclick = () => { ic = b.dataset.ic; $$("[data-ic]", body).forEach(x => x.classList.toggle("on", x === b)); });
  $$("[data-b]", body).forEach(r => r.onclick = () => {
    const id = r.dataset.b; chosen.has(id) ? chosen.delete(id) : chosen.add(id); $(".check", r).classList.toggle("on", chosen.has(id));
  });
  $("#gSave").onclick = async () => {
    const payload = { name: $("#gName").value.trim() || "Group", icon: ic, bulbs: S.status.bulbs.map(b => b.id).filter(id => chosen.has(id)) };
    if (!payload.bulbs.length) return toast("Pick at least one bulb");
    try { g ? await api("PATCH", `/api/groups/${g.id}`, payload) : await api("POST", "/api/groups", payload); closeSheet(); toast(g ? "Saved" : "Group made"); refresh(); }
    catch (e) { toast(e.message); }
  };
  $("#gDel")?.addEventListener("click", async () => {
    if (!confirm(`Delete ${g.name}? The bulbs stay.`)) return;
    try { await api("DELETE", `/api/groups/${g.id}`); closeSheet(); refresh(); } catch (e) { toast(e.message); }
  });
}

// ---------------------------------------------------------------- Add / edit bulbs
let scanning = false, showAll = false;
async function addBulbFlow() {
  scanning = true;
  openSheet(`<div class="sheet-head"><div class="grow"><h3>Add a bulb</h3><div class="meta">Switch it on. New WiZ bulb? Set it up in the WiZ app first.</div></div></div>
    <div style="padding:34px 0;text-align:center"><div class="spinner"></div><div style="color:var(--text-2);margin-top:14px">Looking for bulbs nearby…</div></div>`,
    { onClose: () => { scanning = false; } });
  let res;
  try { res = await api("POST", "/api/scan", { show_all: showAll }); } catch (e) { res = { devices: [], error: e.message }; }
  if (!scanning) return;
  const body = openSheet(`<div class="sheet-head"><div class="grow"><h3>Add a bulb</h3><div class="meta">${res.devices.length ? "Tap one. It blinks so you know it's the right one." : "Nothing found yet"}</div></div></div>
    ${res.error ? `<div class="note">${esc(res.error)}</div>` : ""}
    ${!res.matching && !showAll && res.devices.length ? `<div class="note">Philips WiZ bulbs on your Wi-Fi show here. A new one? Set it up once in the WiZ app, then scan again.</div>` : ""}
    <div class="list">${res.devices.map(d => `<button class="row btn" data-a="${esc(d.address)}" data-n="${esc(d.name)}">${icon("bluetooth")}
      <div class="grow"><div class="t">${esc(d.name || "Unnamed device")} ${d.likely ? `<span class="tag">${d.demo ? "demo" : "bulb"}</span>` : ""}</div>
      <div class="s" style="font-family:ui-monospace,monospace;font-size:12px">${esc(d.address)}</div></div>${sigBars(d.rssi)}</button>`).join("") || `<div class="row"><div class="grow s" style="color:var(--text-2)">No bulbs found</div></div>`}</div>
    <div class="btn-row"><button class="bt" id="rescan">Scan again</button><button class="bt" id="toggleAll">${showAll ? "Likely only" : "Show all"}</button></div>
    <div class="list" style="margin-top:14px"><button class="row btn" id="addGoogle"><span class="sico" style="--ic:#4285f4">${icon("link")}</span>
      <div class="grow"><div class="t">A light in Google Home</div><div class="s">For bulbs Frame can't reach, like Crompton</div></div>${icon("chevron", "chev")}</button></div>`,
    { onClose: () => { scanning = false; } });
  $("#addGoogle", body).onclick = () => { scanning = false; addGoogleBulb(); };
  $("#rescan", body).onclick = addBulbFlow;
  $("#toggleAll", body).onclick = () => { showAll = !showAll; addBulbFlow(); };
  $$("[data-a]", body).forEach(r => r.onclick = () => confirmBulb(r.dataset.a, r.dataset.n));
}
/** Add a bulb that only Google Home can reach: Frame sends Google sentences through Home Assistant. */
function addGoogleBulb() {
  const g = S.status.google || {};
  if (!g.linked) {
    const body = openSheet(`<div class="sheet-head"><div class="grow"><h3>Link Google Home first</h3><div class="meta">Frame reaches Google through Home Assistant</div></div></div>
      <div class="note">Set up Home Assistant on Frame and its Google Assistant SDK integration, then link it here.</div>
      <div class="btn-row"><button class="bt" id="gBack">Back</button><button class="bt prominent" id="gLink">Link Google Home</button></div>`);
    $("#gBack", body).onclick = addBulbFlow;
    $("#gLink", body).onclick = openGoogle;
    return;
  }
  const spaces = (S.house?.floors || []).flatMap(f => f.spaces.filter(s => s.kind !== "stairs").map(s => ({ f, s })));
  let space = "";
  const body = openSheet(`<div class="sheet-head"><div class="grow"><h3>A light in Google Home</h3><div class="meta">On, off, brightness, colour and white. No scenes or music.</div></div></div>
    <label class="field"><span>Its name in Google Home</span><input id="gName" placeholder="Crompton bulb" maxlength="60"></label>
    <label class="field"><span>Name here (optional)</span><input id="gShow" placeholder="Same as in Google Home" maxlength="40"></label>
    ${spaces.length ? `<div class="caps" style="margin:10px 6px 8px">Room</div><div class="kinds" id="gSpace">
      <button data-s="" class="on">Decide later</button>${spaces.map(({ f, s }) => `<button data-s="${s.id}">${esc(s.name)}${S.house.floors.length > 1 ? ` · ${esc(f.name.replace(/ floor$/i, ""))}` : ""}</button>`).join("")}</div>` : ""}
    <div class="btn-row"><button class="bt" id="gBack">Back</button><button class="bt prominent" id="gAdd">Add light</button></div>`);
  $$("[data-s]", body).forEach(b => b.onclick = () => { space = b.dataset.s; $$("[data-s]", body).forEach(x => x.classList.toggle("on", x === b)); });
  $("#gBack", body).onclick = addBulbFlow;
  $("#gAdd", body).onclick = async () => {
    const gn = $("#gName", body).value.trim();
    if (!gn) { toast("Type the light's name exactly as Google Home shows it"); return; }
    const nm = $("#gShow", body).value.trim() || gn;
    try { await api("POST", "/api/bulbs", { google_name: gn, name: nm, space: space || null }); closeSheet(); toast(`${nm} added`); S.house = null; refresh(); }
    catch (e) { toast(e.message); }
  };
}

/** Settings › Google Home: where Home Assistant is and its access token. */
async function openGoogle() {
  let g = S.status.google || {};
  try { g = await api("GET", "/api/google"); } catch { /* show what status had */ }
  const state = g.demo ? "Demo: pretend link" : !g.linked ? "Not linked" : g.ok ? "Linked and working" : (g.error || "Linked, not checked");
  const body = openSheet(`<div class="sheet-head"><div class="grow"><h3>Google Home</h3><div class="meta" style="color:${g.ok ? "var(--green)" : g.linked ? "var(--orange, #ff9f0a)" : "var(--text-2)"}">${esc(state)}</div></div></div>
    <div class="note">For lights Frame can't reach (like Crompton). Frame asks Home Assistant to tell Google, as if you'd said it.<br>
      1. In Home Assistant: Add Integration › Google Assistant SDK.<br>2. Your profile › Security › Long-lived access tokens › Create token.<br>3. Paste it here.</div>
    <label class="field"><span>Home Assistant address</span><input id="gUrl" value="${esc(g.url || "http://localhost:8123")}" autocapitalize="off" autocorrect="off" spellcheck="false"></label>
    <label class="field"><span>Access token</span><input id="gTok" type="password" placeholder="${g.linked ? "Saved. Paste a new one to replace it" : "Paste the token"}" autocapitalize="off" autocorrect="off" spellcheck="false"></label>
    <div class="btn-row">${g.linked && !g.demo ? `<button class="bt" id="gForget">Unlink</button>` : ""}<button class="bt prominent" id="gSave">${g.linked ? "Save and test" : "Link"}</button></div>`);
  $("#gSave", body).onclick = async () => {
    try {
      const r = await api("PUT", "/api/google", { url: $("#gUrl", body).value.trim(), token: $("#gTok", body).value.trim() });
      toast(r.ok ? "Google Home linked" : (r.error || "Saved, but the test failed"));
      await refresh(); openGoogle();
    } catch (e) { toast(e.message); }
  };
  const f = $("#gForget", body);
  if (f) f.onclick = async () => { try { await api("DELETE", "/api/google"); toast("Unlinked"); await refresh(); openGoogle(); } catch (e) { toast(e.message); } };
}

async function confirmBulb(address, name) {
  openSheet(`<div class="sheet-head"><div class="grow"><h3>Blinking…</h3><div class="meta">Watch your lights</div></div></div><div style="padding:30px 0"><div class="spinner"></div></div>`);
  let msg = "";
  try { const r = await api("POST", "/api/identify", { address }); if (r.mock) msg = "Demo bulb: the blink shows in Frame's log."; } catch (e) { msg = e.message; }
  const spaces = (S.house?.floors || []).flatMap(f => f.spaces.filter(s => s.kind !== "stairs").map(s => ({ f, s })));
  let space = S.tab === "build" && S.sel ? S.sel : "";
  const body = openSheet(`<div class="sheet-head"><div class="grow"><h3>Did it blink?</h3><div class="meta">If another light blinked, go back</div></div></div>
    ${msg ? `<div class="note">${esc(msg)}</div>` : ""}
    <label class="field"><span>Name</span><input id="nName" placeholder="Ceiling, Desk lamp…" maxlength="40"></label>
    ${spaces.length ? `<div class="caps" style="margin:10px 6px 8px">Room</div><div class="kinds" id="nSpace">
      <button data-s="" class="${space ? "" : "on"}">Decide later</button>${spaces.map(({ f, s }) => `<button data-s="${s.id}" class="${s.id === space ? "on" : ""}">${esc(s.name)}${S.house.floors.length > 1 ? ` · ${esc(f.name.replace(/ floor$/i, ""))}` : ""}</button>`).join("")}</div>` : ""}
    <div class="btn-row"><button class="bt" id="nBack">Back</button><button class="bt prominent" id="nAdd">Add bulb</button></div>
    <div class="btn-row"><button class="bt" id="nAgain">${icon("blink")} Blink again</button></div>`);
  $$("[data-s]", body).forEach(b => b.onclick = () => { space = b.dataset.s; $$("[data-s]", body).forEach(x => x.classList.toggle("on", x === b)); });
  $("#nBack").onclick = addBulbFlow;
  $("#nAgain").onclick = () => confirmBulb(address, name);
  $("#nAdd").onclick = async () => {
    const nm = $("#nName").value.trim() || `Bulb ${S.status.bulbs.length + 1}`;
    try { await api("POST", "/api/bulbs", { address, name: nm, space: space || null }); closeSheet(); toast(`${nm} added`); S.house = null; refresh(); }
    catch (e) { toast(e.message); }
  };
}
function editBulb(b) {
  const body = openSheet(`<div class="sheet-head"><div class="grow"><h3>${esc(b.name)}</h3><div class="meta" style="font-family:ui-monospace,monospace">${esc(b.address || "")}</div></div></div>
    <label class="field"><span>Name</span><input id="eName" value="${esc(b.name)}" maxlength="40"></label>
    <div class="note">Move it to another room or wall in <b>Build</b>: select the room, then Bulbs.</div>
    <div class="btn-row"><button class="bt prominent" id="eSave">Save</button></div>
    <div class="btn-row"><button class="bt danger" id="eDel">${icon("trash")} Remove bulb</button></div>`);
  $("#eSave", body).onclick = async () => { try { await api("PATCH", `/api/bulbs/${b.id}`, { name: $("#eName").value }); closeSheet(); refresh(); } catch (e) { toast(e.message); } };
  $("#eDel", body).onclick = async () => {
    if (!confirm(`Remove ${b.name}? You can add it again later.`)) return;
    try { await api("DELETE", `/api/bulbs/${b.id}`); closeSheet(); toast("Removed"); S.house = null; refresh(); } catch (e) { toast(e.message); }
  };
}

// ---------------------------------------------------------------- Build
const buildFloor = () => S.house.floors.find(f => f.id === S.buildFloor) || S.house.floors[0];
function snapshot() { S.undo.push(JSON.stringify(S.house)); if (S.undo.length > 60) S.undo.shift(); }
const saveSoon = debounce(save, 700);
function changed() { S.dirty = true; setSaved("Saving…"); saveSoon(); plan?.render(); view3d?.setHouse(S.house); updateUndo(); }
async function save() {
  if (S.saving) return saveSoon();
  S.saving = true;
  try {
    const h = await api("PUT", "/api/house", { base_rev: S.house.rev, house: S.house });
    S.house.rev = h.rev; S.dirty = false; setSaved("Saved");
  } catch (e) {
    if (e.status === 409) { toast("Changed on another device. Showing the latest."); S.house = e.body.house; S.dirty = false; onHouse(); }
    else { setSaved("Not saved"); toast(e.message); }
  } finally { S.saving = false; }
}
function setSaved(t) { const el = $("#saved"); if (el) { el.textContent = t; el.style.opacity = 1; if (t === "Saved") setTimeout(() => { if (el.textContent === "Saved") el.style.opacity = .5; }, 1500); } }
function updateUndo() { const u = $("#undo"); if (u) u.disabled = !S.undo.length; }

function renderBuild() {
  if (!S.house) return;
  const v = $("#view");
  v.className = "view full"; v.dataset.tab = "build";
  const floors = [...S.house.floors].sort((a, b) => a.level - b.level);
  const f = buildFloor(); S.buildFloor = f.id;
  v.innerHTML = `<div class="stage" id="bStage" style="${S.buildMode === "3d" ? "" : "display:none"}"></div>
    <div class="plan" id="bPlan" style="${S.buildMode === "plan" ? "" : "display:none"}"></div>
    <div class="build-top">
      <div class="floors glass">${floors.map(x => `<button class="${x.id === f.id ? "on" : ""}" data-bf="${x.id}">${esc(x.name)}</button>`).join("")}
        <button data-bf="+" aria-label="Floors">${icon("layers")}</button></div>
      <button class="bt glass round" id="undo" aria-label="Undo" ${S.undo.length ? "" : "disabled"}>${icon("undo")}</button>
      <button class="bt glass round" id="mode" aria-label="Switch view">${icon(S.buildMode === "plan" ? "cube" : "plan")}</button>
    </div>
    <div class="saved glass" id="saved" style="opacity:0">Saved</div>
    ${f.spaces.length ? "" : `<div class="empty" style="position:absolute;left:0;right:0;top:26%;z-index:5">
      <div class="big">${icon("plan")}</div><h3>${S.house.floors.length > 1 ? "An empty floor" : "Start with one room"}</h3>
      <p>Then tap the yellow <b>+</b> on any wall to add the next room, stairs or a balcony there.</p>
      ${S.house.floors.some(x => x.spaces.length) ? "" : `<div class="btn-row" style="max-width:340px;margin:16px auto 0"><button class="bt" id="example">Use an example house</button></div>`}</div>`}
    <div class="build-tools glass">
      <button class="bt plain" id="addRoom">${icon("plus")} Room</button>
      <button class="bt plain" id="addStairs">${icon("stairs")} Stairs</button>
      <button class="bt plain round" id="fitBtn" aria-label="Fit">${icon("compass")}</button>
    </div>`;
  if (!plan) plan = new PlanEditor($("#bPlan"), { onSelect: selectSpace, onChange: () => { changed(); if (S.sel) inspector(); }, onAttach: attachChooser });
  else { $("#bPlan").appendChild(plan.svg); plan.host = $("#bPlan"); }
  plan.setBulbs(S.status.bulbs);
  plan.setHouse(S.house, f.id, true);
  plan.select(S.sel);
  // dragging is a change: snapshot just before
  plan.svg.onpointerdown = e => { if (e.target.closest("[data-space],[data-handle]")) snapshot(); };
  if (S.buildMode === "3d") {
    const vv = ensure3d($("#bStage")); vv.showLabels = true; vv.floorFilter = f.id; vv.selected = S.sel; vv.rebuild();
  } else view3d?.stop();
  $$("[data-bf]", v).forEach(b => b.onclick = () => {
    if (b.dataset.bf === "+") return floorsSheet();
    S.buildFloor = b.dataset.bf; S.sel = null; closeSheet(); renderBuild();
  });
  $("#undo").onclick = () => {
    if (!S.undo.length) return; haptic();
    S.house = { ...JSON.parse(S.undo.pop()), rev: S.house.rev };
    if (S.sel && !spaceOf(S.sel).s) { S.sel = null; closeSheet(); }
    plan.setHouse(S.house, S.buildFloor); changed(); if (S.sel) inspector();
  };
  $("#mode").onclick = () => { S.buildMode = S.buildMode === "plan" ? "3d" : "plan"; renderBuild(); if (S.buildMode === "3d") view3d?.fit(); if (S.sel) inspector(); };
  $("#fitBtn").onclick = () => { if (S.buildMode === "plan") { plan.fit(); plan.render(); } else view3d?.fit(); };
  $("#addRoom").onclick = () => addFree("room");
  $("#addStairs").onclick = () => addFree("stairs");
  $("#example")?.addEventListener("click", async () => {
    snapshot();
    const ex = await (await fetch("/static/example-house.json")).json();
    // keep this Pi's bulbs: the example only brings rooms
    S.house = { ...ex, fixtures: [], rev: S.house.rev }; S.buildFloor = S.house.floors[0].id; renderBuild(); changed();
  });
}

function selectSpace(id) {
  S.sel = id; plan?.select(id); view3d?.setSelected(id);
  if (id) inspector(); else if (sheetOpen()) closeSheet();
}

function addFree(kind) {
  snapshot();
  const f = buildFloor(), [w, d] = DEFAULT_SIZE[kind];
  // place it to the right of everything, or at the origin
  const right = f.spaces.length ? Math.max(...f.spaces.map(s => s.x + s.w)) + 0.6 : 0;
  const top = f.spaces.length ? Math.min(...f.spaces.map(s => s.y)) : 0;
  const s = { id: uid("s"), name: niceName(kind), kind, x: snap(right), y: snap(top), w, d, openings: [] };
  if (kind === "stairs") s.dir = "n";
  f.spaces.push(s);
  if (f.spaces.length === 1) setTimeout(() => { plan.fit(); plan.render(); }, 0);
  S.sel = s.id; renderBuild(); changed(); inspector();
}

function attachChooser(spaceId, wall) {
  const { f, s } = spaceOf(spaceId); if (!s) return;
  let kind = "room", [w, d] = DEFAULT_SIZE.room;
  const along = wall === "n" || wall === "s";
  const draw = () => {
    const body = openSheet(`<div class="sheet-head"><div class="grow"><h3>Add to the ${WALL_NAMES[wall].toLowerCase()} wall</h3><div class="meta">of ${esc(s.name)}, with a doorway through</div></div></div>
      <div class="kinds">${KINDS.map(([k, n]) => `<button data-k="${k}" class="${k === kind ? "on" : ""}">${n}</button>`).join("")}</div>
      <div class="list" style="margin-top:16px">
        <div class="row"><div class="grow">${along ? "Width" : "Depth"} <span style="color:var(--text-2)">(along the wall)</span></div>${stepper("aw", along ? w : d)}</div>
        <div class="row"><div class="grow">${along ? "Depth" : "Width"}</div>${stepper("ad", along ? d : w)}</div>
      </div>
      <div class="btn-row"><button class="bt prominent" id="doAttach">${icon("plus")} Add ${KINDS.find(k => k[0] === kind)[1].toLowerCase()}</button></div>`, { peek: true });
    $$("[data-k]", body).forEach(b => b.onclick = () => { kind = b.dataset.k; [w, d] = DEFAULT_SIZE[kind];
      if (kind === "balcony" || kind === "hall") { if (along) w = s.w; else d = s.d; } draw(); });
    wireStepper(body, "aw", v => { if (along) w = v; else d = v; });
    wireStepper(body, "ad", v => { if (along) d = v; else w = v; });
    $("#doAttach", body).onclick = () => {
      snapshot();
      const ns = attach(s, wall, w, d, kind, uid("s"), uid("o"));
      f.spaces.push(ns); haptic();
      const clash = overlaps(f, ns);
      S.sel = ns.id; plan.select(ns.id); changed(); inspector();
      if (clash.length) toast(`Overlaps ${clash.map(c => c.name).join(", ")}: drag it into place`);
    };
  };
  draw();
}

function stepper(id, v, unit = "m") {
  return `<span class="stepper" data-step="${id}"><button data-d="-1" aria-label="less">−</button><span>${v.toFixed(unit === "m" ? 2 : 1)}${unit ? " " + unit : ""}</span><button data-d="1" aria-label="more">+</button></span>`;
}
function wireStepper(root, id, set, { step = 0.1, min = 0.6, max = 40, unit = "m" } = {}) {
  const el = $(`[data-step="${id}"]`, root); if (!el) return;
  let v = parseFloat($("span", el).textContent);
  const apply = dv => { v = clamp(Math.round((v + dv * step) * 100) / 100, min, max); $("span", el).textContent = v.toFixed(unit === "m" ? 2 : 1) + (unit ? " " + unit : ""); set(v); };
  $$("button", el).forEach(b => {
    let t, iv;
    b.onpointerdown = e => { e.preventDefault(); apply(+b.dataset.d); haptic(4); t = setTimeout(() => { iv = setInterval(() => apply(+b.dataset.d), 70); }, 380); };
    b.onpointerup = b.onpointerleave = b.onpointercancel = () => { clearTimeout(t); clearInterval(iv); };
  });
}

let inspWall = "n";
function inspector() {
  const { f, s } = spaceOf(S.sel); if (!s) return closeSheet();
  const fixtures = S.house.fixtures.filter(x => x.space === s.id);
  const wallLen = w => (w === "n" || w === "s" || w === "c") ? s.w : s.d;
  const ops = (s.openings || []).filter(o => o.wall === inspWall);
  const bulbsHere = fixtures.filter(x => x.wall === inspWall);
  const clash = overlaps(f, s);
  const body = openSheet(`<div class="inspector">
    <div class="sheet-head"><div class="grow"><input id="iName" value="${esc(s.name)}" maxlength="40" style="background:none;border:0;outline:none;font-size:22px;font-weight:700;width:100%;letter-spacing:-.02em"/>
      <div class="meta">${esc(f.name)} · ${s.w.toFixed(2)} × ${s.d.toFixed(2)} m</div></div>
      <button class="bt round" id="iClose" aria-label="Done">${icon("close")}</button></div>
    <div class="kinds">${KINDS.map(([k, n]) => `<button data-kind="${k}" class="${k === s.kind ? "on" : ""}">${n}</button>`).join("")}</div>
    ${clash.length ? `<div class="warnline">Overlaps ${clash.map(c => esc(c.name)).join(", ")}</div>` : ""}
    <div class="list" style="margin-top:14px">
      <div class="row"><div class="grow">Width</div>${stepper("w", s.w)}</div>
      <div class="row"><div class="grow">Depth</div>${stepper("d", s.d)}</div>
      ${s.kind === "stairs" ? `<div class="row"><div class="grow">Goes up to the</div><div class="kinds">${["n", "e", "s", "w"].map(w => `<button data-dir="${w}" class="${s.dir === w ? "on" : ""}">${w.toUpperCase()}</button>`).join("")}</div></div>` : ""}
    </div>
    ${s.kind === "stairs" ? "" : `
    <div class="caps" style="margin:20px 6px 8px">Walls</div>
    <div class="compass">${["n", "e", "s", "w"].map(w => `<button data-wall="${w}" class="${w === inspWall ? "on" : ""}">${WALL_NAMES[w]}</button>`).join("")}</div>
    <div class="list">
      ${ops.map(o => `<div class="row" style="flex-wrap:wrap">${icon(o.kind === "window" ? "window" : "door")}<div class="grow"><div class="t">${o.kind === "window" ? "Window" : o.kind === "arch" ? "Opening" : "Door"} · ${o.width.toFixed(1)} m</div></div>
          <button class="bt round" data-delop="${o.id}" aria-label="Remove">${icon("trash")}</button>
          <input type="range" class="line" min="0" max="${Math.max(0, wallLen(inspWall) - o.width).toFixed(2)}" step="0.05" value="${o.at}" data-opat="${o.id}" style="flex-basis:100%"></div>`).join("")}
      ${bulbsHere.map(x => fixtureRow(x, wallLen(inspWall))).join("")}
      <div class="row" style="gap:8px;flex-wrap:wrap">
        <button class="bt" data-addop="door" style="height:38px">${icon("door")} Door</button>
        <button class="bt" data-addop="window" style="height:38px">${icon("window")} Window</button>
        <button class="bt" data-addop="arch" style="height:38px">Opening</button>
        <button class="bt" data-addbulb="${inspWall}" style="height:38px">${icon("bulb")} Bulb</button>
        <button class="bt" data-attach="${inspWall}" style="height:38px">${icon("plus")} Room here</button>
      </div>
    </div>
    <div class="caps" style="margin:20px 6px 8px">Ceiling</div>
    <div class="list">${fixtures.filter(x => x.wall === "c").map(x => fixtureRow(x, s.w)).join("")}
      <button class="row btn" data-addbulb="c">${icon("bulb")}<div class="grow">Hang a bulb from the ceiling</div>${icon("plus", "chev")}</button></div>`}
    <div class="btn-row">${fixtures.length ? `<button class="bt" id="iLights">${icon("bulb")} Control lights</button>` : ""}
      <button class="bt danger" id="iDel">${icon("trash")} Delete</button></div>
  </div>`, { peek: true, onClose: () => { if (S.sel) { S.sel = null; plan?.select(null); view3d?.setSelected(null); } } });

  const mutate = fn => { snapshot(); fn(); changed(); };
  const name = $("#iName", body);
  name.onchange = () => mutate(() => { s.name = name.value.trim() || niceName(s.kind); });
  $("#iClose", body).onclick = () => closeSheet();
  $$("[data-kind]", body).forEach(b => b.onclick = () => mutate(() => {
    const wasDefault = s.name === niceName(s.kind);
    s.kind = b.dataset.kind; if (wasDefault) s.name = niceName(s.kind);
    if (s.kind === "stairs") { s.dir = s.dir || "n"; s.openings = []; } else delete s.dir;
    inspector();
  }));
  wireStepper(body, "w", v => mutate(() => { s.w = v; clampOps(s); }));
  wireStepper(body, "d", v => mutate(() => { s.d = v; clampOps(s); }));
  $$("[data-dir]", body).forEach(b => b.onclick = () => mutate(() => { s.dir = b.dataset.dir; inspector(); }));
  $$("[data-wall]", body).forEach(b => b.onclick = () => { inspWall = b.dataset.wall; inspector(); });
  $$("[data-delop]", body).forEach(b => b.onclick = () => mutate(() => { s.openings = s.openings.filter(o => o.id !== b.dataset.delop); inspector(); }));
  $$("[data-opat]", body).forEach(r => { r.onpointerdown = () => snapshot(); r.oninput = () => { const o = s.openings.find(x => x.id === r.dataset.opat); o.at = +r.value; S.dirty = true; plan.render(); view3d?.setHouse(S.house); }; r.onchange = () => changed(); });
  $$("[data-addop]", body).forEach(b => b.onclick = () => mutate(() => {
    const k = b.dataset.addop, len = wallLen(inspWall), width = Math.min(k === "window" ? 1.2 : k === "arch" ? 1.2 : 0.9, len - 0.2);
    s.openings.push({ id: uid("o"), wall: inspWall, kind: k, at: snap((len - width) / 2), width, height: k === "window" ? 1.2 : 2.1, sill: k === "window" ? 0.9 : 0 });
    inspector();
  }));
  $$("[data-attach]", body).forEach(b => b.onclick = () => attachChooser(s.id, b.dataset.attach));
  $$("[data-addbulb]", body).forEach(b => b.onclick = () => placeBulb(s, b.dataset.addbulb));
  $$("[data-fxat]", body).forEach(r => { r.onpointerdown = () => snapshot(); r.oninput = () => { const x = S.house.fixtures.find(q => q.id === r.dataset.fxat); x.at = +r.value; plan.render(); view3d?.setHouse(S.house); }; r.onchange = () => changed(); });
  $$("[data-fxh]", body).forEach(r => { r.onpointerdown = () => snapshot(); r.oninput = () => { const x = S.house.fixtures.find(q => q.id === r.dataset.fxh); x.h = +r.value; view3d?.setHouse(S.house); }; r.onchange = () => changed(); });
  $$("[data-fxdel]", body).forEach(b => b.onclick = () => mutate(() => { S.house.fixtures = S.house.fixtures.filter(x => x.id !== b.dataset.fxdel); inspector(); }));
  $("#iLights", body)?.addEventListener("click", () => openSpace(s.id));
  $("#iDel", body).onclick = () => {
    if (!confirm(`Delete ${s.name}? Its bulbs go back to "Not placed".`)) return;
    mutate(() => { f.spaces = f.spaces.filter(x => x.id !== s.id); S.house.fixtures = S.house.fixtures.filter(x => x.space !== s.id); });
    S.sel = null; closeSheet(); renderBuild();
  };
}
function clampOps(s) {
  for (const o of s.openings || []) { const len = (o.wall === "n" || o.wall === "s") ? s.w : s.d; o.width = Math.min(o.width, len - 0.1); o.at = clamp(o.at, 0, Math.max(0, len - o.width)); }
  for (const x of S.house.fixtures) if (x.space === s.id) {
    const len = (x.wall === "n" || x.wall === "s" || x.wall === "c") ? s.w : s.d; x.at = clamp(x.at, 0, len);
    if (x.wall === "c" && x.at2 != null) x.at2 = clamp(x.at2, 0, s.d);
  }
}
function fixtureRow(x, len) {
  const b = S.status.bulbs.find(q => q.id === x.bulb), on = b?.state.state === "ON", f = spaceOf(x.space).f;
  return `<div class="row" style="flex-wrap:wrap"><span style="width:14px;height:14px;border-radius:50%;background:${on ? css(colourOf(b.state)) : "var(--text-3)"};box-shadow:${on ? "0 0 10px " + css(colourOf(b.state)) : "none"}"></span>
    <div class="grow"><div class="t">${esc(b?.name || "Empty socket")}</div></div><button class="bt round" data-fxdel="${x.id}" aria-label="Remove">${icon("trash")}</button>
    <div style="flex-basis:100%;display:grid;grid-template-columns:62px 1fr;align-items:center;font-size:13px;color:var(--text-2)">
      <span>Along</span><input type="range" class="line" min="0" max="${len.toFixed(2)}" step="0.05" value="${x.at}" data-fxat="${x.id}">
      ${x.wall === "c" ? "" : `<span>Height</span><input type="range" class="line" min="0.3" max="${(f?.height || 3) - 0.2}" step="0.05" value="${x.h}" data-fxh="${x.id}">`}</div></div>`;
}
function placeBulb(s, wall) {
  const placed = new Set(S.house.fixtures.map(x => x.bulb));
  const bulbs = [...S.status.bulbs].sort((a, b) => placed.has(a.id) - placed.has(b.id));
  const body = openSheet(`<div class="sheet-head"><div class="grow"><h3>Which bulb?</h3><div class="meta">${wall === "c" ? "On the ceiling" : WALL_NAMES[wall] + " wall"} of ${esc(s.name)}</div></div>
      <button class="bt round" id="pBack" aria-label="Back">${icon("back")}</button></div>
    <div class="list">${bulbs.map(b => `<button class="row btn" data-pb="${b.id}">${icon("bulb")}<div class="grow"><div class="t">${esc(b.name)}</div>
      <div class="s">${placed.has(b.id) ? "Now in " + esc(b.room) + " · moves here" : "Not placed"}</div></div>${icon("chevron", "chev")}</button>`).join("")}
      <button class="row btn" id="pNew">${icon("plus")}<div class="grow"><div class="t">Add a new bulb</div><div class="s">Scan for it now</div></div></button></div>`, { peek: true });
  $("#pBack", body).onclick = inspector;
  $("#pNew", body).onclick = addBulbFlow;
  $$("[data-pb]", body).forEach(r => r.onclick = () => {
    snapshot();
    S.house.fixtures = S.house.fixtures.filter(x => x.bulb !== r.dataset.pb);
    const f = spaceOf(s.id).f, len = (wall === "n" || wall === "s" || wall === "c") ? s.w : s.d;
    S.house.fixtures.push({ id: uid("x"), bulb: r.dataset.pb, floor: f.id, space: s.id, wall, at: snap(len / 2), at2: wall === "c" ? snap(s.d / 2) : null, h: wall === "c" ? f.height - 0.2 : 1.8 });
    if (wall !== "c") inspWall = wall;
    changed(); inspector();
  });
}

function floorsSheet() {
  const floors = [...S.house.floors].sort((a, b) => a.level - b.level);
  const body = openSheet(`<div class="sheet-head"><div class="grow"><h3>Floors</h3><div class="meta">Bottom to top</div></div></div>
    <div class="list">${floors.slice().reverse().map(f => `<div class="row"><input class="left" data-fname="${f.id}" value="${esc(f.name)}" maxlength="40" style="flex:1;background:none;border:0;outline:none">
      ${stepper("h_" + f.id, f.height)}${floors.length > 1 ? `<button class="bt round" data-fdel="${f.id}" aria-label="Delete floor">${icon("trash")}</button>` : ""}</div>`).join("")}</div>
    <div style="font-size:13px;color:var(--text-2);margin:8px 8px 0">The number is the ceiling height.</div>
    <div class="btn-row"><button class="bt" id="fBelow">${icon("plus")} Floor below</button><button class="bt prominent" id="fAbove">${icon("plus")} Floor above</button></div>`);
  const mutate = fn => { snapshot(); fn(); changed(); };
  $$("[data-fname]", body).forEach(i => i.onchange = () => mutate(() => { S.house.floors.find(f => f.id === i.dataset.fname).name = i.value.trim() || "Floor"; renderBuild(); }));
  for (const f of floors) wireStepper(body, "h_" + f.id, v => mutate(() => { f.height = v; }), { min: 2.2, max: 6 });
  $$("[data-fdel]", body).forEach(b => b.onclick = () => {
    const f = S.house.floors.find(x => x.id === b.dataset.fdel);
    if (!confirm(`Delete ${f.name} and its ${f.spaces.length} rooms?`)) return;
    mutate(() => { S.house.floors = S.house.floors.filter(x => x.id !== f.id); S.house.fixtures = S.house.fixtures.filter(x => x.floor !== f.id); });
    S.buildFloor = S.house.floors[0].id; closeSheet(); renderBuild();
  });
  const add = above => mutate(() => {
    const lv = above ? Math.max(...floors.map(f => f.level)) + 1 : Math.min(...floors.map(f => f.level)) - 1;
    const names = { "-1": "Basement", 0: "Ground floor", 1: "First floor", 2: "Second floor", 3: "Third floor" };
    const nf = { id: uid("f"), name: names[lv] || `Floor ${lv}`, level: lv, height: 2.9, spaces: [] };
    S.house.floors.push(nf); S.buildFloor = nf.id; S.sel = null;
    closeSheet(); renderBuild();
  });
  $("#fAbove", body).onclick = () => add(true);
  $("#fBelow", body).onclick = () => add(false);
}

// ---------------------------------------------------------------- Settings
function renderSettings() {
  const v = $("#view"); v.className = "view"; v.dataset.tab = "settings";
  const st = S.status, bulbs = st.bulbs;
  const acc = accentSetting(), custom = customAccent();
  v.innerHTML = `<div class="wrap"><div class="large-title"><div><h1>Settings</h1></div></div>
    ${st.demo ? `<div class="note">Demo mode: pretend bulbs and an example house. Nothing here touches real lights.</div>` : ""}
    <div class="caps">Appearance</div>
    <div class="list">
      <div class="row"><span class="sico" style="--ic:#5856d6">${icon("contrast")}</span><div class="grow">Theme</div>
        <div class="seg" style="width:198px;flex:none">${[["system", "System"], ["light", "Light"], ["dark", "Dark"]].map(([k, n]) =>
          `<button class="${themeSetting() === k ? "on" : ""}" data-theme-set="${k}">${n}</button>`).join("")}</div></div>
      <div class="row" style="padding-bottom:4px"><span class="sico" style="--ic:#ff2d55">${icon("palette")}</span><div class="grow">Accent</div><div class="val">${acc === "custom" ? "Custom" : (ACCENTS.find(a => a[0] === acc) || ACCENTS[0])[1]}</div></div>
      <div class="accents">${ACCENTS.map(([k, n, h]) => `<button class="${acc === k ? "on" : ""}" style="background:${h}" data-acc="${k}" aria-label="${n}"></button>`).join("")}
        <label class="${acc === "custom" ? "on" : ""}" aria-label="Custom colour" title="Custom colour"><input type="color" id="accCustom" value="${custom}"></label></div>
    </div>
    <div class="caps">Bulbs</div>
    <div class="list">${bulbs.map(b => `<button class="row btn" data-eb="${b.id}">${icon("bulb")}<div class="grow"><div class="t">${esc(b.name)}</div>
        <div class="s">${esc(b.room)} · ${b.connected ? "connected" : "not reachable"}${b.driver === "mock" ? " · pretend" : b.driver === "google" ? " · via Google" : ""}</div></div>${icon("chevron", "chev")}</button>`).join("")}
      <button class="row btn" id="sAdd"><span class="sico" style="--ic:#34c759">${icon("plus")}</span><div class="grow">Add bulb</div></button></div>
    <div class="caps">Home</div>
    <div class="list"><button class="row btn" id="sBuild"><span class="sico" style="--ic:#5ac8fa">${icon("build")}</span>
      <div class="grow"><div class="t">House plan</div><div class="s">Floors, rooms and where each bulb sits</div></div>${icon("chevron", "chev")}</button>
      <button class="row btn" id="sSched"><span class="sico" style="--ic:#ff9500">${icon("clock")}</span>
      <div class="grow"><div class="t">Schedules & Away</div><div class="s">${schedulesSummary()}</div></div>${icon("chevron", "chev")}</button>
      <button class="row btn" id="sGoogle"><span class="sico" style="--ic:#4285f4">${icon("link")}</span>
      <div class="grow"><div class="t">Google Home</div><div class="s">${st.google?.linked ? (st.google.ok === false ? "Linked, not working" : "Linked") : "For lights only Google can reach"}</div></div>${icon("chevron", "chev")}</button></div>
    <div class="caps">Frame</div>
    <div class="list">
      <div class="row"><div class="grow">Server</div><div class="val">${location.host}</div></div>
      <div class="row"><div class="grow">Version</div><div class="val">${st.server ?? "?"}</div></div>
      ${st.who ? `<div class="row"><div class="grow">Signed in</div><div class="val">${esc(st.who)}</div></div>` : ""}
      <div class="row"><div class="grow">New bulbs use</div><div class="val">${st.default_driver === "template" ? "Real Bluetooth" : "Pretend bulbs"}</div></div>
      <div class="row"><div class="grow">Bulb protocol</div><div class="val" style="color:${st.profile_ready ? "var(--green)" : "var(--orange, #ff9f0a)"}">${st.profile_ready ? "Ready" : "Not mapped yet"}</div></div>
    </div>
    <div class="caps">This phone</div>
    <div class="list"><div class="row"><div class="grow">Install</div><div class="val" style="font-size:14px">Share › Add to Home Screen</div></div></div>
    <div style="text-align:center;color:var(--text-3);font-size:13px;margin:28px 0">Room Lights · Android and iPhone apps from GitHub Releases</div></div>`;
  $$("[data-eb]", v).forEach(r => r.onclick = () => editBulb(bulbs.find(b => b.id === r.dataset.eb)));
  $("#sAdd").onclick = addBulbFlow;
  $("#sSched").onclick = openSchedules;
  $("#sBuild").onclick = () => go("build");
  $("#sGoogle").onclick = openGoogle;
  $$("[data-theme-set]", v).forEach(b => b.onclick = () => { haptic(); setTheme(b.dataset.themeSet); renderSettings(); });
  $$("[data-acc]", v).forEach(b => b.onclick = () => { haptic(); setAccent(b.dataset.acc); renderSettings(); });
  $("#accCustom").oninput = e => setAccent("custom", e.target.value);
  $("#accCustom").onchange = () => renderSettings();
}

// ---------------------------------------------------------------- Schedules & Away
const DAY_NAMES = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];

function daysLabel(days) {
  if (!days || !days.length) return "Every day";
  const set = days.join(",");
  if (set === "0,1,2,3,4") return "Weekdays";
  if (set === "5,6") return "Weekends";
  return days.map(d => DAY_NAMES[d]).join(" ");
}
function targetName(t) {
  if (!t || t.kind === "all") return "All lights";
  if (t.kind === "group") return (S.status.groups.find(g => g.id === t.id) || {}).name || "Group";
  if (t.kind === "bulb") return (S.status.bulbs.find(b => b.id === t.id) || {}).name || "Bulb";
  return t.kind;
}
function actionLabel(a) {
  if (!a || a.state === "OFF") return "Turn off";
  const bits = [];
  if (a.effect) bits.push(a.effect);
  if (a.brightness) bits.push(`${Math.round(a.brightness / 2.55)}%`);
  return "Turn on" + (bits.length ? ` · ${bits.join(" · ")}` : "");
}
function schedulesSummary() {
  const n = (S.status.schedules || []).filter(s => s.enabled).length;
  const away = S.status.away && S.status.away.enabled;
  if (away) return n ? `Away on · ${n} schedule${n > 1 ? "s" : ""}` : "Away mode on";
  return n ? `${n} schedule${n > 1 ? "s" : ""}` : "Off";
}

function openSchedules() {
  const scheds = S.status.schedules || [];
  const away = S.status.away || { enabled: false, start: "18:30", end: "23:00" };
  const body = openSheet(`<div class="sheet-head"><div class="grow"><h3>Schedules & Away</h3><div class="meta">Let the lights run themselves</div></div></div>
    <div class="list">
      <div class="row"><span class="sico" style="--ic:#5e5ce6">${icon("moon")}</span>
        <div class="grow"><div class="t">Away mode</div><div class="s">Light rooms at random while you're out</div></div>
        <button class="switch ${away.enabled ? "on" : ""}" id="awayTog" aria-label="Away mode"></button></div>
      ${away.enabled ? `<div class="row"><div class="grow">From</div><input type="time" class="tinput" id="awayStart" value="${away.start}"></div>
      <div class="row"><div class="grow">Until</div><input type="time" class="tinput" id="awayEnd" value="${away.end}"></div>` : ""}
    </div>
    <div class="caps" style="margin-top:18px">Schedules</div>
    <div class="list" id="schedList">${scheds.length ? scheds.map(s => `
      <div class="row"><button class="switch sm ${s.enabled ? "on" : ""}" data-sen="${s.id}" aria-label="${esc(s.name)}"></button>
        <button class="grow btn" data-se="${s.id}" style="text-align:left;background:none">
          <div class="t">${esc(s.name)} · ${s.time}</div>
          <div class="s">${daysLabel(s.days)} · ${esc(targetName(s.target))} · ${esc(actionLabel(s.action))}</div></button></div>`).join("")
      : `<div class="row"><div class="grow s" style="color:var(--text-2)">No schedules yet</div></div>`}
    </div>
    <div class="btn-row"><button class="bt prominent" id="schAdd">${icon("plus")} Add schedule</button></div>`);

  const saveAway = async (patch) => {
    try {
      const cur = S.status.away || { start: "18:30", end: "23:00" };
      await api("PUT", "/api/away", { enabled: cur.enabled, start: cur.start, end: cur.end,
        target: { kind: "all" }, ...patch });
      await refresh(); openSchedules();
    } catch (e) { toast(e.message); }
  };
  $("#awayTog", body).onclick = () => { haptic(); saveAway({ enabled: !away.enabled }); };
  $("#awayStart", body)?.addEventListener("change", e => saveAway({ start: e.target.value }));
  $("#awayEnd", body)?.addEventListener("change", e => saveAway({ end: e.target.value }));
  $$("[data-sen]", body).forEach(t => t.onclick = async () => {
    haptic();
    const s = scheds.find(x => x.id === t.dataset.sen);
    try { await api("PATCH", `/api/schedules/${s.id}`, { enabled: !s.enabled }); await refresh(); openSchedules(); }
    catch (e) { toast(e.message); }
  });
  $$("[data-se]", body).forEach(r => r.onclick = () => scheduleEditor(scheds.find(x => x.id === r.dataset.se)));
  $("#schAdd", body).onclick = () => scheduleEditor(null);
}

function scheduleEditor(sc) {
  const a = sc?.action || { state: "ON", brightness: 180 };
  const chosen = new Set(sc?.days || []);
  const tval = !sc || sc.target.kind === "all" ? "all" : `${sc.target.kind}:${sc.target.id}`;
  const isOn = (a.state || "ON") !== "OFF";
  const bri = Math.round((a.brightness || 180) / 2.55);
  const targetOpts = [`<option value="all"${tval === "all" ? " selected" : ""}>All lights</option>`]
    .concat(S.status.groups.map(g => `<option value="group:${g.id}"${tval === `group:${g.id}` ? " selected" : ""}>${esc(g.name)}</option>`))
    .concat(S.status.bulbs.map(b => `<option value="bulb:${b.id}"${tval === `bulb:${b.id}` ? " selected" : ""}>${esc(b.name)} (${esc(b.room)})</option>`)).join("");
  const sceneOpts = [`<option value="">White / keep</option>`]
    .concat((S.status.scenes || []).map(s => `<option value="${esc(s.name)}"${a.effect === s.name ? " selected" : ""}>${esc(s.name)}</option>`)).join("");

  const body = openSheet(`<div class="sheet-head"><div class="grow"><h3>${sc ? "Edit schedule" : "New schedule"}</h3><div class="meta">What happens, and when</div></div></div>
    <label class="field"><span>Name</span><input id="scName" value="${esc(sc?.name || "")}" placeholder="Lights off, Wake up…" maxlength="40"></label>
    <label class="field"><span>Time</span><input type="time" class="tinput" id="scTime" value="${sc?.time || "22:00"}"></label>
    <div class="caps" style="margin:14px 6px 8px">Days</div>
    <div class="days" id="scDays">${DAY_NAMES.map((n, i) => `<button class="chip ${chosen.has(i) ? "on" : ""}" data-day="${i}">${n}</button>`).join("")}
      <span class="hint" id="scDaysHint">${chosen.size ? "" : "Every day"}</span></div>
    <label class="field"><span>Control</span><select id="scTarget">${targetOpts}</select></label>
    <div class="caps" style="margin:14px 6px 8px">Action</div>
    <div class="seg" id="scAct"><button class="${isOn ? "on" : ""}" data-act="on">Turn on</button><button class="${isOn ? "" : "on"}" data-act="off">Turn off</button></div>
    <div id="scOnOpts" style="${isOn ? "" : "display:none"}">
      <label class="field"><span>Scene</span><select id="scScene">${sceneOpts}</select></label>
      <label class="field"><span>Brightness</span><input type="range" min="1" max="100" id="scBri" value="${bri}"></label>
    </div>
    <div class="btn-row"><button class="bt prominent" id="scSave">${sc ? "Save" : "Add schedule"}</button></div>
    ${sc ? `<div class="btn-row"><button class="bt danger" id="scDel">${icon("trash")} Delete</button></div>` : ""}`);

  let act = isOn ? "on" : "off";
  $$("[data-day]", body).forEach(b => b.onclick = () => {
    const d = +b.dataset.day; chosen.has(d) ? chosen.delete(d) : chosen.add(d);
    b.classList.toggle("on", chosen.has(d)); $("#scDaysHint", body).textContent = chosen.size ? "" : "Every day";
  });
  $$("[data-act]", body).forEach(b => b.onclick = () => {
    act = b.dataset.act; $$("[data-act]", body).forEach(x => x.classList.toggle("on", x === b));
    $("#scOnOpts", body).style.display = act === "on" ? "" : "none";
  });
  $("#scSave", body).onclick = async () => {
    const tv = $("#scTarget", body).value;
    const target = tv === "all" ? { kind: "all" } : { kind: tv.split(":")[0], id: tv.split(":")[1] };
    let action;
    if (act === "off") action = { state: "OFF" };
    else {
      action = { state: "ON", brightness: Math.max(1, Math.round($("#scBri", body).value * 2.55)) };
      const sv = $("#scScene", body).value; if (sv) action.effect = sv;
    }
    const payload = { name: $("#scName", body).value.trim() || "Schedule", time: $("#scTime", body).value,
      days: [...chosen].sort((x, y) => x - y), target, action };
    try {
      sc ? await api("PATCH", `/api/schedules/${sc.id}`, payload) : await api("POST", "/api/schedules", payload);
      await refresh(); openSchedules(); toast(sc ? "Saved" : "Schedule added");
    } catch (e) { toast(e.message); }
  };
  $("#scDel", body)?.addEventListener("click", async () => {
    if (!confirm(`Delete "${sc.name}"?`)) return;
    try { await api("DELETE", `/api/schedules/${sc.id}`); await refresh(); openSchedules(); } catch (e) { toast(e.message); }
  });
}

// ---------------------------------------------------------------- start
initSheet();
tabbar();
// the 3D house and the plan repaint for light / dark and the accent
addEventListener("themechange", () => { view3d?.setTheme(isDark()); plan?.render(); ambient(); });
window.addEventListener("resize", moveBubble);
render();
refresh();
setInterval(() => { if (!document.hidden) refresh(); }, 2500);
document.addEventListener("visibilitychange", () => { if (!document.hidden) refresh(); });
if ("serviceWorker" in navigator) navigator.serviceWorker.register("/sw.js").catch(() => {});
