"""Builds Pip's 3D model: solid shapes blended together, painted by position, bound to a skeleton."""
import numpy as np, struct
from skimage.measure import marching_cubes

# --- skeleton: name, parent, rest position (y up, z toward the viewer, x to the viewer's right)
J = []
def joint(name, parent, x, y, z): J.append((name, parent, np.array([x, y, z], float)))
joint('hips', None, 0, 1.34, 0); joint('spine', 'hips', 0, 1.70, 0); joint('chest', 'spine', 0, 2.08, 0)
joint('neck', 'chest', 0, 2.48, 0); joint('head', 'neck', 0, 2.82, 0.0); joint('jaw', 'head', 0, 3.16, 0.10)
A = np.radians(72)
for s, n in ((-1, 'L'), (1, 'R')):
    joint('ear' + n, 'head', s * 0.58, 3.78, -0.15); joint('earTip' + n, 'ear' + n, s * 0.92, 4.27, -0.27)
    d = np.array([s * np.sin(A), -np.cos(A), 0]); sh = np.array([s * 0.30, 2.30, 0]); el = sh + d * 0.60; wr = el + d * 0.52; fi = wr + d * 0.17
    joint('arm' + n, 'chest', *sh); joint('fore' + n, 'arm' + n, *el); joint('paw' + n, 'fore' + n, *wr); joint('toes' + n, 'paw' + n, *fi)
    joint('leg' + n, 'hips', s * 0.27, 1.22, 0); joint('shin' + n, 'leg' + n, s * 0.35, 0.72, 0.07); joint('foot' + n, 'shin' + n, s * 0.37, 0.22, -0.03)
P0 = np.array([.30, 2.30, 0]) + np.array([np.sin(A), -np.cos(A), 0]) * 1.30
TAIL = [np.array([0, 1.08 + 0.02 * i, -0.30 - 0.50 * i]) for i in range(6)]
for i, p in enumerate(TAIL): joint(f'tail{i}', 'hips' if i == 0 else f'tail{i-1}', *p)
joint('knot', 'neck', -0.46, 2.55, 0.0)
joint('scarfA', 'knot', -0.56, 2.53, 0.0); joint('scarfB', 'knot', -0.54, 2.46, 0.0)
joint('glasses', 'head', 0, 3.40, .85); joint('card', 'pawR', P0[0] + .10, P0[1] - .05, .16)
IDX = {n: i for i, (n, _, _) in enumerate(J)}; P = {n: p for n, _, p in J}

# --- solids
def ell(p, c, r):
    q = p - np.array(c); r = np.array(r, float); k0 = np.linalg.norm(q / r, axis=-1); k1 = np.linalg.norm(q / r**2, axis=-1)
    return k0 * (k0 - 1) / np.maximum(k1, 1e-9)
def cone(p, a, b, ra, rb):
    a, b = np.array(a, float), np.array(b, float); ab = b - a; t = np.clip(((p - a) @ ab) / (ab @ ab), 0, 1)
    return np.linalg.norm(p - a - t[..., None] * ab, axis=-1) - (ra + (rb - ra) * t)
def blend(ds, k):
    d = np.stack(ds); m = d.min(0); w = np.exp(-k * (d - m)); return m - np.log(w.sum(0)) / k, w / w.sum(0)

def mesh(f, lo, hi, h):
    lo, hi = np.array(lo, float), np.array(hi, float); n = np.ceil((hi - lo) / h).astype(int) + 1
    g = np.stack(np.meshgrid(*[lo[i] + h * np.arange(n[i]) for i in range(3)], indexing='ij'), -1)
    d = np.stack([f(g[i]) for i in range(n[0])]); v, t, _, _ = marching_cubes(d, 0, spacing=(h, h, h)); v += lo
    for _ in range(3): # settle vertices on the true surface
        e = 1e-3; grad = np.stack([(f(v + e * np.eye(3)[i]) - f(v - e * np.eye(3)[i])) / (2 * e) for i in range(3)], -1)
        v -= (f(v) / np.maximum((grad**2).sum(-1), .2))[:, None] * grad
    e = 4e-3; grad = np.stack([(f(v + e * np.eye(3)[i]) - f(v - e * np.eye(3)[i])) for i in range(3)], -1)
    return v, t[:, ::-1], grad / np.linalg.norm(grad, axis=-1, keepdims=True)

out = [] # (verts, tris, normals, uv, material, bone ids, weights)
def add(v, t, n, uv, mat, w):
    """w: dict bone -> weight array"""
    names = list(w); W = np.stack([np.broadcast_to(w[k], len(v)) for k in names], -1).astype(float); ids = np.array([IDX[k] for k in names])
    order = np.argsort(-W, -1)[:, :4]; ww = np.take_along_axis(W, order, -1); ii = ids[order]
    if ww.shape[1] < 4: pad = 4 - ww.shape[1]; ww = np.pad(ww, ((0, 0), (0, pad))); ii = np.pad(ii, ((0, 0), (0, pad)))
    out.append((v, t, n, uv, np.full(len(v), mat), ii, ww / ww.sum(-1, keepdims=True)))
smooth = lambda a, b, x: (lambda t: t * t * (3 - 2 * t))(np.clip((x - a) / (b - a), 0, 1))

