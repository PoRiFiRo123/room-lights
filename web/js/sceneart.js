// Animated art for the Scenes tab: one small looping picture per scene, in the scene's own colours.
// Styles (keep in step with roomlights/scenes.py ANIMS, apple/App/SceneArt.swift, androidApp/.../ui/SceneArt.kt):
//   waves · flame · disco · sunset · float · breathe · twinkle
// draw(ctx, w, h, t, style, c1, c2): c1/c2 are {r,g,b}; t is seconds.

const rnd = i => { const x = Math.sin(i * 12.9898) * 43758.5453; return x - Math.floor(x); };
const rgba = (c, a, k = 1) => `rgba(${Math.round(c.r * k)},${Math.round(c.g * k)},${Math.round(c.b * k)},${a})`;
const mix = (a, b, f) => ({ r: a.r + (b.r - a.r) * f, g: a.g + (b.g - a.g) * f, b: a.b + (b.b - a.b) * f });
const WHITE = { r: 255, g: 255, b: 255 };

function vgrad(ctx, h, top, bottom) {
  const g = ctx.createLinearGradient(0, 0, 0, h); g.addColorStop(0, top); g.addColorStop(1, bottom); return g;
}
function glow(ctx, x, y, r, c, a) {
  const g = ctx.createRadialGradient(x, y, 0, x, y, r);
  g.addColorStop(0, rgba(c, a)); g.addColorStop(1, rgba(c, 0));
  ctx.fillStyle = g; ctx.beginPath(); ctx.arc(x, y, r, 0, Math.PI * 2); ctx.fill();
}

