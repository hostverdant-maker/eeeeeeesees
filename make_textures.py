"""Builds the resource pack zip.

  python3 make_textures.py                        uses the stand-in gems
  python3 make_textures.py --reference gems.png   cuts the 8 gems out of your image
      The gems are read left to right, top to bottom, in this order unless --order is given:
      frost,tuft,determination,speed,life,tide,flame,ward
Needs Pillow (pip install pillow).
"""
import argparse, json, math, shutil, zipfile
from pathlib import Path
from PIL import Image

HERE = Path(__file__).parent
SOULS = {'frost': '55EFFF', 'tuft': 'DCF4FF', 'determination': 'D92745', 'speed': '347BFF',
         'life': '25D878', 'tide': '169C9E', 'flame': 'FF9638', 'ward': '9A8CFF'}
GEM = ["................", "......oooo......", ".....ollmmo.....", "....olwlmmmo....",
       "...olwllmmmmo...", "..olllllmmmmdo..", "..ollllmmmmddo..", "..olllmmmmdddo..",
       "..ommmmmmddddo..", "..ommmmmddddso..", "...ommmddddso...", "....omddddso....",
       ".....oddsso.....", "......osso......", ".......oo.......", "................"]

def rgb(h): return tuple(int(h[i:i+2], 16) for i in (0, 2, 4))
def mix(a, b, t): return tuple(round(x + (y - x) * t) for x, y in zip(a, b))

def stand_in(color):
    shade = {'o': mix(color, (0, 0, 0), .55), 'w': (255, 255, 255), 'l': mix(color, (255, 255, 255), .45),
             'm': color, 'd': mix(color, (0, 0, 0), .2), 's': mix(color, (0, 0, 0), .38)}
    im = Image.new('RGBA', (16, 16))
    for y, row in enumerate(GEM):
        for x, ch in enumerate(row):
            if ch in shade: im.putpixel((x, y), shade[ch] + (255,))
    return im

def is_background(p, corner):
    return p[3] < 20 or sum(abs(a - b) for a, b in zip(p[:3], corner[:3])) < 30

