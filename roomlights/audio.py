"""Music analyser: turns live audio into colours.

One analyser is shared by every bulb, so all bulbs in music mode move together.
Input options (config.yaml -> music.device):
  demo        a built-in 120 BPM test beat, no microphone needed
  null        the default input device (a USB mic plugged into Frame)
  "<name>"    any input device name or number shown by:  python -m sounddevice
              (use an ALSA loopback here if Frame itself is playing the music)
"""
import logging
import math
import threading
import time

import numpy as np

from .colors import hsv_to_rgb

log = logging.getLogger("roomlights.audio")

BANDS = {"bass": (20, 250), "mid": (250, 2000), "treble": (2000, 8000)}


class Analyzer:
    def __init__(self, device=None, samplerate=44100, blocksize=1024, sensitivity=1.0):
        self.device = device
        self.samplerate = samplerate
        self.blocksize = blocksize
        self.sensitivity = sensitivity
        self.levels = {k: 0.0 for k in BANDS}
        self._peaks = {k: 1e-6 for k in BANDS}
        self._bass_avg = 0.0
        self.beat_at = 0.0
        self.hue = 0.0
        self._stream = None
        self._started = False
        self._window = np.hanning(blocksize)
        freqs = np.fft.rfftfreq(blocksize, 1.0 / samplerate)
        self._masks = {k: (freqs >= lo) & (freqs < hi) for k, (lo, hi) in BANDS.items()}

    # --- input ------------------------------------------------------------
    def start(self):
        if self._started:
            return
        self._started = True
        if self.device == "demo":
            threading.Thread(target=self._demo, daemon=True).start()
            log.info("music: using the built-in demo beat")
            return
        import sounddevice as sd  # imported here so the bridge runs without it

        self._stream = sd.InputStream(device=self.device, channels=1, samplerate=self.samplerate,
                                      blocksize=self.blocksize, callback=self._callback)
        self._stream.start()
        log.info("music: listening on input device %r", self.device or "default")

    def _callback(self, indata, frames, _time, status):
        if status:
            log.debug("audio status: %s", status)
        mono = indata[:, 0] if indata.ndim > 1 else indata
        if len(mono) != self.blocksize:
            return
        spectrum = np.abs(np.fft.rfft(mono * self._window))
        self._update({k: float(np.sqrt(np.mean(spectrum[m] ** 2))) if m.any() else 0.0
                      for k, m in self._masks.items()})

    def _demo(self):
        t0 = time.monotonic()
        while True:
            t = time.monotonic() - t0
            phase = (t * 2.0) % 1.0  # 120 BPM
            bass = math.exp(-phase * 6)
            self._update({"bass": bass, "mid": 0.4 + 0.3 * math.sin(t * 0.7),
                          "treble": 0.3 + 0.3 * math.sin(t * 2.3)})
            time.sleep(0.02)

    # --- analysis ---------------------------------------------------------
    def _update(self, raw):
        now = time.monotonic()
        for k, v in raw.items():
            # Auto-gain: track a slowly decaying peak so quiet and loud rooms both work.
            self._peaks[k] = max(v, self._peaks[k] * 0.995, 1e-6)
            norm = min(1.0, (v / self._peaks[k]) * self.sensitivity)
            # Fast attack, slower release.
            prev = self.levels[k]
            self.levels[k] = norm if norm > prev else prev * 0.85 + norm * 0.15
        bass = self.levels["bass"]
        self._bass_avg = self._bass_avg * 0.95 + bass * 0.05
        if bass > 0.6 and bass > self._bass_avg * 1.4 and now - self.beat_at > 0.25:
            self.beat_at = now
            self.hue = (self.hue + 0.08) % 1.0  # jump colour on each beat
        self.hue = (self.hue + 0.0008 + self.levels["treble"] * 0.002) % 1.0

    def color(self, hue_offset=0.0, max_pct=100):
        """Current colour as (r, g, b), already dimmed to the user's brightness."""
        energy = 0.65 * self.levels["bass"] + 0.35 * self.levels["mid"]
        value = (0.08 + 0.92 * energy) * (max_pct / 100.0)
        saturation = 1.0 - 0.3 * self.levels["treble"]
        return hsv_to_rgb(self.hue + hue_offset, saturation, value)
