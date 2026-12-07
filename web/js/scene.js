// The 3D house (three.js). Used by Home (tap a bulb or a room) and Build's 3D mode.
import * as THREE from "three";
import { OrbitControls } from "../vendor/OrbitControls.js";
import { build } from "./geometry.js";
import { colourOf } from "./ui.js";

const KIND_FLOOR = { room: 0x6b5a4a, hall: 0x5a5550, kitchen: 0x4f5a5e, bath: 0x4d6170, stairs: 0x5c5248, balcony: 0x55585c };
const MAX_LIGHTS = 10;

export class HouseView {
  constructor(host, { onPick } = {}) {
    this.host = host;
    this.onPick = onPick;
    this.floorFilter = null;   // show floors up to this one (null = all)
    this.selected = null;      // highlighted space id
    this.bulbState = {};       // bulb id -> state
    this.renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true, powerPreference: "high-performance" });
    this.renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
    this.renderer.outputColorSpace = THREE.SRGBColorSpace;
    this.renderer.toneMapping = THREE.ACESFilmicToneMapping;
    this.renderer.toneMappingExposure = 1.15;
    this.scene = new THREE.Scene();
    this.scene.fog = new THREE.Fog(0x050608, 30, 70);
    this.camera = new THREE.PerspectiveCamera(42, 1, 0.1, 200);
    this.controls = new OrbitControls(this.camera, this.renderer.domElement);
    Object.assign(this.controls, { enableDamping: true, dampingFactor: 0.08, maxPolarAngle: Math.PI * 0.47, minDistance: 4, maxDistance: 45,
                                   screenSpacePanning: true, rotateSpeed: 0.7 });
    this.hemi = new THREE.HemisphereLight(0xc8d8ff, 0x2a2016, 1.15); this.scene.add(this.hemi);
    this.sun = new THREE.DirectionalLight(0xfff0dc, 1.1); this.sun.position.set(-8, 16, 10); this.scene.add(this.sun);
    const fill = new THREE.DirectionalLight(0x9fb8ff, 0.35); fill.position.set(10, 8, -12); this.scene.add(fill);
    // ground
    this.ground = new THREE.Mesh(new THREE.CircleGeometry(60, 64), new THREE.MeshStandardMaterial({ color: 0x0b0d10, roughness: 1 }));
    this.ground.rotation.x = -Math.PI / 2; this.ground.position.y = -0.12; this.scene.add(this.ground);
    this.grid = null;
    this.root = new THREE.Group(); this.scene.add(this.root);
    this.mats = {
      wall: new THREE.MeshStandardMaterial({ color: 0xf2ece2, roughness: 0.9 }),
      rail: new THREE.MeshStandardMaterial({ color: 0xa8b0b8, roughness: 0.6, metalness: 0.3 }),
      glass: new THREE.MeshPhysicalMaterial({ color: 0x9fd2ff, roughness: 0.05, transmission: 0.6, transparent: true, opacity: 0.35 }),
      step: new THREE.MeshStandardMaterial({ color: 0xcfc6b8, roughness: 0.8 }),
      sel: new THREE.MeshStandardMaterial({ color: 0xffd60a, emissive: 0x6a5500, roughness: 0.6 }),
    };
    this.unit = new THREE.BoxGeometry(1, 1, 1);
    this.sphere = new THREE.SphereGeometry(0.11, 24, 16);
    this.halo = this.makeHalo();
    host.appendChild(this.renderer.domElement);
    this.labelsEl = document.createElement("div"); this.labelsEl.className = "labels"; host.appendChild(this.labelsEl);
    this.ray = new THREE.Raycaster();
    this.ro = new ResizeObserver(() => this.resize()); this.ro.observe(host);
    this.bindPick();
    this.running = false;
    this.fitted = false;
    this.resize();
  }

  makeHalo() {
    const c = document.createElement("canvas"); c.width = c.height = 128;
    const g = c.getContext("2d"), grd = g.createRadialGradient(64, 64, 0, 64, 64, 64);
    grd.addColorStop(0, "rgba(255,255,255,1)"); grd.addColorStop(0.25, "rgba(255,255,255,.45)"); grd.addColorStop(1, "rgba(255,255,255,0)");
    g.fillStyle = grd; g.fillRect(0, 0, 128, 128);
    const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace; return t;
  }

  /** Light: a pale studio floor and brighter daylight. Dark: night, so the bulbs carry the room. */
  setTheme(dark) {
    this.dark = dark;
    if (this.grid) this.scene.remove(this.grid);
    this.grid = new THREE.GridHelper(80, 80, dark ? 0x1c2128 : 0xc9ccd3, dark ? 0x12161b : 0xdcdfe5);
    this.grid.position.y = -0.11; this.scene.add(this.grid);
    this.ground.material.color.set(dark ? 0x0b0d10 : 0xe9ebf0);
    this.scene.fog.color.set(dark ? 0x000000 : 0xf2f2f7);
    this.hemi.intensity = dark ? 1.15 : 2.1;
    this.hemi.groundColor.set(dark ? 0x2a2016 : 0x8a8478);
    this.sun.intensity = dark ? 1.1 : 1.9;
    this.renderer.toneMappingExposure = dark ? 1.15 : 1.0;
    this.lightBoost = dark ? 1 : 0.55;
    this.updateBulbs();
  }

  attach(host) {
    if (host === this.host) return;
    this.host = host; host.appendChild(this.renderer.domElement); host.appendChild(this.labelsEl);
    this.ro.disconnect(); this.ro.observe(host); this.resize();
  }

  resize() {
    const w = this.host.clientWidth || 1, h = this.host.clientHeight || 1;
    this.renderer.setSize(w, h, false); this.camera.aspect = w / h; this.camera.updateProjectionMatrix();
  }

  setHouse(house) {
    this.house = house;
    this.geo = build(house);
    this.rebuild();
    if (!this.fitted) { this.fit(); this.fitted = true; }
  }

  setBulbs(bulbs) {
    this.bulbState = Object.fromEntries(bulbs.map(b => [b.id, b]));
    this.updateBulbs();
  }

  setFloor(fid) { this.floorFilter = fid; this.rebuild(); }
  setSelected(sid) { this.selected = sid; this.rebuild(); }

  visibleFloors() {
    const floors = [...this.house.floors].sort((a, b) => a.level - b.level);
    if (!this.floorFilter) return new Set(floors.map(f => f.id));
    const i = floors.findIndex(f => f.id === this.floorFilter);
    return new Set(floors.slice(0, i + 1).map(f => f.id));
  }

  rebuild() {
    if (!this.geo) return;
    this.root.clear();
    this.bulbMeshes = []; this.pickables = []; this.lights = [];
    const vis = this.visibleFloors(), kinds = {};
    for (const f of this.house.floors) for (const s of f.spaces) kinds[s.id] = s.kind;
    const top = this.floorFilter;
    for (const b of this.geo.boxes) {
      if (!vis.has(b.f)) continue;
      let mat;
      if (b.k === "slab") mat = this.slabMat(kinds[b.s], b.s === this.selected);
      else if (b.k === "wall" && b.s === this.selected) mat = this.mats.sel;
      else mat = this.mats[b.k] || this.mats.wall;
      // on a lower floor while a higher one is visible, walls stay; when a floor is "on top", cut its walls lower so you see in
      const m = new THREE.Mesh(this.unit, mat);
      m.position.set(...b.c); m.scale.set(...b.z);
      if ((b.k === "wall" || b.k === "glass") && (top ? b.f === top : this.isTopFloor(b.f))) {
        // dollhouse cut: show the topmost visible floor's walls at 55% height so rooms stay readable from above
        const floor = this.house.floors.find(f => f.id === b.f), e = this.geo.boxes.find(x => x.k === "slab" && x.f === b.f);
        const base = e ? e.c[1] + e.z[1] / 2 : 0, cut = base + floor.height * 0.55;
        const y0 = b.c[1] - b.z[1] / 2, y1 = Math.min(b.c[1] + b.z[1] / 2, cut);
        if (y1 - y0 < 0.02) continue;
        m.scale.y = y1 - y0; m.position.y = (y0 + y1) / 2;
      }
      m.userData = { space: b.s, floor: b.f };
      this.root.add(m);
      if (b.k === "slab" || b.k === "wall" || b.k === "step") this.pickables.push(m);
    }
    for (const bl of this.geo.bulbs) {
      if (!vis.has(bl.f)) continue;
      const g = new THREE.Group(); g.position.set(...bl.p);
      const core = new THREE.Mesh(this.sphere, new THREE.MeshStandardMaterial({ color: 0x444444, emissive: 0x000000, roughness: 0.4 }));
      const halo = new THREE.Sprite(new THREE.SpriteMaterial({ map: this.halo, transparent: true, depthWrite: false, blending: THREE.AdditiveBlending, opacity: 0 }));
      halo.scale.set(1.3, 1.3, 1);
      g.add(core, halo);
      g.userData = { bulb: bl.bulb, fixture: bl.fixture, space: bl.s, core, halo };
      core.userData = g.userData;
      this.root.add(g);
      this.bulbMeshes.push(g);
    }
    this.updateBulbs();
    this.labels();
  }

  isTopFloor(fid) {
    const floors = [...this.house.floors].sort((a, b) => a.level - b.level);
    return floors.length && floors[floors.length - 1].id === fid;
  }

  slabMat(kind, sel) {
    const key = "slab_" + kind + (sel ? "_s" : "");
    if (!this.mats[key]) this.mats[key] = new THREE.MeshStandardMaterial({ color: KIND_FLOOR[kind] || 0x5a5048, roughness: 0.85,
      emissive: sel ? 0x3a2e00 : 0x000000 });
    return this.mats[key];
  }

  updateBulbs() {
    if (!this.bulbMeshes) return;
    for (const l of this.lights) this.root.remove(l);
    this.lights = [];
    const lit = [];
    for (const g of this.bulbMeshes) {
      const b = this.bulbState[g.userData.bulb];
      const on = b && b.state.state === "ON";
      const c = on ? colourOf(b.state) : null;
      const col = on ? new THREE.Color(`rgb(${c.r},${c.g},${c.b})`) : new THREE.Color(0x3a3a3c);
      g.userData.core.material.color.copy(on ? col : new THREE.Color(0x48484a));
      g.userData.core.material.emissive.copy(on ? col : new THREE.Color(0x000000));
      g.userData.core.material.emissiveIntensity = on ? 2.2 : 0;
      g.userData.halo.material.color.copy(col);
      g.userData.halo.material.opacity = on ? 0.35 + 0.6 * (b.state.brightness / 255) : 0;
      if (on) lit.push({ g, col, bri: b.state.brightness / 255 });
    }
    for (const { g, col, bri } of lit.slice(0, MAX_LIGHTS)) {
      const l = new THREE.PointLight(col, (6 * bri + 1) * (this.lightBoost ?? 1), 7.5, 1.6);
      l.position.copy(g.position); this.root.add(l); this.lights.push(l);
    }
    this.needsMusic = Object.values(this.bulbState).some(b => b.state.state === "ON" && b.state.effect === "music");
  }

  labels() {
    this.labelEls = [];
    this.labelsEl.innerHTML = "";
    if (!this.showLabels) return;
    const vis = this.visibleFloors();
    for (const l of this.geo.labels) {
      if (!vis.has(l.f)) continue;
      const d = document.createElement("div"); d.className = "lbl"; d.textContent = l.text;
      this.labelsEl.appendChild(d); this.labelEls.push({ d, p: new THREE.Vector3(...l.p) });
    }
  }

  fit() {
    const { min, max } = this.geo.bounds;
    const cx = (min[0] + max[0]) / 2, cz = (min[2] + max[2]) / 2, cy = (min[1] + max[1]) / 3;
    // radius of the house's footprint, then back off far enough for the narrower of the two fields of view
    const r = Math.max(Math.hypot(max[0] - min[0], max[2] - min[2]) / 2, 3);
    const vfov = this.camera.fov * Math.PI / 180, hfov = 2 * Math.atan(Math.tan(vfov / 2) * this.camera.aspect);
    // wide screens leave room for the floating title, floor picker and tiles around the house
    const dist = r / Math.sin(Math.min(vfov, hfov) / 2) * (this.camera.aspect > 1 ? 1.3 : 0.92);
    const dir = new THREE.Vector3(-0.55, 0.78, 0.9).normalize();
    this.controls.target.set(cx, cy, cz + r * 0.12);
    this.camera.position.set(cx + dir.x * dist, cy + dir.y * dist, cz + dir.z * dist);
    this.controls.maxDistance = dist * 2.2;
    this.controls.update();
  }

  bindPick() {
    const el = this.renderer.domElement;
    let down = null;
    el.addEventListener("pointerdown", e => { down = { x: e.clientX, y: e.clientY, t: Date.now() }; });
    el.addEventListener("pointerup", e => {
      if (!down || Math.hypot(e.clientX - down.x, e.clientY - down.y) > 8 || Date.now() - down.t > 500) return;
      const r = el.getBoundingClientRect();
      this.ray.setFromCamera(new THREE.Vector2(((e.clientX - r.left) / r.width) * 2 - 1, -((e.clientY - r.top) / r.height) * 2 + 1), this.camera);
      // bulbs first, with a generous hit radius
      let best = null, bestD = 0.45;
      for (const g of this.bulbMeshes) {
        const d = this.ray.ray.distanceToPoint(g.getWorldPosition(new THREE.Vector3()));
        if (d < bestD) { bestD = d; best = g; }
      }
      if (best) return this.onPick?.({ type: "bulb", bulb: best.userData.bulb, fixture: best.userData.fixture, space: best.userData.space });
      const hit = this.ray.intersectObjects(this.pickables, false)[0];
      this.onPick?.(hit ? { type: "space", space: hit.object.userData.space, floor: hit.object.userData.floor } : { type: "none" });
    });
  }

  start() {
    if (this.running) return;
    this.running = true;
    const v = new THREE.Vector3();
    const loop = () => {
      if (!this.running) return;
      this.controls.update();
      if (this.needsMusic && Date.now() - (this.lastMusic || 0) > 120) { this.lastMusic = Date.now(); this.updateBulbs(); }
      this.renderer.render(this.scene, this.camera);
      if (this.labelEls?.length) {
        const w = this.host.clientWidth, h = this.host.clientHeight;
        for (const { d, p } of this.labelEls) {
          v.copy(p).project(this.camera);
          const hidden = v.z > 1;
          d.style.opacity = hidden ? 0 : 1;
          d.style.left = ((v.x + 1) / 2) * w + "px"; d.style.top = ((1 - v.y) / 2) * h + "px";
        }
      }
      requestAnimationFrame(loop);
    };
    requestAnimationFrame(loop);
  }
  stop() { this.running = false; }
}