# --- body: one skin over torso and limbs
prims = [] # (sdf, bone)
def seg(a, b, ra, rb, bone): prims.append((lambda p, a=a, b=b, ra=ra, rb=rb: cone(p, a, b, ra, rb), bone))
seg((0, 1.18, .02), (0, 1.42, .04), .50, .50, 'hips'); seg((0, 1.50, .04), (0, 1.95, .03), .485, .355, 'spine'); seg((0, 2.0, .03), (0, 2.38, 0), .345, .22, 'chest'); seg((0, 2.42, 0), (0, 2.78, 0), .20, .18, 'neck')
for s, n in ((-1, 'L'), (1, 'R')):
    seg(P['leg' + n], P['shin' + n], .39, .235, 'leg' + n); seg(P['shin' + n], P['foot' + n], .195, .120, 'shin' + n)
    f = P['foot' + n]; seg(f + [0, -.08, 0], f + [s * .015, -.10, .26], .13, .125, 'foot' + n)
    for k in (-1, 0, 1): seg(f + [k * .088, -.12, .24], f + [k * .096, -.125, .33 - .025 * abs(k)], .082, .086, 'foot' + n)
    d = (P['fore' + n] - P['arm' + n]); d /= np.linalg.norm(d); side = np.array([-d[1], d[0], 0]) * s
    seg(P['arm' + n], P['fore' + n], .195, .150, 'arm' + n); seg(P['fore' + n], P['paw' + n], .150, .110, 'fore' + n)
    w = P['paw' + n]; prims.append((lambda p, c=w + d * .15: ell(p, c, (.165, .165, .12)), 'paw' + n))
    for k, a in enumerate((-66, -22, 22, 66)):
        a = np.radians(a); q = d * np.cos(a) + side * np.sin(a); seg(w + d * .15 + q * .12, w + d * .15 + q * (.335 if abs(a) < .5 else .285), .060, .086, 'toes' + n)
def body(p): return blend([f(p) for f, _ in prims], 24)[0]
v, t, n = mesh(body, (-2.05, -.06, -.55), (2.05, 2.95, .62), .042)
# the ground cuts the soles flat
v[:, 1] = np.maximum(v[:, 1], 0)
_, w = blend([f(v) for f, _ in prims], 13)
bw = {}
for (f, b), row in zip(prims, w): bw[b] = bw.get(b, 0) + row
ang = np.arctan2(v[:, 0], v[:, 2] + .06)
front = np.abs(v[:, 0]) - np.interp(v[:, 1], [.9, 1.0, 1.35, 1.8, 2.2, 2.5], [0, .28, .42, .36, .25, .17]) # cream belly
limb = sum(bw.get(k + n, 0) for k in ('leg', 'shin', 'foot', 'arm', 'fore', 'paw', 'toes') for n in 'LR')
cream = np.where(v[:, 2] > 0, front, .3) + .8 * np.clip(limb - .45, 0, 1)
sock = np.full(len(v), .4)
for s, nn in ((-1, 'L'), (1, 'R')):
    a, b = P['fore' + nn], P['paw' + nn]; ax = b - a; L = np.linalg.norm(ax); ax /= L; q = v - a; al = q @ ax; r = q - al[:, None] * ax
    th = np.arctan2(r[:, 2], r @ np.array([-ax[1], ax[0], 0])); zig = .075 * np.abs(((th / np.pi * 2.5 + .25) % 1) * 2 - 1)
    arm = bw['arm' + nn] + bw['fore' + nn] + bw['paw' + nn] + bw['toes' + nn]
    sock = np.where(arm > .5, (.20 + zig) - al, sock)
    leg = bw['leg' + nn] + bw['shin' + nn] + bw['foot' + nn]; q = v - P['foot' + nn]; th = np.arctan2(q[:, 0], q[:, 2]); zig = .09 * np.abs(((th / np.pi * 2.5 + .25) % 1) * 2 - 1)
    sock = np.where(leg > .5, v[:, 1] - (.47 + zig), sock)
skin = np.stack([cream, sock], -1)

n0 = n
# --- the same skin on all fours, sitting and curled up: each sculpted right where its pose puts it
from scipy.sparse import coo_matrix
ids = np.array([IDX[k] for k in bw]); wv = np.stack([bw[k] for k in bw], -1)
def bound(names, W):
    """four strongest bones per vertex, weights in 255ths as they are stored"""
    o = np.argsort(-W, -1)[:, :4]; w = np.take_along_axis(W, o, -1); w = np.round(w / w.sum(-1, keepdims=True) * 255).astype(int); w[:, 0] += 255 - w.sum(-1); return np.array([IDX[k] for k in names])[o], w
