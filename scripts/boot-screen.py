"""Package a single still for Android 9 boot and optional T1 sleep. No device access."""

from argparse import ArgumentParser
from pathlib import Path
from struct import unpack
from subprocess import check_output
from zipfile import ZIP_STORED, ZipFile


ROOT = Path(__file__).resolve().parents[1]
WIDTH, HEIGHT = 825, 1200


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--t1", action="store_true", help="build the T1 BMP boot package and sleep PNG")
    args = parser.parse_args()
    image = ROOT / "private" / "startup.png"
    if not image.is_file():
        raise SystemExit("Add private/startup.png before building the boot screen.")
    with image.open("rb") as stream:
        header = stream.read(24)
    width, height = unpack(">II", header[16:24])
    # Match the launcher's FIT_CENTER for both T1 exports.
    scale = min(WIDTH / width, HEIGHT / height)
    w, h = round(width * scale), round(height * scale)
    x, y = (WIDTH - w) // 2, (HEIGHT - h) // 2
    folder = ROOT / "build" / "T1" if args.t1 else ROOT / "build"
    folder.mkdir(parents=True, exist_ok=True)
    if args.t1:
        frame = check_output([
            "java", "-Djava.awt.headless=true", ROOT / "scripts" / "T1Frame.java",
            image, str(WIDTH), str(HEIGHT), str(w), str(h), folder / "sleep.png",
        ])
        print(f"Built {folder / 'sleep.png'}")
    target = folder / "bootanimation.zip"
    with ZipFile(target, "w", compression=ZIP_STORED) as archive:
        if args.t1:
            archive.writestr("desc.txt", f"{WIDTH} {HEIGHT} 1\np 0 0 p1\n")
            archive.writestr("p1/", b"")
            archive.writestr("p1/0.bmp", frame)
        else:
            archive.writestr("desc.txt", f"{WIDTH} {HEIGHT} 2\np 0 0 part0 #FFFFFF\n")
            archive.write(image, "part0/00000.png")
            archive.writestr("part0/trim.txt", f"{w}x{h}+{x}+{y}\n")
    print(f"Built {target}")


if __name__ == "__main__":
    main()
