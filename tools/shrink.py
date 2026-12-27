"""The portrait models with their weights in 8 bits: python shrink.py IN.tflite OUT.tflite

A model's weights are most of its file. As published they are 16 or 32 bits each; here each layer's are kept as whole
numbers from -127 to 127, with one scale per output channel. The model itself is unchanged: a step at its start turns them
back into ordinary numbers as it loads, so all the arithmetic runs as before and only the rounding of the weights differs.
Weights that aren't a layer's (a table of positions) go to 16 bits.

It also leaves the note that lets the engine work in half precision ("reduced_precision_support: fp16accfp16"): on a chip that
can, that takes about half the time; without the note it never does.

models.py calls this at build time and checks the result against a fixed checksum. Needs numpy, flatbuffers and
ai-edge-litert (for the file format), at the versions .github/workflows/build.yml names.
"""
import sys
import numpy as np, flatbuffers
from ai_edge_litert import schema_py_generated as S

OP, TYPE = S.BuiltinOperator, S.TensorType
AXIS = {OP.CONV_2D: 0, OP.FULLY_CONNECTED: 0, OP.TRANSPOSE_CONV: 0}   # where a layer's output channels are. Depthwise layers are small and touchy: 16 bits
SMALL = 4096      # fewer numbers than this aren't worth it


def whole(w):
    """[w], a layer's weights with the output channels first, as whole numbers and each channel's scale. The widest number a
    scale allows is the one that leaves the least error. Rounding each weight to the nearest lets a filter's errors add up,
    and since neighbouring pixels are alike the sum is what shows: where it comes to half a step or more, the weights that
    were rounded the furthest go the other way instead, first within each filter, then within each channel (SQuant, 2022)."""
    n = len(w); v = np.moveaxis(w, -1, 1).reshape(n, w.shape[-1], -1).astype(np.float64)          # channel, input, place in the filter
    top = np.abs(v).max((1, 2)); top[top == 0] = 1; best = np.full(n, np.inf); scale = top / 127
    for k in (1, .97, .94, .9, .86, .82, .78):
        s = top * k / 127; e = ((np.clip(np.round(v / s[:, None, None]), -127, 127) * s[:, None, None] - v) ** 2).sum((1, 2)); scale = np.where(e < best, s, scale); best = np.minimum(e, best)
    x = v / scale[:, None, None]; q = np.clip(np.round(x), -127, 127); free = np.abs(x) < 127
    def settle(q):
        """Over the last axis of [q] - x: as many of the furthest rounded go back one step as the sum is steps off."""
        e = np.where(free, q - x, 0).reshape(q.shape[:1] + (-1,) if flat else q.shape); total = e.sum(-1, keepdims=True); sign = np.sign(total)
        rank = np.argsort(np.argsort(-e * sign, -1, kind='stable'), -1, kind='stable'); go = (rank < np.round(np.abs(total))) & (e * sign > 0)
        return (q.reshape(e.shape) - np.where(go, sign, 0)).reshape(q.shape)
    flat = False; q = settle(q) if q.shape[-1] > 1 else q
    flat = True; q = settle(q)
    return np.moveaxis(np.clip(q, -127, 127).reshape((n, w.shape[-1]) + w.shape[1:-1]), 1, -1).astype(np.int8), scale