B0, W0 = bound(list(bw), wv)
e_ = np.concatenate([t[:, [0, 1]], t[:, [1, 2]], t[:, [2, 0]]]); e_ = np.concatenate([e_, e_[:, ::-1]]); A_ = coo_matrix((np.ones(len(e_)), (e_[:, 0], e_[:, 1])), shape=(len(v),) * 2).tocsr(); deg = np.asarray(A_.sum(1)).ravel()[:, None]
def soft(p, parts, k): return blend([f(p) for f in parts], k)[0]
C = lambda a, b, ra, rb: (lambda p: cone(p, a, b, ra, rb))
E = lambda c, r: (lambda p: ell(p, c, r))
def paw(x, z, wide=.205, y=0., ahead=0.): # a foot with three toes, flat on the floor and pointing ahead
    d = np.array([np.sin(ahead), 0, np.cos(ahead)]); e = np.array([d[2], 0, -d[0]]); c = np.array([x, .125 + y, z]); r = wide / .205
    return [E(c + d * .10, (.205 * r, .135, .245 * r if abs(ahead) < .8 else .205 * r))] + [E(c + d * (.245 - .02 * abs(k)) + e * k * .118 * r + [0, -.025, 0], (.082 * r, .098, .10)) for k in (-1, 0, 1)]
ARM, LEG = ('arm', 'fore', 'paw', 'toes'), ('leg', 'shin', 'foot')
def sculpt(name, own, trunk, limbs, spine, hold, paint, k=(14, 26, 20)):
    """limbs: (bones, solids, the line its skin starts from, spots its bones move to). Returns what the file needs."""
    pose = [l.split() for l in open(name + '.txt')]; turn = np.radians(float(pose[0][0])) if own else 0.; G = np.array([[float(x) for x in l] for l in pose[1:]]).reshape(-1, 4, 4)
    Y = np.array([[np.cos(turn), 0, np.sin(turn)], [0, 1, 0], [-np.sin(turn), 0, np.cos(turn)]]) # his own axes to the room's
    M4 = np.einsum('vk,vkij->vij', W0 / 255, G[B0]); posed = (np.einsum('vij,vj->vi', M4[:, :3, :3], v) + M4[:, :3, 3]) @ Y; q = posed.copy()
    here = lambda n: (G[IDX[n]] @ np.append(P[n], 1))[:3] @ Y
    solids = [l[1] for l in limbs]; own_ = np.stack([sum(bw.get(n, 0) for n in l[0]) > .5 for l in limbs]) # a limb's skin only knows its own limb, so crossed paws stay two paws
    other = own_.any(0) & ~own_
    def whole(p):
        d = soft(p, trunk, k[0])
        for l, no in zip(solids, other): d = np.where(no, d, blend([d, soft(p, l, k[1])], k[2])[0])
        return d
    def together(p):
        d = soft(p, trunk, k[0])
        for l in solids: d = np.minimum(d, soft(p, l, k[1]))
        return d
    def bring(names, src, dst): # moves the skin along a limb from the bones' line to the sculpted one
        nonlocal q
        m = sum(bw.get(n, 0) for n in names); a = np.array(src); b = np.array(dst, float); best = np.full(len(q), 9.); at = np.zeros((len(q), 3)); to = np.zeros((len(q), 3))
        for i in range(len(a) - 1):
            ab = a[i + 1] - a[i]; u = np.clip(((posed - a[i]) @ ab) / (ab @ ab), 0, 1); c = a[i] + u[:, None] * ab; d = np.linalg.norm(posed - c, axis=1); near = d < best
            x, z = ab / np.linalg.norm(ab), (b[i + 1] - b[i]) / np.linalg.norm(b[i + 1] - b[i]); r = posed - c; ax = np.cross(x, z); cs = x @ z # turned with the limb, not only moved
            r = r * cs + np.cross(ax, r) + np.outer(r @ ax, ax) / (1 + cs) if cs > -.9 else r
            best[near] = d[near]; at[near] = posed[near]; to[near] = (b[i] + u[:, None] * (b[i + 1] - b[i]) + r)[near]
        q += m[:, None] * (to - at)
    for bones, _, line in limbs: bring(bones, [here(n) for n in bones], line)
    bring(['hips', 'spine', 'chest', 'neck'], [here(n) for n in ('hips', 'spine', 'chest', 'neck')], spine)
    def slope(p, e=2e-3): return np.stack([(whole(p + e * np.eye(3)[i]) - whole(p - e * np.eye(3)[i])) / (2 * e) for i in range(3)], -1)
    def settle(p, rounds):
        for _ in range(rounds):
            g = slope(p); p = p - (np.clip(whole(p), -.12, .12) / np.maximum((g ** 2).sum(-1), .3))[:, None] * g
        return p
    for r in range(160): q = settle(q + .5 * (A_ @ q / deg - q), 1)
    q = settle(q, 4); nq = slope(q); nq /= np.linalg.norm(nq, axis=-1, keepdims=True); q[:, 1] = np.maximum(q[:, 1], 0)
    tri = np.linalg.norm(np.cross(q[t[:, 1]] - q[t[:, 0]], q[t[:, 2]] - q[t[:, 0]]), axis=1) / 2; print(name, 'largest triangle', tri.max().round(4), 'usual', np.median(tri).round(5), 'off the sculpture by', np.abs(whole(q))[q[:, 1] > .01].max().round(4))
    limb = np.min([soft(q, l, 26) for l in solids], 0) - soft(q, trunk, 14)
    cream, sock, across = paint(q, nq, limb); crease = np.clip(1 - together(q + .16 * nq) / .16, 0, 1)
    # its own binding: every bone holds the part of the sculpture it moves, softly at the joints
    _, hw = blend([f(q) for f, _ in hold], 11); names = sorted({b for _, b in hold}); held = np.stack([sum(w for (_, b), w in zip(hold, hw) if b == n) for n in names], -1)
    for l, no in zip(limbs, other): held[np.ix_(no, [n in l[0] for n in names])] = 0 # legs that touch still move apart
    b4, w4 = bound(names, held + 1e-9)
    return q @ Y.T, nq @ Y.T, np.stack([cream, sock], -1), np.stack([across, crease], -1), b4, w4
