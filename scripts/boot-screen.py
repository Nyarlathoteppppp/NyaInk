"""Package a single still for Android 9 BootAnimation. Does not access a device."""

from argparse import ArgumentParser
from pathlib import Path
from struct import unpack
from subprocess import check_output
from zipfile import ZIP_STORED, ZipFile


ROOT = Path(__file__).resolve().parents[1]
WIDTH, HEIGHT = 825, 1200


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--t1", action="store_true", help="use the T1 2.2.0 single-BMP layout")
    args = parser.parse_args()
    image = ROOT / "private" / "startup.png"
    if not image.is_file():
        raise SystemExit("Add private/startup.png before building the boot screen.")
    with image.open("rb") as stream:
        header = stream.read(24)
    width, height = unpack(">II", header[16:24])
    # Match the launcher's FIT_CENTER without re-encoding the original PNG.
    scale = min(WIDTH / width, HEIGHT / height)
    w, h = round(width * scale), round(height * scale)
    x, y = (WIDTH - w) // 2, (HEIGHT - h) // 2
    folder = ROOT / "build"
    if args.t1:
        folder /= "T1"
        frame = check_output([
            "java", "-Djava.awt.headless=true", ROOT / "scripts" / "T1Frame.java",
            image, str(WIDTH), str(HEIGHT), str(w), str(h),
        ])
    target = folder / "bootanimation.zip"
    target.parent.mkdir(exist_ok=True)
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
