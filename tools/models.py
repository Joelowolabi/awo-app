"""The models portrait blur runs on the phone, fetched from where they are
published and checked against fixed checksums. They go into the app's assets, never into git: GitHub's build runs this
before compiling, and keeps the files between builds. Before they go in, their weights are stored in 8 bits (tools/shrink.py):
192 MB become 91, and the answers stay the same to within a step or two of 255 (tools/shrink.py).

    python tools/models.py                 fetch what is missing
    python tools/models.py --from DIR      copy them from DIR instead, still checked

Depth Anything 3 Small, converted for LiteRT by the LiteRT community: Apache 2.0, ByteDance Seed's model.
MediaPipe's selfie multiclass segmenter: Apache 2.0, Google.
U²-Net, what stands out in a photo, converted by the LiteRT community: Apache 2.0, Xuebin Qin and others.
MODNet, a person's edge with their hair: Apache 2.0, Zhanghan Ke and others, converted by the LiteRT community.
MagicTouch, the thing under a finger: Apache 2.0, Google.
"""
import hashlib, sys, urllib.request
from pathlib import Path

DEST = Path(__file__).resolve().parents[1] / 'app/src/main/assets/models'

MODELS = [
    ('da3_small_gpu_fp16.tflite',
     'https://huggingface.co/litert-community/Depth-Anything-3-Small/resolve/5cd25d936e3fde2edef68f53b4123401454ac9c8/da3_small_gpu_fp16.tflite',
     'e170369a72ba1bba7486a4d2de555639fccd0595a9bb5b5349f7733ed4aebd1f', 55035456),
    ('selfie_multiclass_256x256.tflite',
     'https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_multiclass_256x256/float32/latest/selfie_multiclass_256x256.tflite',
     'c6748b1253a99067ef71f7e26ca71096cd449baefa8f101900ea23016507e0e0', 16371837),
    ('u2net_fp16.tflite',
     'https://huggingface.co/litert-community/U-2-Net/resolve/defc203955a46f3cc760deb8c76d96f10331a46c/u2net_fp16.tflite',
     'dd338f190a538ca3de9792b20b7617038cd56f8e440f38ff25da5554f32b9df2', 88230272),
    ('magic_touch.tflite',
     'https://storage.googleapis.com/mediapipe-models/interactive_segmenter/magic_touch/float32/1/magic_touch.tflite',
     'e24338a717c1b7ad8d159666677ef400babb7f33b8ad60c4d96db4ecf694cd25', 6227884),
    ('modnet.tflite',
     'https://huggingface.co/litert-community/MODNet-LiteRT/resolve/4d5bd22bde15c8ae5e215ca4799513844979a431/modnet.tflite',
     'f7d1e9eca9562abddb60e4b0a3ed0c29441ef09cd621954978f1613914cc64bc', 26166776),
]


# MagicTouch is small, and its answers move the most: its weights stay as published
WHOLE = {'magic_touch.tflite'}

# The file each becomes with its weights in 8 bits
SMALL = {
    'da3_small_gpu_fp16.tflite': '6beb26d023a49aeefe6b221d7af7ceccf9b5e36a3b6260ae6460709f43851557',
    'selfie_multiclass_256x256.tflite': '85fe9c7ddc11a5d3c299edd764191519d61f663cbf4a53074f658a73fd3d6814',
    'u2net_fp16.tflite': '93bdc9bb54e045e94045f1b1b9c87e86f81c8cdff8ae862bf28cea21868218ba',
    'magic_touch.tflite': '068ed79718056f11d01fa97885a44fd204295e96a708f863d602f6c85fe4f8ea',
    'modnet.tflite': 'b042d8cf2d96077dbe0485aa9ac6b4d567a598a36133d3f47e5a1dcc4c092ad7',
}


def sha(b): return hashlib.sha256(b).hexdigest()


def main(dest=DEST, plain=False, src=None):
    """[plain]: as published."""
    dest.mkdir(parents=True, exist_ok=True)
    for name, url, want, size in MODELS:
        out = dest / name; b = out.read_bytes() if out.exists() else b''
        if b and sha(b) == (want if plain else SMALL[name]): print('have', name); continue
        if sha(b) != want:
            if src: b = (src / name).read_bytes()
            else:
                with urllib.request.urlopen(url, timeout=120) as r: b = r.read()
            if len(b) != size or sha(b) != want: sys.exit(f'{name}: checksum {sha(b)} is not the one expected; nothing was kept')
        if not plain:
            from shrink import shrink
            b = shrink(b, eight=name not in WHOLE)
            if sha(b) != SMALL[name]: sys.exit(f'{name}: shrunk, it is {sha(b)}, not the one expected; nothing was kept')
        part = out.with_suffix('.part'); part.write_bytes(b); part.replace(out); print('got', name, len(b))


if __name__ == '__main__': main(src=Path(sys.argv[sys.argv.index('--from') + 1]) if '--from' in sys.argv else None)