mine = lambda names, n: sum(bw.get(k + n, 0) for k in names) > .5
zigzag = lambda q, x, z, high: high * np.abs(((np.arctan2(q[:, 0] - x, q[:, 2] - z - .3 * (q[:, 1] < .3)) / np.pi * 2 + .25) % 1) * 2 - 1)
def socks(q, spots): # (bones, side, x, z, height): dark up to a ragged edge; and how far across the paw, for the toes
    sock = np.full(len(q), .4); across = np.full(len(q), 9.)
    for names, n, x, z, h in spots:
        m = mine(names, n); sock = np.where(m, q[:, 1] - h - zigzag(q, x, z, .085), sock); across = np.where(m & (q[:, 2] > z + .1), q[:, 0] - x, across)
    return sock, across
SIDES = ((-1, 'L'), (1, 'R'))
def shoulders(l, n): return [(f, b + n) for f, b in zip(l, ('arm', 'fore', 'fore'))] + [(f, 'paw' + n) for f in l[3:]]
def haunch(l, n): return [(f, b + n) for f, b in zip(l, ('leg', 'leg', 'shin'))] + [(f, 'foot' + n) for f in l[3:]]
shapes = []

# standing
z0 = .70; zb = {'L': -.66, 'R': -.28}; limbs = []; hold = [(C((0, 1.14, -.25), (0, 1.16, .02), .34, .33), 'hips'), (C((0, 1.24, .10), (0, 1.32, .26), .33, .33), 'spine'), (C((0, 1.42, .44), (0, 1.80, .42), .38, .27), 'chest'), (C((0, 2.0, .38), (0, 2.3, .36), .22, .2), 'neck')]
for s, n in SIDES:
    l = [C((s * .27, 1.62, .48), (s * .385, 1.12, .66), .20, .215), C((s * .385, 1.12, .66), (s * .40, .62, z0), .215, .185), C((s * .40, .62, z0), (s * .40, .24, z0), .170, .128)] + paw(s * .40, z0); hold += shoulders(l, n)
    limbs.append(([k + n for k in ARM], l, [(s * .30, 1.62, .50), (s * .385, 1.08, .66), (s * .40, .22, z0), (s * .40, .12, z0 + .14)]))
    zf = zb[n]; kn = np.array([s * .36, .66, zf * .45 + .02])
    l = [E((s * .32, .99, -.14), (.27, .42, .34)), C((s * .36, .88, -.17), kn + [0, .03, 0], .25, .205), C(kn - [0, .06, 0], (s * .36, .27, zf - .01), .130, .112)] + paw(s * .36, zf, .195); hold += haunch(l, n)
    limbs.append(([k + n for k in LEG], l, [(s * .29, 1.02, -.13), (s * .36, .66, zf * .45 + .02), (s * .36, .22, zf)]))
def paint(q, nq, limb):
    chest = np.where((q[:, 2] > .2) & (nq[:, 2] >= .15), np.abs(q[:, 0]) - np.interp(q[:, 1], [.7, 1.0, 1.4, 1.75, 2.1], [.26, .30, .40, .34, .24]), .3); under = np.maximum(np.maximum(q[:, 1] - 1.05, np.abs(q[:, 0]) - .34), nq[:, 1] + .1)
    return np.maximum(np.minimum(chest, under), -limb), *socks(q, [(ARM, n, s * .40, z0, .60) for s, n in SIDES] + [(LEG, n, s * .36, zb[n], .46) for s, n in SIDES])
shapes.append(sculpt('stand', True, [C((0, 2.10, .36), (0, 1.72, .40), .22, .29), E((0, 1.36, .54), (.42, .54, .40)), C((0, 1.62, .26), (0, 1.16, -.20), .30, .35), C((0, 1.16, .40), (0, 1.13, -.10), .34, .33)], limbs, [(0, 1.14, -.16), (0, 1.27, .22), (0, 1.45, .52), (0, 2.05, .40)], hold, paint))

