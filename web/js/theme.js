// Appearance: light / dark follow the system unless Settings picks one, plus the accent colour.
// Stored per device (localStorage), like the iPhone and Android apps (UserDefaults / SharedPreferences).

export const ACCENTS = [
  ["yellow", "Yellow", "#ffd60a"], ["orange", "Orange", "#ff9f0a"], ["pink", "Pink", "#ff375f"], ["purple", "Purple", "#bf5af2"],
  ["indigo", "Indigo", "#7d7aff"], ["blue", "Blue", "#0a84ff"], ["teal", "Teal", "#40c8e0"], ["green", "Green", "#30d158"],
];

const get = (k, d) => { try { return localStorage.getItem(k) || d; } catch { return d; } };
const set = (k, v) => { try { localStorage.setItem(k, v); } catch {} };

export const themeSetting = () => get("rl.theme", "system");          // system | light | dark
export const accentSetting = () => get("rl.accent", "yellow");        // a key above, or "custom"
export const customAccent = () => get("rl.accentCustom", "#ff9f0a");
const media = matchMedia("(prefers-color-scheme: dark)");
export const isDark = () => (themeSetting() === "system" ? media.matches : themeSetting() === "dark");

function hexRgb(h) { const n = parseInt(h.replace("#", ""), 16); return [(n >> 16) & 255, (n >> 8) & 255, n & 255]; }
function lum([r, g, b]) {
  const f = c => { c /= 255; return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4; };
  return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b);
}
export function accentHex() {
  const key = accentSetting();
  return key === "custom" ? customAccent() : (ACCENTS.find(a => a[0] === key) || ACCENTS[0])[2];
}

export function applyTheme() {
  const dark = isDark(), root = document.documentElement;
  root.dataset.theme = dark ? "dark" : "light";
  const hex = accentHex(), rgb = hexRgb(hex), L = lum(rgb);
  root.style.setProperty("--accent", hex);
  root.style.setProperty("--accent-rgb", rgb.join(","));
  // text on the accent: dark on bright accents (yellow), white on deep ones
  root.style.setProperty("--on-accent", L > 0.4 ? "#111111" : "#ffffff");
  // accent used as text on a light page: deepen bright accents so they stay readable
  const deep = rgb.map(c => Math.round(c * 0.62));
  root.style.setProperty("--accent-text", !dark && L > 0.45 ? `rgb(${deep.join(",")})` : hex);
  document.querySelector('meta[name="theme-color"]')?.setAttribute("content", dark ? "#000000" : "#f2f2f7");
  window.dispatchEvent(new CustomEvent("themechange", { detail: { dark } }));
}

export function setTheme(v) { set("rl.theme", v); applyTheme(); }
export function setAccent(key, custom) { set("rl.accent", key); if (custom) set("rl.accentCustom", custom); applyTheme(); }

media.addEventListener?.("change", () => { if (themeSetting() === "system") applyTheme(); });
applyTheme();