def cut_gems(path):
    """Finds the 8 largest separate shapes and scales each to fit 16x16."""
    src = Image.open(path).convert('RGBA'); w, h = src.size; corner = src.getpixel((0, 0))
    todo = {(x, y) for x in range(w) for y in range(h) if not is_background(src.getpixel((x, y)), corner)}
    shapes = []
    while todo:
        first = todo.pop(); stack = [first]; shape = [first]
        while stack:
            x, y = stack.pop()
            for q in ((x+1, y), (x-1, y), (x, y+1), (x, y-1)):
                if q in todo: todo.remove(q); stack.append(q); shape.append(q)
        shapes.append(shape)
    shapes = sorted(shapes, key=len, reverse=True)[:8]
    if len(shapes) != 8: raise SystemExit('Could not find 8 separate gems on a plain background.')
    boxes = [(min(p[0] for p in s), min(p[1] for p in s), max(p[0] for p in s)+1, max(p[1] for p in s)+1, set(s)) for s in shapes]
    height = sorted(b[3]-b[1] for b in boxes)[4]
    boxes.sort(key=lambda b: (round((b[1]+b[3]) / 2 / height), b[0]))
    gems = []
    for x0, y0, x1, y1, pixels in boxes:
        gem = Image.new('RGBA', (x1-x0, y1-y0))
        for x, y in pixels: gem.putpixel((x-x0, y-y0), src.getpixel((x, y)))
        k = min(1, 16 / max(gem.size))
        gem = gem.resize((max(1, round(gem.width*k)), max(1, round(gem.height*k))), Image.NEAREST)
        out = Image.new('RGBA', (16, 16)); out.paste(gem, ((16-gem.width)//2, (16-gem.height)//2))
        gems.append(out)
    return gems

CRACKS = [[(8,2),(8,3),(7,4)], [(7,5),(8,6),(9,7),(5,6),(4,7)], [(9,8),(8,9),(8,10),(6,7),(5,8)],
          [(10,6),(11,7),(7,11),(6,9),(9,5)], [(7,7),(8,8),(6,10),(9,10)]]

def gone(x, y, stage):
    """Pieces missing at each stage; every stage includes the ones before."""
    tests = [(2, lambda: x + y >= 21 and x >= 11),
             (2, lambda: x <= 4 and y <= 5),
             (3, lambda: x >= 10 and y <= 6),
             (3, lambda: x <= 4 and y >= 9),
             (4, lambda: x >= 9 and y >= 8),
             (4, lambda: y <= 3),
             (5, lambda: y <= 7 or x >= 10 or x <= 3)]
    return any(stage >= s and t() for s, t in tests)

def shattered(gem, stage):
    out = Image.new('RGBA', (16, 16))
    cracked = {p for group in CRACKS[:stage] for p in group}
    for y in range(16):
        for x in range(16):
            p = gem.getpixel((x, y))
            if not p[3] or gone(x, y, stage): continue
            grey = .3*p[0] + .59*p[1] + .11*p[2]
            c = mix((grey,)*3, p[:3], .25)           # grey, keeping a little colour
            if (x, y) in cracked: c = mix(c, (20, 20, 26), .8)
            out.putpixel((x, y), c + (p[3],))
    return out

def shard():
    """The supplied 16x16 sprite with a cyan glint sweeping across it."""
    src = Image.open(HERE / 'art' / 'soul_shard.png').convert('RGBA')
    base = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16):
            p = src.getpixel((int((x+.5)*src.width/16), int((y+.5)*src.height/16)))
            if p[3] > 20 and min(p[:3]) <= 245: base.putpixel((x, y), p[:3] + (255,))
    frames = 40
    strip = Image.new('RGBA', (16, 16*frames)); shots = []
    for f in range(frames):
        im = base.copy()
        for y in range(16):
            for x in range(16):
                p = base.getpixel((x, y))
                if not p[3]: continue
                k = 0
                for offset, width, power in ((0, 3.2, .7), (14, 2.0, .45)):
                    d = (x + y*.8 - f - offset) % 40
                    k = max(k, power * max(0, 1 - min(d, 40-d) / width))
                im.putpixel((x, y), mix(p[:3], (205, 255, 252), k) + (255,))
        strip.paste(im, (0, 16*f)); shots.append(im)
    return base, strip, shots

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--reference'); ap.add_argument('--order', default=','.join(SOULS))
    ap.add_argument('--out', default=str(HERE))
    args = ap.parse_args()
    order = args.order.split(',')
    if sorted(order) != sorted(SOULS): raise SystemExit('--order must list each soul once.')
    gems = dict(zip(order, cut_gems(args.reference))) if args.reference else {n: stand_in(rgb(c)) for n, c in SOULS.items()}
    pack = HERE / 'resourcepack'; shutil.rmtree(pack, ignore_errors=True)

    def put(path, data):
        target = pack / path; target.parent.mkdir(parents=True, exist_ok=True)
        if isinstance(data, Image.Image): data.save(target)
        else: target.write_text(json.dumps(data, indent=1), encoding='utf-8')

    def item(name, image):
        put(f'assets/soulssmp/textures/item/{name}.png', image)
        put(f'assets/soulssmp/models/item/{name}.json', {'parent': 'minecraft:item/generated', 'textures': {'layer0': f'soulssmp:item/{name}'}})
        put(f'assets/soulssmp/items/{name}.json', {'model': {'type': 'minecraft:model', 'model': f'soulssmp:item/{name}'}})

    put('pack.mcmeta', {'pack': {'description': '§bSouls SMP', 'min_format': 75, 'max_format': 75}})
    base, strip, shots = shard()
    item('soul_shard', strip)
    put('assets/soulssmp/textures/item/soul_shard.png.mcmeta', {'animation': {'frametime': 2, 'interpolate': True}})
    put('pack.png', base.resize((128, 128), Image.NEAREST))
    sheet = Image.new('RGBA', (16*8, 16*6), (20, 22, 28, 255))
    for i, name in enumerate(SOULS):
        item(f'{name}_soul', gems[name]); sheet.alpha_composite(gems[name], (i*16, 0))
        for stage in range(1, 6):
            image = shattered(gems[name], stage)
            item(f'{name}_soul_{stage}', image); sheet.alpha_composite(image, (i*16, stage*16))
    out = Path(args.out)
    with zipfile.ZipFile(out / 'SoulsSMP_ResourcePack.zip', 'w', zipfile.ZIP_DEFLATED) as z:
        for f in sorted(pack.rglob('*')):
            if f.is_file(): z.write(f, f.relative_to(pack).as_posix())
    sheet.resize((sheet.width*6, sheet.height*6), Image.NEAREST).save(out / 'SoulsSMP_textures.png')
    big = [Image.alpha_composite(Image.new('RGBA', (16, 16), (20, 22, 28, 255)), s).resize((192, 192), Image.NEAREST) for s in shots]
    big[0].save(out / 'SoulShard_preview.gif', save_all=True, append_images=big[1:], duration=100, loop=0)
    print('Built', out / 'SoulsSMP_ResourcePack.zip')

if __name__ == '__main__':
    main()