def shrink(b, eight=True):
    """[eight]: False keeps every weight at 16 bits."""
    m = S.ModelT.InitFromObj(S.Model.GetRootAsModel(b, 0)); assert len(m.subgraphs) == 1; g = m.subgraphs[0]
    code = lambda o: max(m.operatorCodes[o.opcodeIndex].builtinCode, m.operatorCodes[o.opcodeIndex].deprecatedBuiltinCode)
    def raw(t):
        x = m.buffers[t.buffer]
        if (x.offset or 0) > 1: return b[x.offset:x.offset + x.size]
        return b'' if x.data is None else bytes(x.data)
    back = {o.outputs[0]: o for o in g.operators if code(o) == OP.DEQUANTIZE}; use = {}
    for o in g.operators:
        for at, i in enumerate(o.inputs): use.setdefault(int(i), []).append((code(o), at))
    def opcode(version):
        for i, c in enumerate(m.operatorCodes):
            if max(c.builtinCode, c.deprecatedBuiltinCode) == OP.DEQUANTIZE and c.version == version: return i
        c = S.OperatorCodeT(); c.builtinCode = c.deprecatedBuiltinCode = OP.DEQUANTIZE; c.version = version; m.operatorCodes.append(c); return len(m.operatorCodes) - 1
    put = {}; first = []; gone = []      # new contents by buffer; new steps at the start; steps no longer needed
    def keep(w, t, axis):
        """[t] now holds the weights [w], in 8 bits with a scale for each step along [axis], or in 16."""
        t.buffer = len(m.buffers); m.buffers.append(S.BufferT()); t.quantization = None
        if axis is None: t.type = TYPE.FLOAT16; put[t.buffer] = w.astype(np.float16).tobytes(); return 3
        assert axis == 0; q, scale = whole(w); put[t.buffer] = q.tobytes(); t.type = TYPE.INT8
        q = t.quantization = S.QuantizationParametersT(); q.scale = scale.astype(np.float32); q.zeroPoint = np.zeros(len(scale), np.int64); q.quantizedDimension = axis; return 5
    for i, t in list(enumerate(g.tensors)):
        o = back.get(i); from_ = g.tensors[o.inputs[0]] if o else t
        if t.type != TYPE.FLOAT32 or from_.type not in (TYPE.FLOAT16, TYPE.FLOAT32): continue
        d = raw(from_); n = int(np.prod(t.shape)) if t.shape is not None else 0
        if d and n < SMALL and o:      # 16 bits: written out in 32. The engine turns down a layer whose weights are in 8 bits and whose offsets are in 16
            t.buffer = len(m.buffers); m.buffers.append(S.BufferT()); put[t.buffer] = np.frombuffer(d, np.float16).astype(np.float32).tobytes(); gone.append(o); continue
        if not d or n < SMALL: continue
        w = np.frombuffer(d, np.float16 if from_.type == TYPE.FLOAT16 else np.float32).reshape(t.shape).astype(np.float32)
        axis = {AXIS[c] for c, at in use.get(i, []) if c in AXIS and at == 1}; axis = axis.pop() if len(axis) == 1 else 0 if w.ndim == 2 and min(w.shape) > 16 else None
        if not eight: axis = None
        if o: o.opcodeIndex = opcode(keep(w, from_, axis))
        else:
            s = S.TensorT(); s.shape, s.name = t.shape, (t.name or b'') + b'/kept'; version = keep(w, s, axis); g.tensors.append(s); t.buffer = 0
            x = S.OperatorT(); x.opcodeIndex = opcode(version); x.inputs, x.outputs = np.array([len(g.tensors) - 1], np.int32), np.array([i], np.int32); first.append(x)
    g.operators = first + [o for o in g.operators if not any(o is x for x in gone)]
    # The converter's own notes go, all but the engine's version
    m.metadata = [x for x in (m.metadata or []) if x.name == b'min_runtime_version']; note = S.MetadataT(); note.name = b'reduced_precision_support'
    note.buffer = len(m.buffers); m.buffers.append(S.BufferT()); put[note.buffer] = b'fp16accfp16'; m.metadata.append(note)
    # Only what is still used is written, the big contents after the model, each on a 16-byte line as the engine wants them
    seen = {t.buffer for t in g.tensors} | {x.buffer for x in (m.metadata or [])}; big = []
    for i, x in enumerate(m.buffers):
        d = put.get(i) or (b[x.offset:x.offset + x.size] if (x.offset or 0) > 1 else None if x.data is None else bytes(x.data)); x.offset = x.size = 0; x.data = None
        if i not in seen or not d: continue
        if len(d) >= 1024: big.append((x, d))
        else: x.data = np.frombuffer(d, np.uint8)
    def pack():
        f = flatbuffers.Builder(1 << 20); f.Finish(m.Pack(f), b'TFL3'); return bytes(f.Output())
    for x, d in big: x.offset, x.size = 1 << 40, len(d)
    head = len(pack()); at = head = -(-head // 16) * 16
    for x, d in big: x.offset = at; at = -(-(at + len(d)) // 16) * 16
    out = bytearray(pack()); assert len(out) <= head
    for x, d in big: out += bytes(x.offset - len(out)) + d
    return bytes(out + bytes(-len(out) % 16))


if __name__ == '__main__':
    a = open(sys.argv[1], 'rb').read(); o = shrink(a, '--16' not in sys.argv); open(sys.argv[2], 'wb').write(o); print(sys.argv[1].replace('\\', '/').split('/')[-1], f'{len(a) / 1e6:.1f} -> {len(o) / 1e6:.1f} MB')