const STYLES = {
  waves(ctx, w, h, t, c1, c2) {
    ctx.fillStyle = vgrad(ctx, h, rgba(c2, 1, 0.45), rgba(c1, 1, 0.22)); ctx.fillRect(0, 0, w, h);
    for (let i = 0; i < 3; i++) {
      const y0 = h * (0.42 + i * 0.17), A = h * (0.07 - i * 0.012), k = (Math.PI * 2) / (w * (0.95 - i * 0.18));
      const ph = t * (0.9 + i * 0.45) * (i % 2 ? -1 : 1);
      const pts = [];
      for (let x = 0; x < w; x += 4) pts.push([x, y0 + A * Math.sin(k * x + ph)]);
      pts.push([w, y0 + A * Math.sin(k * w + ph)]);
      ctx.beginPath(); ctx.moveTo(0, h); pts.forEach(([x, y]) => ctx.lineTo(x, y)); ctx.lineTo(w, h); ctx.closePath();
      ctx.fillStyle = rgba(mix(c1, c2, 0.5 - i * 0.2), 0.45 + i * 0.2); ctx.fill();
      if (i === 0) {   // foam along the crest only
        ctx.beginPath(); pts.forEach(([x, y], j) => j ? ctx.lineTo(x, y) : ctx.moveTo(x, y));
        ctx.strokeStyle = rgba(mix(c2, WHITE, 0.5), 0.55); ctx.lineWidth = 1.5; ctx.stroke();
      }
    }
  },
  flame(ctx, w, h, t, c1, c2) {
    ctx.fillStyle = vgrad(ctx, h, "rgb(14,8,6)", rgba(c1, 1, 0.28)); ctx.fillRect(0, 0, w, h);
    for (let i = 0; i < 5; i++) {
      const x = w * (0.18 + 0.16 * i) + Math.sin(t * 1.7 + i * 2) * w * 0.02, hh = h * (0.42 + 0.14 * Math.sin(t * 3.1 + i * 1.7) + 0.07 * Math.sin(t * 7.3 + i));
      const g = ctx.createRadialGradient(x, h - hh * 0.25, 0, x, h - hh * 0.35, hh * 0.85);
      g.addColorStop(0, rgba(mix(c2, WHITE, 0.35), 0.95)); g.addColorStop(0.45, rgba(c1, 0.7)); g.addColorStop(1, rgba(c1, 0));
      ctx.fillStyle = g; ctx.beginPath(); ctx.ellipse(x, h - hh * 0.35, w * 0.12, hh * 0.85, 0, 0, Math.PI * 2); ctx.fill();
    }
    for (let i = 0; i < 7; i++) {   // embers drifting up
      const p = (t * (0.22 + rnd(i) * 0.15) + rnd(i + 9)) % 1;
      const x = w * (0.12 + 0.76 * rnd(i + 3)) + Math.sin(t * 2 + i) * 6, y = h - p * h;
      ctx.fillStyle = rgba(c2, 0.9 * (1 - p)); ctx.beginPath(); ctx.arc(x, y, 1.6, 0, Math.PI * 2); ctx.fill();
    }
  },
  disco(ctx, w, h, t, c1, c2) {
    ctx.fillStyle = "rgb(10,8,16)"; ctx.fillRect(0, 0, w, h);
    const cols = [c1, c2, mix(c1, c2, 0.5)];
    ctx.save(); ctx.globalCompositeOperation = "lighter";
    for (let i = 0; i < 5; i++) {   // sweeping beams from the top
      const a = Math.PI / 2 + Math.sin(t * 0.9 + i * 1.3) * 0.75, len = h * 1.6, spread = 0.11;
      const ox = w * (0.2 + 0.15 * i), oy = -h * 0.08;
      const g = ctx.createLinearGradient(ox, oy, ox + Math.cos(a) * len, oy + Math.sin(a) * len);
      g.addColorStop(0, rgba(cols[i % 3], 0.6)); g.addColorStop(1, rgba(cols[i % 3], 0));
      ctx.fillStyle = g; ctx.beginPath(); ctx.moveTo(ox, oy);
      ctx.lineTo(ox + Math.cos(a - spread) * len, oy + Math.sin(a - spread) * len);
      ctx.lineTo(ox + Math.cos(a + spread) * len, oy + Math.sin(a + spread) * len); ctx.closePath(); ctx.fill();
    }
    for (let i = 0; i < 16; i++) {  // sparkles
      const a = Math.max(0, Math.sin(t * 4 + i * 2.3));
      glow(ctx, rnd(i) * w, rnd(i + 40) * h, 5 + a * 4, cols[i % 3], a * 0.9);
    }
    ctx.restore();
  },
  sunset(ctx, w, h, t, c1, c2) {
    const hz = h * 0.66;
    ctx.fillStyle = vgrad(ctx, hz, rgba(c2, 1, 0.55), rgba(mix(c1, WHITE, 0.15), 1)); ctx.fillRect(0, 0, w, hz);
    const sy = hz + Math.sin(t * 0.35) * h * 0.16 - h * 0.04;
    glow(ctx, w * 0.5, sy, h * 0.55, mix(c1, WHITE, 0.3), 0.55);
    ctx.fillStyle = rgba(mix(c1, WHITE, 0.45), 1); ctx.beginPath(); ctx.arc(w * 0.5, sy, h * 0.17, 0, Math.PI * 2); ctx.fill();
    ctx.fillStyle = vgrad(ctx, h, rgba(c1, 1, 0.35), rgba(c2, 1, 0.2)); ctx.fillRect(0, hz, w, h - hz);
    for (let i = 0; i < 6; i++) {   // shimmer on the water
      const y = hz + 5 + i * (h - hz) / 6, half = w * (0.06 + 0.1 * (1 - i / 6)) * (0.6 + 0.4 * Math.sin(t * 2 + i * 1.4));
      ctx.fillStyle = rgba(mix(c1, WHITE, 0.4), 0.55 - i * 0.07); ctx.fillRect(w * 0.5 - half, y, half * 2, 2);
    }
  },
  float(ctx, w, h, t, c1, c2) {
    ctx.fillStyle = vgrad(ctx, h, rgba(c1, 1, 0.32), rgba(c2, 1, 0.2)); ctx.fillRect(0, 0, w, h);
    for (let i = 0; i < 14; i++) {  // soft shapes drifting up and swaying
      const sp = 0.07 + rnd(i + 5) * 0.09, p = (t * sp + rnd(i)) % 1;
      const x = rnd(i + 20) * w + Math.sin(t * 1.3 + i) * w * 0.05, y = h * 1.1 - p * h * 1.25;
      const r = (4 + rnd(i + 30) * 8) * (w / 170);
      ctx.save(); ctx.translate(x, y); ctx.rotate(Math.sin(t + i) * 0.8);
      ctx.fillStyle = rgba(i % 2 ? c1 : mix(c2, WHITE, 0.2), 0.8);
      ctx.beginPath(); ctx.ellipse(0, 0, r, r * 0.55, 0, 0, Math.PI * 2); ctx.fill(); ctx.restore();
    }
  },
  breathe(ctx, w, h, t, c1, c2) {
    ctx.fillStyle = rgba(c1, 1, 0.2); ctx.fillRect(0, 0, w, h);
    glow(ctx, w * (0.35 + 0.15 * Math.sin(t * 0.5)), h * (0.45 + 0.15 * Math.cos(t * 0.4)), w * (0.6 + 0.08 * Math.sin(t * 0.8)), c1, 0.9);
    glow(ctx, w * (0.68 + 0.14 * Math.cos(t * 0.45)), h * (0.6 + 0.12 * Math.sin(t * 0.6)), w * 0.52, c2, 0.8);
  },
  twinkle(ctx, w, h, t, c1, c2) {
    ctx.fillStyle = vgrad(ctx, h, "rgb(6,6,14)", rgba(c1, 1, 0.22)); ctx.fillRect(0, 0, w, h);
    const cols = [c1, c2, mix(WHITE, c2, 0.2)];
    for (let i = 0; i < 22; i++) {
      const a = 0.2 + 0.8 * Math.max(0, Math.sin(t * (1.5 + rnd(i + 3) * 2) + i * 1.9));
      const x = rnd(i) * w, y = rnd(i + 50) * h * 0.92, c = cols[i % 3], s = 1.2 + rnd(i + 70) * 2.2;
      glow(ctx, x, y, s * 4, c, a * 0.6);
      ctx.fillStyle = rgba(c, a); ctx.beginPath(); ctx.arc(x, y, s, 0, Math.PI * 2); ctx.fill();
    }
  },
};

export function draw(ctx, w, h, t, style, c1, c2) {
  (STYLES[style] || STYLES.breathe)(ctx, w, h, t, c1, c2 || mix(c1, WHITE, 0.4));
}