# sitting: a pear, front legs together, a round thigh each side with the foot out in front
zs = .56; limbs = []; hold = [(C((0, .52, -.35), (0, .62, -.15), .50, .48), 'hips'), (C((0, .85, -.12), (0, 1.0, -.05), .44, .40), 'spine'), (C((0, 1.18, .0), (0, 1.45, .02), .36, .28), 'chest'), (C((0, 1.62, -.03), (0, 1.95, -.05), .21, .2), 'neck')]
for s, n in SIDES:
    l = [C((s * .20, 1.28, .16), (s * .21, .98, .38), .19, .185), C((s * .21, .98, .38), (s * .19, .56, zs - .03), .180, .150), C((s * .19, .56, zs - .03), (s * .18, .24, zs), .145, .125)] + paw(s * .185, zs, .175); hold += shoulders(l, n)
    limbs.append(([k + n for k in ARM], l, [(s * .22, 1.30, .18), (s * .21, .94, .39), (s * .18, .22, zs), (s * .18, .12, zs + .14)]))
    l = [E((s * .46, .50, -.08), (.27, .47, .47)), C((s * .50, .42, .04), (s * .52, .30, .20), .30, .22), C((s * .52, .22, .12), (s * .53, .15, .34), .16, .125)] + paw(s * .53, .40, .185); hold += haunch(l, n)
    limbs.append(([k + n for k in LEG], l, [(s * .42, .60, -.15), (s * .52, .45, .15), (s * .53, .16, .38)]))
def paint(q, nq, limb):
    chest = np.where((q[:, 2] > -.1) & (nq[:, 2] > .05), np.abs(q[:, 0]) - np.interp(q[:, 1], [0, .5, 1.0, 1.3, 1.6, 1.95], [.38, .36, .30, .30, .25, .18]), .3)
    sock, across = socks(q, [(ARM, n, s * .185, zs, .52) for s, n in SIDES] + [(LEG, n, s * .53, .40, .20) for s, n in SIDES]); hind = mine(LEG, 'L') | mine(LEG, 'R')
    sock = np.where(hind, np.maximum(q[:, 1] - .27, .20 + .25 * q[:, 1] - q[:, 2]), sock); return np.maximum(chest, -limb), sock, across
shapes.append(sculpt('sit', True, [C((0, 1.95, -.05), (0, 1.55, -.02), .19, .24), C((0, 1.40, .04), (0, .95, -.04), .29, .38), E((0, .56, -.22), (.50, .54, .48))], limbs, [(0, .55, -.30), (0, .95, -.05), (0, 1.30, .02), (0, 1.80, -.04)], hold, paint))

# curled up, in the room's own axes: a round back, chin on crossed paws, hind feet out of sight behind
back = [E((.55, .76, -.32), (1.14, .86, .84)), C((-.10, .55, -.10), (-.56, .45, -.02), .54, .34), C((-.56, .42, -.02), (-.86, .50, .0), .26, .2)]
arms = {'L': [C((-.72, .40, .10), (-1.42, .24, .42), .26, .20), C((-1.42, .22, .42), (-.86, .17, .84), .195, .15), C((-.86, .17, .84), (-.70, .15, .92), .15, .14)] + paw(-.62, .93, .18, ahead=1.35),
        'R': [C((-.20, .40, .25), (.10, .24, .62), .26, .20), C((.10, .24, .62), (-.56, .32, .90), .195, .15), C((-.56, .32, .90), (-.72, .36, .95), .14, .13)] + paw(-.84, .99, .17, y=.24, ahead=-1.2)}
legs = {n: [E((x, .42, -.72), (.30, .36, .34)), C((x, .32, -.80), (x, .24, -.98), .2, .16), C((x, .2, -.98), (x, .14, -1.06), .14, .12)] + [E((x, .10, -1.10), (.16, .10, .16))] for x, n in ((.35, 'L'), (.85, 'R'))}
line = {'L': [(-.72, .40, .10), (-1.42, .23, .42), (-.72, .16, .92), (-.52, .14, .98)], 'R': [(-.20, .40, .25), (.10, .24, .62), (-.72, .36, .95), (-.94, .36, 1.03)]}
hold = [(E((.90, .70, -.32), (.74, .78, .78)), 'hips'), (E((.42, .76, -.30), (.62, .82, .78)), 'spine'), (E((-.05, .60, -.15), (.55, .60, .60)), 'chest'), (back[2], 'neck')]
for s, n in SIDES: hold += shoulders(arms[n], n) + haunch(legs[n], n)
def paint(q, nq, limb):
    sock = np.full(len(q), .4); across = np.full(len(q), 9.)
    for n, a, b in (('L', (-1.42, .22, .42), (-.70, .15, .92)), ('R', (.10, .24, .62), (-.72, .36, .95))):
        a, b = np.array(a), np.array(b); u = (b - a) / np.linalg.norm(b - a); r = q - a; al = r @ u; w = np.cross(u, [0, 1, 0]); th = np.arctan2(r[:, 1], r @ w)
        m = mine(ARM, n); sock = np.where(m, .50 + .08 * np.abs(((th / np.pi * 2 + .25) % 1) * 2 - 1) - al, sock); across = np.where(m & (al > .9), r @ w, across)
    for n in 'LR': sock = np.where(mine(LEG, n), q[:, 2] + .98, sock)
    return np.full(len(q), .3), sock, across
shapes.append(sculpt('sleep', False, back, [([k + n for k in ARM], arms[n], line[n]) for n in 'LR'] + [([k + n for k in LEG], legs[n], [(x, .42, -.70), (x, .28, -.90), (x, .13, -1.06)]) for x, n in ((.35, 'L'), (.85, 'R'))], [(.80, .62, -.30), (.35, .68, -.28), (-.12, .58, -.12), (-.72, .52, .0)], hold, paint))
fours = {} # part number -> what each shape has for its vertices
taken = np.zeros(len(t), bool)
def part(tris, uv, mat):
    used, back = np.unique(tris, return_inverse=True); fours[len(out)] = [[a[used] for a in shape] for shape in shapes]; add(v[used], back.reshape(-1, 3), n0[used], uv[used], mat, {k: np.asarray(w)[used] for k, w in bw.items()})
