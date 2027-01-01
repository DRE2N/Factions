"""Cuts the background sounds and voices of the moods out of field recordings, and lists them in sounds.json.

Run: python tools/ambience.py <folder with recordings> <folder with the former voices> [name filter]
The recordings are named after their number in AMBIENT_SOUND_SOURCES.md. The former voices are the ones of commit
6ea70e7, in src/main/pack/assets/factions/sounds/atmosphere/voice. Needs numpy, scipy, soundfile and imageio-ffmpeg.
"""
import json
import pathlib
import subprocess
import sys
import zlib
from concurrent.futures import ProcessPoolExecutor

import imageio_ffmpeg
import numpy as np
import soundfile as sf
from scipy.ndimage import uniform_filter1d
from scipy.signal import butter, fftconvolve, lfilter, resample_poly, sosfilt, sosfiltfilt

FS = 44100
# Everything is written louder than it is played, or the encoder would drop most of it. sounds.json sets the volume.
WRITTEN = 24
VOICE = -20
# Far enough that a voice hardly changes while the player walks. AtmosphereService makes up for the distance.
ATTENUATION = 128
RAW, OLD = (pathlib.Path(a) for a in sys.argv[1:3])
PACK = pathlib.Path(__file__).resolve().parent.parent / "src/main/pack/assets/factions"
OUT = PACK / "sounds/atmosphere"


def db(v):
    return 10 ** (v / 20)


def k_weight(x):
    f0, g, q = 1681.974450955533, 3.999843853973347, 0.7071752369554196
    k = np.tan(np.pi * f0 / FS); vh = 10 ** (g / 20); vb = vh ** 0.4996667741545416; a0 = 1 + k / q + k * k
    x = lfilter([(vh + vb * k / q + k * k) / a0, 2 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0], [1, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0], x, axis=-1)
    f0, q = 38.13547087602444, 0.5003270373238773
    k = np.tan(np.pi * f0 / FS); a0 = 1 + k / q + k * k
    return lfilter([1, -2, 1], [1, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0], x, axis=-1)


