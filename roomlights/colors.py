"""Colour helpers."""
import colorsys
import math

MIN_K = 2700
MAX_K = 6500


def clamp(v, lo, hi):
    return max(lo, min(hi, v))


def kelvin_to_rgb(kelvin):
    """Approximate RGB for a colour temperature (Tanner Helland's fit)."""
    t = clamp(kelvin, 1000, 40000) / 100.0
    if t <= 66:
        r = 255
        g = 99.4708025861 * math.log(t) - 161.1195681661
        b = 0 if t <= 19 else 138.5177312231 * math.log(t - 10) - 305.0447927307
    else:
        r = 329.698727446 * ((t - 60) ** -0.1332047592)
        g = 288.1221695283 * ((t - 60) ** -0.0755148492)
        b = 255
    return tuple(int(clamp(round(x), 0, 255)) for x in (r, g, b))


def hsv_to_rgb(h, s, v):
    r, g, b = colorsys.hsv_to_rgb(h % 1.0, clamp(s, 0, 1), clamp(v, 0, 1))
    return int(r * 255), int(g * 255), int(b * 255)


def scale_rgb(rgb, pct):
    f = clamp(pct, 0, 100) / 100.0
    return tuple(int(round(c * f)) for c in rgb)
