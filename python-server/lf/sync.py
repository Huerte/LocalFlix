"""Fits a subtitle to the speech in a movie with zsync, the engine from ZPlayer in the native folder."""
import os, re, shutil, subprocess, tempfile

EXE = "zsync.exe" if os.name == "nt" else "zsync"
# In hundredths. Right subtitles score above 270 and wrong ones below 135, measured on real films with scenes cut out.
SURE = 170
NO_MATCH = "This subtitle doesn't match what is said in the video. Try another one."


def find():
    """The zsync program: beside the server, built from source, or on PATH."""
    here = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    for p in (os.path.join(here, EXE), os.path.join(here, "..", "native", "target", "release", EXE)):
        if os.path.isfile(p):
            return os.path.abspath(p)
    return shutil.which("zsync")


def spoken(text):
    """False for descriptions of sounds and for songs, which say nothing about when someone talks."""
    if "\u266a" in text or "\u266b" in text or text.lstrip().startswith("#"):
        return False
    return sum(c.isalpha() for c in re.sub(r"\[[^\]]*]|\([^)]*\)", "", text)) > 1


def run(ffmpeg, zsync, video, cues):
    """Returns (cues with new times, parts, lines left out). Raises ValueError when the subtitle doesn't fit."""
    with tempfile.TemporaryDirectory() as tmp:
        listing = os.path.join(tmp, "cues.txt")
        with open(listing, "w") as f:
            f.write("\n".join(f"{int(a * 1000)} {int(b * 1000)} {int(spoken(t))}" for a, b, t in cues))
        flags = getattr(subprocess, "CREATE_NO_WINDOW", 0)
        # aresample pads with silence when the sound starts after the picture, or has gaps.
        decode = subprocess.Popen(
            [ffmpeg, "-v", "error", "-nostdin", "-i", video, "-map", "0:a:0", "-vn", "-sn",
             "-af", "aresample=async=1:first_pts=0", "-ac", "1", "-ar", "16000", "-f", "s16le", "-"],
            stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, creationflags=flags)
        try:
            done = subprocess.run([zsync, listing], stdin=decode.stdout, capture_output=True, text=True,
                                  timeout=20 * 60, creationflags=flags)
        finally:
            decode.kill()
            decode.wait()
    lines = done.stdout.split("\n")
    head = lines[0].split()
    if done.returncode != 0 or len(head) != 2 or int(head[0]) < SURE:
        raise ValueError(NO_MATCH)
    fitted = []
    for (_, _, text), line in zip(cues, lines[1:]):
        a, b = map(int, line.split())
        if a >= 0:
            fitted.append([a / 1000, b / 1000, text])
    fitted.sort(key=lambda c: c[0])
    return fitted, int(head[1]), len(cues) - len(fitted)