for s, nn in ((-1, 'L'), (1, 'R')):
    w0 = P['paw' + nn]; d = (w0 - P['fore' + nn]); d /= np.linalg.norm(d); side = np.array([-d[1], d[0], 0]) * s; al = (v - w0) @ d
    pick = ((bw['paw' + nn] + bw['toes' + nn] > .6) & (al > .0))[t].all(-1); taken |= pick; part(t[pick], np.stack([(v - w0) @ side, al], -1), 8)
part(t[~taken], skin, 0)

# --- head
def cheeks(p): return [cone(p, (s * .62, 3.20, .06), (s * .93, 3.20, .05), .27, .12) for s in (-1, 1)] + [cone(p, (s * .60, 3.08, .10), (s * .88, 3.06, .07), .24, .12) for s in (-1, 1)]
def head(p):
    skull, _ = blend([ell(p, (0, 3.50, -.02), (.85, .69, .72)), ell(p, (0, 3.09, .08), (.93, .44, .64)), ell(p, (0, 3.10, .72), (.32, .15, .36))], 14)
    d, _ = blend([skull] + cheeks(p), 26)
    return d
v, t, n = mesh(head, (-1.35, 2.50, -.85), (1.35, 4.44, 1.20), .038)
jaw = smooth(3.06, 2.90, v[:, 1]) * smooth(.05, .5, v[:, 2])
add(v, t, n, v[:, :2], 1, {'head': 1 - jaw, 'jaw': jaw})
nose = lambda p: ell(np.stack([p[..., 0] * (1 - 8 * np.clip(p[..., 1] - 3.160, -.09, .03)), p[..., 1], p[..., 2]], -1), (0, 3.134, 1.045), (.108, .060, .072)) # a soft triangle
v, t, n = mesh(nose, (-.18, 3.02, .93), (.18, 3.28, 1.19), .018); add(v, t, n, v[:, :2], 2, {'head': 1.})

# --- swept shapes
def grid(pt, nu, nv, closed=False):
    """pt(u, v) -> xyz; a sheet or a tube."""
    u, w = np.meshgrid(np.linspace(0, 1, nu), np.linspace(0, 1, nv), indexing='ij'); p = pt(u.ravel(), w.ravel())
    i = np.arange(nu * nv).reshape(nu, nv); a, b, c, d = i[:-1, :-1].ravel(), i[1:, :-1].ravel(), i[1:, 1:].ravel(), i[:-1, 1:].ravel()
    t = np.concatenate([np.stack([a, b, c], -1), np.stack([a, c, d], -1)]); e = 1e-3
    uu, ww = u.ravel(), w.ravel(); du = pt(np.minimum(uu + e, 1), ww) - pt(np.maximum(uu - e, 0), ww); dv = pt(uu, np.minimum(ww + e, .999)) - pt(uu, np.maximum(np.minimum(ww, .998) - e, 0))
    n = np.cross(du, dv); n /= np.maximum(np.linalg.norm(n, axis=-1, keepdims=True), 1e-9); return p, t, n, uu, ww

# pointed locks: two on each cheek, two on the crown
def lock(pts, radii):
    from scipy.interpolate import PchipInterpolator
    pts, k = np.array(pts, float), np.linspace(0, 1, len(pts)); C, R = PchipInterpolator(k, pts), PchipInterpolator(k, radii)
    def pt(u, v):
        d = C(v, 1); side = np.stack([-d[:, 1], d[:, 0], 0 * v], -1); side /= np.linalg.norm(side, axis=-1, keepdims=True); a = u * 2 * np.pi
        return C(v) + R(v)[:, None] * (side * np.cos(a)[:, None] + np.array([0, 0, .8]) * np.sin(a)[:, None])
    p, t, n, u, v = grid(pt, 17, 21); n = np.where(((p - C(v)) * n).sum(-1, keepdims=True) < 0, -n, n); add(p, t, n, p[:, :2], 1, {'head': 1.})
for s in (-1, 1):
    lock([(s * .72, 3.225, .06), (s * .93, 3.205, .05), (s * 1.08, 3.195, .04), (s * 1.205, 3.232, .03)], [.21, .150, .078, .004])
    lock([(s * .66, 3.05, .10), (s * .84, 3.040, .08), (s * .98, 3.040, .06), (s * 1.085, 3.072, .05)], [.21, .140, .072, .004])
lock([(.03, 4.06, .15), (.01, 4.17, .17), (-.03, 4.245, .19), (-.085, 4.285, .20)], [.10, .066, .036, .003])
lock([(.12, 4.06, .15), (.12, 4.14, .17), (.10, 4.195, .18), (.05, 4.225, .19)], [.09, .058, .030, .003])

