// Shared helpers: icons, colour maths, API, sheets, toasts.

const P = {
  home: '<path d="M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6h-6v6H4a1 1 0 0 1-1-1z"/>',
  bulb: '<path d="M9 18h6M10 21h4M12 3a6 6 0 0 0-3.6 10.8c.8.6 1.1 1.4 1.1 2.2V16h5v-.1c0-.8.4-1.6 1.1-2.2A6 6 0 0 0 12 3z"/>',
  group: '<circle cx="8" cy="9" r="4"/><circle cx="16" cy="15" r="4"/><path d="M11 12.5 13 11.5"/>',
  build: '<path d="M3 21h18M5 21V8l7-5 7 5v13M9 21v-6h6v6"/><path d="M12 3v3"/>',
  gear: '<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  power: '<path d="M12 3v9M6.3 6.3a8 8 0 1 0 11.4 0"/>',
  clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
  chevron: '<path d="m9 6 6 6-6 6"/>',
  back: '<path d="m15 6-6 6 6 6"/>',
  close: '<path d="M6 6l12 12M18 6 6 18"/>',
  undo: '<path d="M9 14 4 9l5-5"/><path d="M4 9h10.5a5.5 5.5 0 0 1 0 11H11"/>',
  cube: '<path d="m12 3 8 4.5v9L12 21l-8-4.5v-9z"/><path d="m4 7.5 8 4.5 8-4.5M12 12v9"/>',
  plan: '<rect x="3" y="3" width="18" height="18" rx="2"/><path d="M3 12h7M14 3v9h7"/>',
  stairs: '<path d="M3 20h5v-5h5v-5h5V5h3"/>',
  door: '<path d="M6 21V4a1 1 0 0 1 1-1h10a1 1 0 0 1 1 1v17M3 21h18"/><circle cx="14.5" cy="12" r=".8" fill="currentColor"/>',
  window: '<rect x="4" y="4" width="16" height="16" rx="1.5"/><path d="M12 4v16M4 12h16"/>',
  trash: '<path d="M4 7h16M10 11v6M14 11v6M5 7l1 13a1 1 0 0 0 1 1h10a1 1 0 0 0 1-1l1-13M9 7V4h6v3"/>',
  music: '<path d="M9 18V5l11-2v13"/><circle cx="6" cy="18" r="3"/><circle cx="17" cy="16" r="3"/>',
  wave: '<path d="M2 12h2l2-6 3 12 3-15 3 18 3-12 2 3h2"/>',
  tv: '<rect x="3" y="5" width="18" height="12" rx="2"/><path d="M8 21h8"/>',
  moon: '<path d="M20 14.5A8 8 0 1 1 9.5 4 6.5 6.5 0 0 0 20 14.5z"/>',
  sun: '<circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/>',
  sofa: '<path d="M4 11V8a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v3M3 11a2 2 0 0 1 2 2v2h14v-2a2 2 0 1 1 4 0v4H1v-4a2 2 0 0 1 2-2zM5 19v2M19 19v2"/>',
  bed: '<path d="M3 18V6M3 14h18v4M21 14v-3a3 3 0 0 0-3-3h-7v6M7 11.5a1.5 1.5 0 1 0 0-.01"/>',
  book: '<path d="M4 4h6a2 2 0 0 1 2 2v14a2 2 0 0 0-2-2H4zM20 4h-6a2 2 0 0 0-2 2v14a2 2 0 0 1 2-2h6z"/>',
  sparkle: '<path d="M12 3 14 10l7 2-7 2-2 7-2-7-7-2 7-2z"/>',
  wifi: '<path d="M2 8.5a15 15 0 0 1 20 0M5 12a10 10 0 0 1 14 0M8.5 15.5a5 5 0 0 1 7 0"/><circle cx="12" cy="19" r="1" fill="currentColor"/>',
  bluetooth: '<path d="m7 7 10 10-5 4V3l5 4L7 17"/>',
  layers: '<path d="m12 3 9 5-9 5-9-5z"/><path d="m3 13 9 5 9-5"/>',
  pencil: '<path d="M4 20h4L19 9l-4-4L4 16z"/>',
  move: '<path d="M12 3v18M3 12h18M12 3l-3 3M12 3l3 3M12 21l-3-3M12 21l3-3M3 12l3-3M3 12l3 3M21 12l-3-3M21 12l-3 3"/>',
  blink: '<path d="M12 3v3M5.6 5.6l2.1 2.1M3 12h3M18 12h3M16.3 7.7l2.1-2.1"/><circle cx="12" cy="15" r="5"/>',
  info: '<circle cx="12" cy="12" r="9"/><path d="M12 11v6M12 7.5v.01"/>',
  link: '<path d="M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1"/>',
  contrast: '<circle cx="12" cy="12" r="9"/><path d="M12 3a9 9 0 0 1 0 18z" fill="currentColor"/>',
  palette: '<path d="M12 3a9 9 0 0 0 0 18c1.1 0 1.5-.8 1.2-1.6-.4-1 .3-2.1 1.4-2.1H17a4 4 0 0 0 4-4c0-5.2-4-10.3-9-10.3z"/><circle cx="7.5" cy="11" r="1" fill="currentColor"/><circle cx="10.5" cy="7.5" r="1" fill="currentColor"/><circle cx="15" cy="8" r="1" fill="currentColor"/>',
  compass: '<circle cx="12" cy="12" r="9"/><path d="m15.5 8.5-2 5-5 2 2-5z"/>',
};
export const ICONS = ["bulb", "sofa", "bed", "tv", "moon", "sun", "book", "sparkle", "music"];

