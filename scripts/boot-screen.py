"""Package a single still for Android 9 BootAnimation. Does not access a device."""

from pathlib import Path
from struct import unpack
from zipfile import ZIP_STORED, ZipFile


ROOT = Path(__file__).resolve().parents[1]
WIDTH, HEIGHT = 825, 1200


def main():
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
    target = ROOT / "build" / "bootanimation.zip"
    target.parent.mkdir(exist_ok=True)
    with ZipFile(target, "w", compression=ZIP_STORED) as archive:
        archive.writestr("desc.txt", f"{WIDTH} {HEIGHT} 2\np 0 0 part0 #FFFFFF\n")
        archive.write(image, "part0/00000.png")
        archive.writestr("part0/trim.txt", f"{w}x{h}+{x}+{y}\n")
    print(f"Built {target}")


if __name__ == "__main__":
    main()