# ears: traced seen from the front. A soft lobe folds over the crown side, a cup opens towards the cheek
from scipy.interpolate import PchipInterpolator
def curve(pts): # a smooth line close to the traced points, through both ends
    from scipy.interpolate import splprep, splev
    pts = np.array(pts); w = np.ones(len(pts)); w[[0, -1]] = 50; k, _ = splprep(pts.T, w=w, s=len(pts) * 9e-5); return lambda v: np.stack(splev(v, k), -1)
CROWN = curve([(.02, 3.86), (.15, 4.13), (.26, 4.265), (.50, 4.455), (.75, 4.60), (1.0, 4.735), (1.20, 4.825), (1.262, 4.848), (1.30, 4.835)])
CHEEK = curve([(.80, 3.20), (.97, 3.355), (1.12, 3.51), (1.25, 3.75), (1.33, 4.0), (1.372, 4.3), (1.366, 4.5), (1.340, 4.7), (1.325, 4.79), (1.30, 4.835)])
FOLD = curve([(.50, 3.62), (.65, 3.895), (.72, 4.03), (.83, 4.24), (.94, 4.42), (1.05, 4.58), (1.17, 4.71), (1.245, 4.775)])
fold = FOLD(np.linspace(0, 1, 400)); rim = CHEEK(np.linspace(0, 1, 400)); crown = CROWN(np.linspace(0, 1, 400))
near = lambda q, c: np.sqrt(((q[:, None] - c[None]) ** 2).sum(-1)).min(1)
def ear(s, back):
    def pt(u, v):
        v = v ** .9; a, b = CROWN(v), CHEEK(v); q = a + (b - a) * u[:, None]; round_ = np.sqrt(np.maximum(0, 1 - (u * 2 - 1) ** 2)); thin = 1 - v ** 3
        side = np.interp(u, [0, .45, .62, 1], [0, .13, -.10, .02]) # the lobe stands proud, the cup sinks
        z = -.12 - .34 * (q[:, 1] - 3.8) + thin * (-.30 * round_ if back else side)
        return np.stack([s * q[:, 0], q[:, 1], z], -1)
    return pt
for s, nn in ((-1, 'L'), (1, 'R')):
    for back in (True, False):
        p, t, n, u, v = grid(ear(s, back), 33, 47); n = np.where((n[:, 2:3] < 0) != back, -n, n); q = np.stack([p[:, 0] * s, p[:, 1]], -1)
        i = np.sqrt(((q[:, None] - fold[None]) ** 2).sum(-1)).argmin(1); d = np.gradient(fold, axis=0)[i]; r = q - fold[i]
        inside = np.sign(r[:, 0] * d[:, 1] - r[:, 1] * d[:, 0]) * np.linalg.norm(r, axis=1) # + in the cup
        tip = smooth(4.0, 4.8, .55 * q[:, 0] + .83 * q[:, 1] - .2)
        add(p, t, n, np.stack([inside, np.minimum(near(q, rim), near(q, crown) + .5 * (inside < 0))], -1), 3 if back else 4, {'ear' + nn: 1 - tip, 'earTip' + nn: tip})

# tail: a plume round a straight core
CORE = np.linspace(0, 1, 14); RAD = np.array([.30, .43, .53, .60, .65, .675, .685, .675, .645, .585, .485, .345, .175, .010])
rad = PchipInterpolator(CORE, RAD); TL = 3.05
def tail(u, v):
    a = u * 2 * np.pi; r = rad(v); return np.stack([r * np.sin(a) * .92, 1.08 + .12 * v + r * (np.cos(a) * np.where(np.cos(a) > 0, .72, 1.12)), -.20 - TL * v], -1)
