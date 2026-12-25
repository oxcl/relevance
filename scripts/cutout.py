"""Turn a painting on white into a transparent webp with soft watercolour edges.
python3 scripts/cutout.py in.png out.webp [maxWidth]"""
import sys
import numpy as np
from PIL import Image
from scipy import ndimage as nd

src, dst, maxw = sys.argv[1], sys.argv[2], int(sys.argv[3]) if len(sys.argv) > 3 else 1400
rgb = np.asarray(Image.open(src).convert('RGB')).astype(np.float32)
ink = 255 - rgb.min(axis=2)                      # how much paint covers the paper
lab, _ = nd.label(ink < 12)
edge = np.unique(np.concatenate([lab[0], lab[-1], lab[:, 0], lab[:, -1]]))
paper = np.isin(lab, edge[edge > 0])             # white that is connected to the border
inside = np.clip(nd.distance_transform_edt(~paper) / 46, 0, 1)   # whites inside the painting stay opaque
wash = np.clip((ink - 4) / 70, 0, 1)
a = np.maximum(wash, inside ** 2)
a[paper] = np.clip((ink[paper] - 4) / 70, 0, 1)
a = np.clip(nd.gaussian_filter(a, 0.7), 0, 1)
safe = np.maximum(a, 0.02)[..., None]
col = np.clip((rgb - 255 * (1 - safe)) / safe, 0, 255)   # remove the white paper from thin washes
out = Image.fromarray(np.dstack([col, a * 255]).round().astype(np.uint8), 'RGBA')
box = Image.fromarray(((a > 0.06) * 255).astype(np.uint8)).getbbox()
out = out.crop(box)
if out.width > maxw: out = out.resize((maxw, round(out.height * maxw / out.width)), Image.LANCZOS)
out.save(dst, quality=86, method=6)
print(dst, out.size)