export function icon(name, cls = "") {
  return `<svg class="i ${cls}" viewBox="0 0 24 24" aria-hidden="true">${P[name] || P.bulb}</svg>`;
}

export const $ = (s, el = document) => el.querySelector(s);
export const $$ = (s, el = document) => [...el.querySelectorAll(s)];
export const esc = s => String(s ?? "").replace(/[&<>"']/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
export const clamp = (v, a, b) => Math.max(a, Math.min(b, v));
export const uid = p => p + Date.now().toString(36).slice(-5) + Math.random().toString(36).slice(2, 5);

// ---------- colour ----------
export function hsv(h, s = 1, v = 1) {
  const f = n => { const k = (n + h / 60) % 6; return Math.round(255 * (v - v * s * Math.max(0, Math.min(k, 4 - k, 1)))); };
  return { r: f(5), g: f(3), b: f(1) };
}
export function toHsv({ r, g, b }) {
  r /= 255; g /= 255; b /= 255;
  const mx = Math.max(r, g, b), mn = Math.min(r, g, b), d = mx - mn;
  let h = 0;
  if (d) h = mx === r ? ((g - b) / d) % 6 : mx === g ? (b - r) / d + 2 : (r - g) / d + 4;
  return { h: (h * 60 + 360) % 360, s: mx ? d / mx : 0, v: mx };
}
export function kelvin(k) {
  const t = k / 100; let r, g, b;
  if (t <= 66) { r = 255; g = 99.47 * Math.log(t) - 161.12; b = t <= 19 ? 0 : 138.52 * Math.log(t - 10) - 305.04; }
  else { r = 329.7 * Math.pow(t - 60, -0.1332); g = 288.12 * Math.pow(t - 60, -0.0755); b = 255; }
  const c = x => clamp(Math.round(x), 0, 255);
  return { r: c(r), g: c(g), b: c(b) };
}
/** The colour a bulb shows (for glows and the 3D view). */
export function colourOf(st) {
  if (!st) return { r: 255, g: 214, b: 10 };
  if (st.effect === "music") return hsv((Date.now() / 30) % 360, .8, 1);
  if (st.color_mode === "rgb" && st.color) return st.color;
  return kelvin(st.color_temp || 4000);
}
export const css = c => `rgb(${c.r},${c.g},${c.b})`;
export const hex = c => "#" + [c.r, c.g, c.b].map(x => x.toString(16).padStart(2, "0")).join("");

// ---------- API ----------
export async function api(method, path, body) {
  const r = await fetch(path, {
    method, credentials: "same-origin",
    headers: body !== undefined ? { "Content-Type": "application/json" } : {},
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  const type = r.headers.get("content-type") || "";
  if (!type.includes("json")) {
    if (r.redirected || r.status === 401 || r.status === 403) { location.reload(); }
    throw new Error(r.status >= 500 && r.status !== 500 ? "Frame didn't answer. Is the Pi on?" : `HTTP ${r.status}`);
  }
  const j = await r.json();
  if (!r.ok) { const e = new Error(j.error || `HTTP ${r.status}`); e.status = r.status; e.body = j; throw e; }
  return j;
}

export function throttle(fn, ms) {
  let t = 0, timer, last;
  return (...a) => {
    last = a; const now = Date.now();
    if (now - t >= ms) { t = now; fn(...a); }
    else { clearTimeout(timer); timer = setTimeout(() => { t = Date.now(); fn(...last); }, ms - (now - t)); }
  };
}
export function debounce(fn, ms) { let t; return (...a) => { clearTimeout(t); t = setTimeout(() => fn(...a), ms); }; }
export function haptic(ms = 8) { try { navigator.vibrate?.(ms); } catch {} }

// ---------- toast ----------
export function toast(msg) {
  const t = $("#toast");
  t.textContent = msg; t.classList.add("show");
  clearTimeout(toast.t); toast.t = setTimeout(() => t.classList.remove("show"), 2600);
}

// ---------- sheets ----------
// One sheet at a time. `peek` sheets (Build inspector) have no scrim so the plan stays usable.
let sheetClose = null;
export function openSheet(html, { peek = false, onClose } = {}) {
  const sheet = $("#sheet"), scrim = $("#scrim");
  if (sheetClose && sheet.classList.contains("open")) { const c = sheetClose; sheetClose = null; c(); }
  $("#sheetBody").innerHTML = html;
  $("#sheetBody").scrollTop = 0;
  sheet.classList.toggle("peek", peek);
  sheet.style.setProperty("--drag", "0px");
  requestAnimationFrame(() => { sheet.classList.add("open"); scrim.classList.toggle("open", !peek); document.body.classList.add("sheet-open"); });
  sheetClose = onClose || null;
  return $("#sheetBody");
}
export function closeSheet() {
  $("#sheet").classList.remove("open"); $("#scrim").classList.remove("open"); document.body.classList.remove("sheet-open");
  const c = sheetClose; sheetClose = null; c?.();
}
export const sheetOpen = () => $("#sheet").classList.contains("open");

export function initSheet() {
  $("#scrim").onclick = closeSheet;
  $("#sheetX").onclick = closeSheet;
  addEventListener("keydown", e => { if (e.key === "Escape" && sheetOpen()) closeSheet(); });
  const sheet = $("#sheet"), grab = $(".grab", sheet);
  let y0 = null, dy = 0;
  grab.addEventListener("pointerdown", e => { y0 = e.clientY; dy = 0; sheet.classList.add("dragging"); grab.setPointerCapture(e.pointerId); });
  grab.addEventListener("pointermove", e => { if (y0 === null) return; dy = Math.max(0, e.clientY - y0); sheet.style.setProperty("--drag", dy + "px"); });
  const end = () => {
    if (y0 === null) return; y0 = null; sheet.classList.remove("dragging");
    if (dy > 90) closeSheet(); else sheet.style.setProperty("--drag", "0px");
  };
  grab.addEventListener("pointerup", end); grab.addEventListener("pointercancel", end);
}

export function sigBars(rssi) {
  const n = rssi > -60 ? 4 : rssi > -70 ? 3 : rssi > -82 ? 2 : 1;
  return `<span class="sig">${[1, 2, 3, 4].map(i => `<i class="${i <= n ? "lit" : ""}" style="height:${i * 25}%"></i>`).join("")}</span>`;
}