p, t, n, u, v = grid(tail, 49, 65); z = -p[:, 2]
if (n[len(n)//2] @ (p[len(n)//2] - [0, 1.12, p[len(n)//2][2]])) < 0: n = -n
tz = np.array([-q[2] for q in TAIL]); w = {}
for i in range(6):
    lo = smooth(tz[i] - .62, tz[i] + .62, z) if i else 1.; hi = smooth(tz[i + 1] - .62, tz[i + 1] + .62, z) if i < 5 else 0.; w[f'tail{i}'] = np.clip(lo - hi, 0, 1)
add(p, t, n, np.stack([u, v], -1), 5, w)

# scarf: a rolled band, a bib over the chest, a knot with two leaves
def band(u, v):
    a, b = u * 2 * np.pi, v * 2 * np.pi; R = .32 + .03 * np.cos(a); r = .15 + .02 * np.sin(2 * a + 1)
    return np.stack([(R + r * np.cos(b)) * np.sin(a) * 1.06, 2.61 + r * np.sin(b) * 1.05 - .10 * np.cos(a), .02 + (R + r * np.cos(b)) * np.cos(a)], -1)
p, t, n, u, v = grid(band, 57, 17); c = np.stack([.30 * np.sin(u * 2 * np.pi), 2.61 - .10 * np.cos(u * 2 * np.pi), .02 + .30 * np.cos(u * 2 * np.pi)], -1)
n = np.where(((p - c) * n).sum(-1, keepdims=True) < 0, -n, n); add(p, t, n, np.stack([u, v], -1), 6, {'neck': .75, 'chest': .25})
def bib(u, v):
    a = (u * 2 - 1) * np.radians(88); top = np.stack([.47 * np.sin(a), 2.56 - .06 * np.cos(a), .03 + .47 * np.cos(a)], -1)
    bot = np.array([.24, 2.06, .46]); vv = v ** 1.25; x = top * (1 - vv)[:, None] + bot * vv[:, None]; x[:, 1] -= .10 * np.sin(np.pi * v); x[:, 2] += .10 * np.sin(v * np.pi * .8) * np.cos(a); return x
p, t, n, u, v = grid(bib, 33, 17); n = np.where(n[:, 2:3] < 0, -n, n); add(p, t, n, np.stack([u, v], -1), 6, {'chest': .75, 'neck': .25})
knot = lambda q: ell(q, (-.48, 2.54, .01), (.115, .135, .11)); v, t, n = mesh(knot, (-.68, 2.3, -.2), (-.28, 2.78, .2), .035); add(v, t, n, v[:, :2] * 0 + .5, 6, {'knot': 1.})
for name, d in (('scarfA', (-.90, -.08, .02)), ('scarfB', (-.52, -.80, .06))):
    d = np.array(d); L = .66; d = d / np.linalg.norm(d); o = P[name] + [.05, 0, 0]; sd = np.cross(d, [0, 0, 1.]); sd /= np.linalg.norm(sd)
    def leaf(u, v):
        w =   .19 * np.sin(np.pi * np.clip(v, 0, 1) ** .75) ** .85 + .012; a = u * 2 - 1
        return o + d * (v * L)[:, None] + sd * (a * w)[:, None] + np.array([0, 0, 1.]) * (.05 * (1 - a * a) * np.sin(np.pi * v))[:, None]
    p, t, n, u, v = grid(leaf, 13, 21); n = np.where(n[:, 2:3] < 0, -n, n); add(p, t, n, np.stack([u, v], -1), 7, {name: 1.})

# reading glasses, bent round the face
def rim(s):
    def pt(u, v):
        a, b = u * 2 * np.pi, v * 2 * np.pi; r = .024; x = s * .42 + (.29 + r * np.cos(b)) * np.cos(a); y = 3.40 + (.29 + r * np.cos(b)) * np.sin(a)
        return np.stack([x, y, 0.93 - .42 * x * x + r * np.sin(b)], -1)
    return pt
for s in (-1, 1):
    p, t, n, u, v = grid(rim(s), 41, 9); add(p, t, n, np.stack([u, v], -1), 9, {'glasses': 1.})
bridge = lambda u, v: np.stack([(u * 2 - 1) * .14, 3.46 + .05 * (1 - (u * 2 - 1)**2) + .022 * np.cos(v * 2 * np.pi), 0.93 + .022 * np.sin(v * 2 * np.pi)], -1)
p, t, n, u, v = grid(bridge, 9, 9); add(p, t, n, np.stack([u, v], -1), 9, {'glasses': 1.})
# the chart card, held at its lower corner
c = P['card']; card = lambda u, v: np.stack([c[0] + (u - .5) * 1.10, c[1] + (v - .5) * .86, c[2] + 0 * u], -1)
p, t, n, u, v = grid(card, 2, 2); add(p, t, n * [1, 1, 0] + [0, 0, 1], np.stack([u, v], -1), 10, {'card': 1.})

V = np.concatenate([o[0] for o in out]); off = np.cumsum([0] + [len(o[0]) for o in out]); T = np.concatenate([o[1] + k for o, k in zip(out, off)])
N, UV, M, B, W = (np.concatenate([o[i] for o in out]) for i in (2, 3, 4, 5, 6))
print('verts', len(V), 'tris', len(T), 'joints', len(J))
tiny = lambda n: np.round(np.concatenate([n, np.zeros((len(n), 1))], -1) * 127).astype(np.int8)
def record(p, n, *rest): return np.concatenate([a.view('u1').reshape(len(p), -1) for a in (p.astype('<f4'), n, *rest)], -1)
assert sorted(fours) == list(range(len(fours))) # the body comes first in the file
nm = tiny(N); nm[:, 3] = M; wq = np.round(W * 255).astype(int); wq[:, 0] += 255 - wq.sum(-1)
half = lambda a: np.ascontiguousarray(a).astype('<f2')
with open('pip.mesh', 'wb') as f:
    f.write(struct.pack('<IIII', len(V), len(T) * 3, len(J), sum(len(x[0][0]) for x in fours.values())))
    for name, par, pos in J: f.write(struct.pack('<i3f', IDX[par] if par else -1, *pos))
    f.write(record(V, nm, half(UV), B.astype('u1'), wq.astype('u1')).tobytes())
    for i in range(len(shapes)):
        p, n, uv, more, b4, w4 = (np.ascontiguousarray(np.concatenate([fours[k][i][j] for k in range(len(fours))])) for j in range(6))
        f.write(record(p, tiny(n), half(uv), half(more), b4.astype('u1'), w4.astype('u1')).tobytes())
    assert len(V) < 65536; f.write(T.astype('<u2').tobytes())
print('\n'.join(f'{i} {n}' for i, (n, _, _) in enumerate(J)))
