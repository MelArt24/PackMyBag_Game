# Audio asset origins

The following PackMyBag game effects are original synthesized audio. They
use no third-party recordings, samples, or libraries.

| Asset in `app/src/main/res/raw` | Cue |
| --- | --- |
| `sfx_transaction.wav` | Short double tap |
| `sfx_positive.wav` | Rising pair of tones |
| `sfx_negative.wav` | Descending pair of tones |
| `sfx_achievement.wav` | Three-note arpeggio with a soft harmony |

From the Android module, run `python scripts/generate_game_audio.py` with
Python 3 to regenerate the mono 44.1 kHz, 16-bit PCM WAV files.
