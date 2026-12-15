"""Generate the original PackMyBag game cues using only the Python standard library."""

import math
from pathlib import Path
import struct
import wave

SAMPLE_RATE = 44_100
TARGET_PEAK = 0.26
OUTPUT = Path(__file__).resolve().parents[1] / "app/src/main/res/raw"


def add_note(samples, start, duration, frequency, gain, overtone):
    length = round(duration * SAMPLE_RATE)
    offset = round(start * SAMPLE_RATE)
    attack = round(0.014 * SAMPLE_RATE)
    for index in range(length):
        rise = min(1, index / attack)
        fall = max(0, (index - attack) / (length - 1 - attack))
        envelope = math.sin(math.pi * rise / 2) ** 2 * math.cos(math.pi * fall / 2) ** 2
        phase = math.tau * frequency * index / SAMPLE_RATE
        samples[offset + index] += gain * envelope * (
            math.sin(phase) + overtone * math.sin(2 * phase)
        )


def render(name, notes):
    frames = max(round(start * SAMPLE_RATE) + round(duration * SAMPLE_RATE)
                 for start, duration, *_ in notes)
    samples = [0.0] * frames
    for note in notes:
        add_note(samples, *note)
    scale = TARGET_PEAK * 32767 / max(map(abs, samples))
    pcm = struct.pack(f"<{frames}h", *(round(sample * scale) for sample in samples))
    with wave.open(str(OUTPUT / f"sfx_{name}.wav"), "wb") as sound:
        sound.setparams((1, 2, SAMPLE_RATE, 0, "NONE", "not compressed"))
        sound.writeframes(pcm)


def main():
    OUTPUT.mkdir(parents=True, exist_ok=True)
    # Each note specifies onset, duration, frequency, gain, and octave overtone.
    render("transaction", [(0.00, 0.090, 587.33, 1.00, 0.12),
                           (0.045, 0.115, 659.25, 0.63, 0.08)])
    render("positive", [(0.00, 0.170, 440.00, 0.82, 0.08),
                        (0.085, 0.220, 554.37, 1.00, 0.10)])
    render("negative", [(0.00, 0.170, 392.00, 0.83, 0.05),
                        (0.090, 0.230, 293.66, 1.00, 0.04)])
    render("achievement", [(0.00, 0.190, 392.00, 0.78, 0.12),
                           (0.08, 0.190, 493.88, 0.86, 0.11),
                           (0.16, 0.290, 587.33, 1.00, 0.09),
                           (0.16, 0.290, 293.66, 0.26, 0.04)])


if __name__ == "__main__":
    main()