def momentary(x):
    """Loudness in windows of 0.4 s."""
    p = (np.atleast_2d(k_weight(x)) ** 2).sum(0)
    w = int(.4 * FS)
    if len(p) <= w:
        return np.array([-.691 + 10 * np.log10(p.sum() / w + 1e-12)])
    c = np.r_[0, np.cumsum(p)]
    return -.691 + 10 * np.log10((c[w:] - c[:-w])[::w // 4] / w + 1e-12)


def loudness(x):
    return 10 * np.log10(np.mean(10 ** (momentary(x) / 10)))


def recording(name, start=None, seconds=None):
    path = next(p for p in RAW.glob(f"{name}.*") if p.suffix != ".json")
    cut = (["-ss", str(start)] if start else []) + (["-t", str(seconds)] if seconds else [])
    raw = subprocess.run([imageio_ffmpeg.get_ffmpeg_exe(), "-v", "error", *cut, "-i", str(path), "-f", "f32le", "-ac", "2", "-ar", str(FS), "-"], capture_output=True).stdout
    return np.frombuffer(raw, np.float32).reshape(-1, 2).T.astype(float)


def band(x, low, high):
    """Gentle slopes without resonance, and no shift in phase."""
    x = sosfiltfilt(butter(1, low, "high", fs=FS, output="sos"), x)
    return sosfiltfilt(butter(1, high, "low", fs=FS, output="sos"), x)


def octaves(x):
    """Level of each octave every half second."""
    n = FS // 2; m = x.mean(0); m = m[:len(m) // n * n].reshape(-1, n)
    p = np.abs(np.fft.rfft(m * np.hanning(n))) ** 2; f = np.fft.rfftfreq(n, 1 / FS)
    return 10 * np.log10(np.stack([p[:, (f >= hz) & (f < 2 * hz)].sum(1) for hz in (125, 250, 500, 1000, 2000, 4000, 8000)], 1) + 1e-9)


def calmest(x, seconds):
    """Start of the stretch in which nothing stands out and whose end sounds like its beginning."""
    n = FS // 2; top = np.abs(x).max(0)[:x.shape[1] // n * n].reshape(-1, n).max(1)
    click = 20 * np.log10(top / (np.sqrt((x ** 2).mean(0)[:x.shape[1] // n * n].reshape(-1, n).mean(1)) + 1e-9) + 1e-9)
    o = octaves(x); w = int(seconds * 2); best = None
    for at in range(2, max(3, len(o) - w - 1)):
        part = o[at:at + w]; middle = np.median(part, 0)
        score = np.maximum(part - middle, 0).max(1).mean() + .5 * np.percentile((part - middle).max(1), 98) + .5 * np.abs(part[:16].mean(0) - part[-16:].mean(0)).mean() + .3 * click[at:at + w].max()
        if best is None or score < best[0]:
            best = score, at / 2
    return best[1]


def loop(name, seconds, low, high, start=None, steady=.5, fade=8):
    """One stretch of a recording whose end runs into its beginning."""
    x = band(recording(name), low, high)
    seconds = min(seconds, x.shape[1] / FS - fade - 3)
    start = calmest(x, seconds + fade) if start is None else start
    n, f = int(seconds * FS), int(fade * FS)
    x = x[:, int(start * FS):int(start * FS) + n + f]
    ramp = np.sin(np.linspace(0, np.pi / 2, f))
    x = np.concatenate([x[:, :f] * ramp + x[:, n:n + f] * ramp[::-1], x[:, f:n]], 1)
    # Slow gusts are halved, so that a strong one does not mark every round. Slow enough to leave the sound itself alone.
    slow = np.sqrt(uniform_filter1d((k_weight(x) ** 2).sum(0), 4 * FS, mode="wrap"))
    return x * (np.median(slow) / slow) ** steady, start


# name: (loudness at the ear, recording, seconds, low cut, high cut, more)
BEDS = {
    "greenwood": (-57, "74141_86745", 60, 150, 2500, {"start": 114, "fade": 5}),
    "arbor": (-57, "74141_86745", 33, 120, 2000, {"start": 176, "fade": 5}),
    "birch": (-57, "32952_37856", 30, 150, 3500, {"start": 23.5, "fade": 4}),
    "blossom": (-55, "73547_85952", 90, 250, 4500, {}),
    "autumn": (-57, "42251_48179", 20, 150, 3000, {"start": 92.7, "fade": 4}),
    "taiga": (-57, "47362_53818", 23, 150, 2500, {"start": 258.9, "fade": 4}),
    "pine": (-57, "74141_86745", 40, 200, 3500, {"start": 236.5, "fade": 5}),
    "ancient": (-58, "43984_50047", 23, 150, 2500, {"start": 183.5, "fade": 4}),
    "exalted": (-58, "43984_50047", 23, 200, 4000, {"start": 147, "fade": 4}),
    "mire": (-56, "62674_72110", 62, 120, 2500, {"start": 45, "fade": 6}),
    "battlefield": (-57, "58051_66552", 43, 80, 3000, {"start": 125, "fade": 5}),
    "dust": (-57, "63881_73653", 90, 120, 4000, {}),
    "snow": (-51, "66833_77309", 90, 120, 4000, {"steady": .7}),
    "ember": (-53, "21162_24586", 80, 40, 500, {}),
    "blood": (-58, "58051_66552", 60, 80, 2500, {"start": 9, "fade": 6}),
    "meadow": (-57, "50968_58151", 50, 150, 5000, {"fade": 6}),
    "heath": (-57, "43984_50047", 23, 120, 4000, {"start": 48, "fade": 4}),
    "heights": (-51, "54427_62258", 90, 100, 4000, {}),
    "brook": (-48.5, "22697_26342", 90, 120, 8000, {}),
    "river": (-48, "14767_17225", 90, 80, 4000, {}),
    "waterfall": (-44, "47307_53754", 90, 60, 5000, {}),
    "lake": (-50.5, "68336_79125", 90, 100, 6000, {}),
    "coast": (-48.5, "25779_29843", 56, 70, 6000, {"fade": 6}),
    "cave": (-60, "24984_28980", 24, 80, 1500, {"fade": 5}),
}


def ends(x, start, stop):
    x = x.copy(); a, b = int(start * FS), int(stop * FS)
    x[:a] *= np.sin(np.linspace(0, np.pi / 2, a)) ** 2; x[-b:] *= np.sin(np.linspace(np.pi / 2, 0, b)) ** 2
    return x


def lively(x, seconds, count):
    """Starts of the stretches with the most song and the least of anything low, such as wind and engines."""
    o = octaves(x); o = o - np.percentile(o, 15, 0); w = int(seconds * 2)
    score = [o[at:at + w, 4:6].mean() - 1.5 * np.percentile(o[at:at + w, :2].max(1), 90) for at in range(2, len(o) - w - 1)]
    found = []
    for at in np.argsort(score)[::-1]:
        if all(abs(at - other) >= w for other in found):
            found.append(int(at))
        if len(found) == count:
            break
    return [(at + 2) / 2 for at in found]


def song(name, i, count, low=900, high=8000, seconds=18):
    """The birds of a place, from the recording that is its bed as well. Wind lies below them and is cut."""
    x = recording(name); at = int(lively(x, seconds, count)[i] * FS)
    return ends(band(band(x[:, at:at + int(seconds * FS)].mean(0), low, high), low, high), 4, 5)


def single(name, start, seconds, low, high):
    """One short sound that stands alone in its recording, such as a drop."""
    return ends(band(recording(name, start - .05, seconds + .4).mean(0), low, high), .03, .3)


def old(name, high):
    """A voice the server already has, only duller, as from further away."""
    x, fs = sf.read(OLD / f"{name}.ogg", always_2d=True)
    assert fs == FS, (name, fs)
    return ends(band(x.mean(1), 100, high), .05, .4)


def passage(name, start, seconds, low, high, fade_in=6, fade_out=7):
    """Animals in the distance that fade in and out, from a real recording of them."""
    return ends(band(recording(name, start, seconds).mean(0), low, high), fade_in, fade_out)


def bird(name, distance, room, cut=None):
    """0 is near, 1 is far away: duller, softer at the start and more of it comes back from the surroundings."""
    if cut:
        x = ends(recording(cut[0], cut[1], cut[2] - cut[1]).mean(0), .15, .5)
    else:
        x = sf.read(OLD / f"{name}.ogg", always_2d=True)[0].mean(1)
    r = np.random.default_rng(zlib.crc32(name.encode()))
    x = sosfilt(butter(1, 180, "high", fs=FS, output="sos"), x)
    x = sosfilt(butter(1, 9000 * (1 - distance) + 2600 * distance, "low", fs=FS, output="sos"), x)
    n = int(room * FS); t = np.arange(n) / FS
    tail = r.normal(size=n) * np.exp(-t * 6.9 / room) * np.minimum(1, t / .03)
    tail = sosfilt(butter(1, 3200, "low", fs=FS, output="sos"), sosfilt(butter(1, 250, "high", fs=FS, output="sos"), tail)); tail /= np.sqrt((tail ** 2).sum())
    y = np.r_[x, np.zeros(n)]
    y = (1 - .55 * distance) * y + (.18 + .5 * distance) * fftconvolve(y, tail)[:len(y)]
    return ends(y[:int(np.flatnonzero(np.abs(y) > np.abs(y).max() * .002)[-1]) + 1], .03, .25)


BIRDS = {"blackbird": (4, .6), "chaffinch": (3, .6), "chiffchaff": (3, .6), "crow": (3, .7), "eagle": (2, .8), "loon": (3, .75), "nightingale": (5, .65),
         "nightjar": (2, .6), "owl": (3, .6), "pigeon": (3, .6), "raven": (3, .6), "woodpecker": (3, .6), "wren": (1, .6)}
CUTS = {"gull1": ("gull1", 0, 3.2), "gull2": ("gull1", 5.9, 8.9), "gull3": ("gull1", 10.2, 13.6), "gull4": ("gull2", 4.8, 10.4), "pipit1": ("pipit", 1, 3.3), "pipit2": ("pipit", 3.7, 6.6)}


VOICES = {f"{v}{i}": (old, f"{v}{i}", high) for v, n, high in (("tree_creak", 3, 4000), ("wolf", 3, 2500), ("rumble", 3, 2500), ("mud_pot", 5, 5000), ("frog", 2, 4500)) for i in range(1, n + 1)}
VOICES |= {f"crickets{i + 1}": (passage, "50823_57982", at, 24, 1500, 7000) for i, at in enumerate((4, 26, 46))}
VOICES |= {f"cicadas{i + 1}": (passage, "68859_79880", at, 24, 1500, 7000) for i, at in enumerate((10, 50, 100))}
VOICES |= {f"frogs{i + 1}": (passage, "56793_64962", at, 24, 250, 3500) for i, at in enumerate((20, 60, 95))}
VOICES |= {f"trunk{i + 1}": (passage, "30720_35331", at, 16, 120, 3500) for i, at in enumerate((20, 60, 95))}
SONGS = {"greenwood": "45368_51521", "arbor": "57087_65308", "birch": "27910_32169", "blossom": "41991_47865", "taiga": "49373_56277", "pine": "68236_79004", "ancient": "67681_78342", "exalted": "67950_78669", "meadow": "50092_57142"}
SINGLES = {"drip": ("28106_32385", 300, 6000, [(2.3, .43), (21.3, .3), (45.3, .45), (103.6, .24), (106.5, .26), (107.4, .38)])}
TWIGS = (("71390_83286", 12.2, .12), ("71390_83286", 107.9, .27), ("71390_83286", 204.7, .17), ("43043_49067", 194.1, .2))
VOICES |= {f"song_{place}{i + 1}": (song, take, i, 2 if place == "exalted" else 3) for place, take in SONGS.items() for i in range(2 if place == "exalted" else 3)}
VOICES |= {f"{v}{i + 1}": (single, take, at, s, low, high) for v, (take, low, high, cuts) in SINGLES.items() for i, (at, s) in enumerate(cuts)}
VOICES |= {f"twig{i + 1}": (single, take, at, s, 300, 5000) for i, (take, at, s) in enumerate(TWIGS)}
VOICES |= {f"branch{i + 1}": (passage, "27579_31797", at, 8, 200, 4000, 1, 2.5) for i, at in enumerate((105, 115, 196, 207))}
VOICES |= {f"cuckoo{i + 1}": (passage, "49373_56277", at, 18, 400, 6000, 3, 4) for i, at in enumerate((123, 148))}
VOICES |= {f"grasshoppers{i + 1}": (passage, "51833_59199", at, 20, 2000, 8000) for i, at in enumerate((20, 90, 160))}
VOICES |= {f"far_owl{i + 1}": (passage, "43984_50047", at, 20, 350, 2500, 2, 4) for i, at in enumerate((68, 106, 174))}
VOICES |= {f"bees{i + 1}": (passage, "18934_21963", at, 22, 150, 5000) for i, at in enumerate((15, 70, 130))}
VOICES |= {f"{v}{i}": (bird, f"{v}{i}", d, 2.6 if v in ("loon", "eagle", "raven") else 1.6) for v, (n, d) in BIRDS.items() for i in range(1, n + 1)}
VOICES |= {name: (bird, name, .85 if name.startswith("gull") else .5, 1.6, cut) for name, cut in CUTS.items()}


def rate(high):
    """What lies far above the high cut is not worth its space."""
    return 24000 if high <= 4000 else 32000 if high <= 6000 else FS


def write(path, x, fs):
    """In blocks, as libsndfile overflows its stack when it gets a long Vorbis file at once."""
    x = np.atleast_2d(x)
    x = (x if fs == FS else resample_poly(x, fs // 100, FS // 100, axis=1)).T
    with sf.SoundFile(OUT / f"{path}.ogg", "w", fs, x.shape[1], format="OGG", subtype="VORBIS", compression_level=.5) as f:
        for i in range(0, len(x), 8192):
            f.write(x[i:i + 8192])


def build(job):
    """Path and volume."""
    kind, name = job
    if kind == "loop":
        level, take, seconds, low, high, more = BEDS[name]
        x = loop(take, seconds, low, high, **more)[0]
        x = x * min(db(level + WRITTEN - loudness(x)), .84 / np.abs(x).max())
        write(f"loop/{name}", x, rate(high))
        return f"loop/{name}", db(level - loudness(x))
    make, *args = VOICES[name]
    x = make(*args)
    x = x * min(db(VOICE - momentary(x).max()), .84 / np.abs(x).max())
    high = args[1] if make is old else args[4] if make in (passage, single) else FS
    write(f"voice/{name}", x, rate(high))
    return f"voice/{name}", db(VOICE - momentary(x).max())


if __name__ == "__main__":
    want = sys.argv[3] if len(sys.argv) > 3 else ""
    jobs = [j for j in [("loop", n) for n in BEDS] + [("voice", n) for n in VOICES] if want in "/".join(j)]
    with ProcessPoolExecutor(5) as pool:
        volumes = dict(pool.map(build, jobs))
    listing = PACK / "sounds.json"
    events = json.loads(listing.read_text(encoding="utf-8"))
    made = {f"{kind}/{name}" for kind, names in (("loop", BEDS), ("voice", VOICES)) for name in names}
    events = {event: value for event, value in events.items() if not event.startswith("atmosphere.") or event[11:].replace(".", "/") in made}
    for path, volume in volumes.items():
        more = {"stream": True} if path.startswith("loop") else {"attenuation_distance": ATTENUATION}
        events["atmosphere." + path.replace("/", ".")] = {"sounds": [{"name": f"factions:atmosphere/{path}", "volume": round(volume, 4)} | more]}
    listing.write_text(json.dumps(events, indent=2) + "\n", encoding="utf-8", newline="\r\n")
    for old_file in OUT.glob("*/*.ogg"):
        if f"{old_file.parent.name}/{old_file.stem}" not in made:
            print("no longer used:", old_file)
