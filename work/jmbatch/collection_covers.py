"""Local, edge-to-edge folder previews, loaded through the existing cover worker."""
from PIL import Image, ImageDraw
from covers import fit_cover, SIZE


def _slots(count):
    w, h = SIZE
    if count == 1:
        return [(0, 0, w, h)]
    if count == 2:
        return [(0, 0, w//2, h), (w//2, 0, w, h)]
    if count == 3:
        return [(0, 0, w//2, h), (w//2, 0, w, h//2), (w//2, h//2, w, h)]
    return [(0, 0, w//2, h//2), (w//2, 0, w, h//2),
            (0, h//2, w//2, h), (w//2, h//2, w, h)]


def load_collection_cover(children, load):
    images = []
    for path, fmt in children[:4]:
        image = load(path, fmt)
        if image is not None:
            images.append(image)
    preview = Image.new("RGB", SIZE, "#e8edf1")
    if not images:
        # The folder silhouette is only needed when there is no artwork to display.
        draw = ImageDraw.Draw(preview)
        draw.rounded_rectangle((20, 36, 34, 44), radius=2, fill="#8da4b5")
        draw.rounded_rectangle((20, 39, 51, 59), radius=2, fill="#8da4b5")
        draw.rounded_rectangle((20, 42, 51, 59), radius=2, fill="#a6bac9")
        return preview
    for image, (x, y, right, bottom) in zip(images, _slots(len(images))):
        preview.paste(fit_cover(image, (right-x, bottom-y)), (x, y))
    return preview
