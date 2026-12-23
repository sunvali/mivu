#include <metal_stdlib>
using namespace metal;

struct Vertex { packed_float3 p; char4 n; half2 uv; uchar4 b, w; }; // n.w is the material
struct Face { // x is the viewer's left eye, y the right
    float2 lid, smile, brow, browTilt; float2 gaze; float wide, open; float mood, round, blush, adore, dark; };
struct Scene { float4x4 view; float4 light; Face face; };
struct Shape { packed_float3 p; char4 n; half2 uv, more; uchar4 b, w; }; // the body as sculpted in another pose; more: across the paw, crease
struct Frag { float4 at [[position]]; float3 rest, n, eye, rn, body; float2 uv; uint m [[flat]]; };

vertex Frag pip_vertex(uint i [[vertex_id]], const device Vertex *vs [[buffer(0)]], constant float4x4 *bones [[buffer(1)]], constant Scene &s [[buffer(2)]],
                       const device Shape *shapes [[buffer(3)]], constant float4x4 *unposed [[buffer(4)]], constant float4 &blend [[buffer(5)]], constant uint2 &shaped [[buffer(6)]], constant float2 &raised [[buffer(7)]]) {
    Vertex v = vs[i]; Frag o; o.rest = v.p; o.uv = float2(v.uv); o.m = uint(v.n.w); o.rn = float3(v.n.xyz) / 127; o.body = float3(9, 0, 0); // across, crease, how far from the upright body
    float arm = 0; for (int k = 0; k < 4; k++) arm += float(v.w[k]) / 255 * (v.b[k] >= 8 && v.b[k] <= 11 ? raised.x : v.b[k] >= 17 && v.b[k] <= 20 ? raised.y : 0); // a raised arm is the upright body's: only that one can open its paw
    float4 worn = blend * (1 - saturate(arm)); float own = i < shaped.x ? 1 - worn.x - worn.y - worn.z : 1; float3 p = 0, n = 0;
    if (own > .001) for (int k = 0; k < 4; k++) { float w = float(v.w[k]) / 255 * own; float4x4 m = bones[v.b[k]]; p += w * (m * float4(float3(v.p), 1)).xyz; n += w * (m * float4(o.rn, 0)).xyz; }
    if (own < .999) {
        float2 uv = o.uv * own, more = 0;
        for (uint j = 0; j < 3; j++) { float share = worn[j]; if (share < .001) continue;
            Shape f = shapes[j * shaped.x + i]; uv += share * float2(f.uv); more += share * float2(f.more);
            for (int k = 0; k < 4; k++) { float w = float(f.w[k]) / 255 * share; uint b = f.b[k]; float4x4 m = bones[b], u = unposed[j * shaped.y + b]; p += w * (m * (u * float4(float3(f.p), 1))).xyz; n += w * (m * (u * float4(float3(f.n.xyz) / 127, 0))).xyz; } }
        if (o.m == 0) o.uv = uv; o.body = float3(more / (1 - own), 1 - own); }
    o.at = s.view * float4(p, 1); o.eye = p; o.n = n; return o;
}

static float3 ink(uint c) { float3 s = float3(c >> 16 & 255, c >> 8 & 255, c & 255) / 255; return s; }
/// 1 inside (d < 0), smooth over one pixel.
static float in(float d) { return saturate(.5 - d / clamp(fwidth(d), 1e-5, .025)); }
static float tri(float x) { return abs(fract(x) * 2 - 1); }
static float hash(float2 p) { return fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453); }

static float heart(float2 p) { // 1 across, its point down
    p = float2(abs(p.x), p.y + .45); return p.x + p.y > .75 ? length(p - float2(.25, .60)) - .30 : max(length(p - float2(0, .85)) - .85, (p.x - p.y) * .707); }

/// The two locks of darker fur inside an ear.
static float tuft(float2 p) {
    const float2 v[14] = { {.55, 3.76}, {.735, 4.01}, {.80, 4.065}, {.89, 4.12}, {1.045, 4.235}, {1.045, 4.13}, {1.02, 4.03}, {.985, 3.94}, {.94, 3.865}, {1.025, 3.87}, {.985, 3.785}, {.92, 3.70}, {.86, 3.65}, {.80, 3.62} };
    float d = dot(p - v[0], p - v[0]), s = 1;
    for (int i = 0, j = 13; i < 14; j = i++) {
        float2 e = v[j] - v[i], w = p - v[i], b = w - e * saturate(dot(w, e) / dot(e, e)); d = min(d, dot(b, b));
        bool a = p.y >= v[i].y, h = p.y < v[j].y, k = e.x * w.y > e.y * w.x; if ((a && h && k) || (!a && !h && !k)) s = -s;
    }
    return s * sqrt(d);
}

/// Traced from the approved drawings laid back onto the head seen straight on; x and y are the head's own.
static float3 paintHead(float3 p, float3 fur, constant Face &f, thread float &flat) {
    const float3 cream = ink(0xFEE4C6), lash = ink(0x100A0A);
    float ax = abs(p.x); int k = p.x < 0 ? 0 : 1;
    float front = smoothstep(-.05, .1, p.z), facing = step(0, p.z);
    // forehead: a darker stripe down to the nose, the light catching the brow bone beside it
    float stripe = ax - .150 - .085 * smoothstep(3.48, 3.84, p.y);
    float3 c = fur * mix(1.0, .965, mix(smoothstep(.10, -.10, stripe), in(stripe), smoothstep(3.95, 3.70, p.y)) * smoothstep(4.12, 3.70, p.y) * front);
    c = mix(c, ink(0xFBA868), .62 * in(-stripe) * smoothstep(.20, .0, stripe) * smoothstep(3.40, 3.62, p.y) * smoothstep(3.90, 3.78, p.y) * front);
    c = mix(c, ink(0xF8A367), in(p.y - 3.262 + 1.1 * p.x * p.x) * in(ax - .2) * front);
    // the cream runs under the eyes, a sliver of fur between, out to a point on the cheek and down along the jaw
    float edge = 3.228 - .083 * smoothstep(.12, .36, ax) + .048 * smoothstep(.44, .68, ax) - .145 * smoothstep(.70, .98, ax) - .5 * max(0.0, ax - .94);
    float jaw = 2.655 + .42 * pow(ax / .985, 2.1);
    float mask = in(max(p.y - edge, jaw - p.y)) * front;
    c = mix(c, cream, mask);
    c = mix(c, ink(0xE9BE98), mask * smoothstep(.055, .0, p.y - jaw) * .75);
    c = mix(c, ink(0xF0603F), f.blush * .42 * smoothstep(.20, .02, length((float2(ax, p.y) - float2(.72, 3.12)) * float2(1, 1.5))) * front);
    float3 behind = c;
    // brows: blunt inside, arched, running out to a point
    float2 b = float2(ax - .42, p.y - 3.82 - f.brow[k]); float t = f.browTilt[k]; b = float2(b.x * cos(t) - b.y * sin(t), b.x * sin(t) + b.y * cos(t));
    float bt = (b.x + .185) / .365, by = b.y - (.012 + .200 * bt - .290 * bt * bt), bw = .038 * pow(saturate(1 - bt), .62) * sqrt(saturate(bt / .13));
    c = mix(c, ink(0x4E2A20), in(max(abs(by) * .9 - bw, max(-bt, bt - 1) * .365)));
    // eyes: leaning almonds, the outer corner higher
    const float2 half_ = float2(.216, .210);
    float2 e = float2(ax - .408, p.y - 3.375), raw = e; e.y -= .17 * e.x;
    float hh = half_.y * (1 + .14 * f.wide), x = e.x / half_.x, r = sqrt(max(0.0, 1 - x * x)), lid = f.lid[k], sm = f.smile[k];
    float shut = -.34 * hh - .40 * hh * r - .16 * hh * x, happy = -.40 * hh + .62 * hh * r - .20 * hh * x;
    float up = mix(hh * r, shut, lid); up += hh * lid * (1 - lid) * (1.3 * r - .85 - .5 * x); // heavy lids stay round and droop outwards: sleepy, never sly
    up = mix(up, happy, sm * sm);
    float low = mix(-hh * pow(r, .86), shut, lid * lid); low = mix(low, happy, sm);
    float inside = max(max(e.y - up, low - e.y), abs(x) - 1);
    float3 white = mix(ink(0xFFF3E2), ink(0xF0DCC8), smoothstep(.06, -.01, up - e.y));
    float2 g = float2(p.x < 0 ? -raw.x : raw.x, raw.y); // back to the viewer's left and right
    const float2 ball = float2(.136, .202);
    float2 q = (g - f.gaze * float2(.102, .070) - float2(0, .024)) / (ball * (1 - .28 * f.wide)); float iris = length(q);
    float3 dark = mix(ink(0x74351D), ink(0x2A120C), smoothstep(-.80, .15, q.y));
    dark = mix(ink(0x120706), dark, smoothstep(-.02, .06, length((q - float2(0, .16)) / float2(.62, .72)) - 1));
    float3 eye = mix(white, dark, in((iris - 1) * .15));
    eye = mix(eye, ink(0xFFE9D0), in(length(q * ball - float2(-.050, .066)) - .028));
    eye = mix(eye, mix(ink(0xE5484D), ink(0xFFB3A8), in(length(g - float2(-.07, .08)) - .028)), in(heart(raw / .36) * .36) * step(.5, f.adore));
    c = mix(c, ink(0xEF8440), in(max(inside - .024, e.y)) * (1 - max(lid, sm)) * mask); // the lower lid
    c = mix(c, eye, in(inside));
    // the lash rides the upper lid, swells towards the outer corner and wraps a little way down behind it
    float2 o = float2(x, e.y / (hh * max(.1, 1 - 1.42 * lid))); float rho = length(o), phi = atan2(o.y, o.x);
    float swell = .034 * smoothstep(3.1, 2.0, phi) + .012 * smoothstep(1.9, .6, phi) + .010 * smoothstep(.22, .0, abs(phi - .06)); swell *= smoothstep(-.80, .45, phi);
    float ring = max((rho - 1) * hh - swell, (.975 - rho) * hh); ring = max(ring, -(phi + .70) * hh);
    float slope = mix(-.40 * hh * lid + hh * (1 - lid), .62 * hh, sm * sm) / half_.x * x / max(r, .10);
    float thick = (.044 + .020 * sm) * pow(r, .5) * (.78 + .32 * x), line = abs(e.y - up) / sqrt(1 + slope * slope) - thick * .62; line = max(line, abs(x) - .995);
    c = mix(c, lash, mix(in(ring), in(line), smoothstep(.07, .16, max(lid, sm))));
    // mouth: a soft w, its corners tucked up into the cheeks
    float mw = mix(.300, .222, f.open) * mix(1, .60, f.round), mx = p.x / mw, cup = exp(-pow(p.x / .062, 2));
    float top = 2.972 + f.mood * mix(.112, .085, f.open) * pow(abs(mx), 2.3) + .022 * cup * (1 - f.round) - .05 * f.round * f.open + .012 * f.open;
    float bottom = top - f.open * .285 * pow(max(0.0, 1 - pow(abs(mx), 1.7)), .80);
    float hole = max(max(p.y - top, bottom - p.y), abs(mx) - 1), open = step(.03, f.open);
    float3 m = mix(ink(0x3E1512), ink(0xD2604E), in(length((p.xy - float2(.03, 2.965 - f.open * .215)) / float2(1.15, .95)) - .135));
    c = mix(c, m, in(hole) * open);
    c = mix(c, mix(ink(0x5B2E22), ink(0x3E1512), open), in(max(abs(p.y - top) * .92 - .0085 * saturate(1.25 - mx * mx), abs(mx) - 1.03)));
    flat = max(in(inside), in(hole) * open) * facing; return mix(behind, c, facing);
}

static float n_rest_z(Frag v) { return v.rn.z; }

fragment float4 pip_fragment(Frag v [[stage_in]], bool isFront [[front_facing]], constant Scene &s [[buffer(2)]]) {
    const float3 fur = ink(0xF48D47), furShade = ink(0xCB6C3A), cream = ink(0xFDE3C6), creamShade = ink(0xEBC09A), rust = ink(0xA9522E), sock = ink(0x553026), sockShade = ink(0x3B1F19);
    const float3 teal = ink(0x2E8490), tealShade = ink(0x1F616E);
    float3 n = normalize(v.n), c, d; float flat = 0;
    float3 rest = v.rest;
    switch (v.m) {
    case 0: { float a = in(v.uv.x), b = in(v.uv.y); c = mix(mix(fur, cream, a), sock, b); d = mix(mix(furShade, creamShade, a), sockShade, b);
        if (rest.y < .22 && rest.z > .20 && v.body.z < .5) { float x = abs(abs(rest.x) - .375); float l = in(abs(x - .048) - .008) * smoothstep(.20, .27, rest.z) * in(rest.y - .17); c = mix(c, ink(0x2E1712), l); d = mix(d, ink(0x2E1712), l); }
        break; }
    case 1: c = paintHead(rest, fur, s.face, flat); d = c * float3(.93, .83, .78); break;
    case 2: c = mix(ink(0x33191A), ink(0x523530), smoothstep(3.14, 3.19, rest.y)); d = c; break;
    case 3: { float dusk = smoothstep(4.38, 4.56, rest.y); c = mix(fur, mix(ink(0xC4622F), rust, smoothstep(4.50, 4.72, rest.y)), dusk); d = c * .94; break; }
    case 4: { float2 q = float2(abs(rest.x), rest.y); float cup = in(-v.uv.x), y = rest.y;
        float dusk = smoothstep(-.09, .09, y - 4.475 + .10 * (q.x - .75)); // the dark tip
        float3 lobe = mix(fur, mix(ink(0xC4622F), ink(0xA94F2C), smoothstep(.55, 1.0, q.x)), dusk);
        float3 bowl = mix(ink(0xFDDCBB), ink(0xF9CFA6), smoothstep(4.0, 4.8, y) * .8); bowl = mix(bowl, ink(0xE9B48C), smoothstep(.05, .0, v.uv.x) * .5);
        bowl = mix(bowl, mix(ink(0xB85A38), ink(0xC96A40), smoothstep(4.1, 3.7, y)), in(tuft(q)));
        c = mix(lobe, bowl, cup); c = mix(c, mix(ink(0xF08A45), ink(0xAE5230), smoothstep(3.95, 4.35, y)), in(v.uv.y - mix(.014, .046, smoothstep(3.8, 4.7, y)))); d = c * .95; break; }
    case 5: { float under = .5 - .5 * cos(v.uv.x * 6.2832), z = under < .20 ? mix(.62, .80, under / .20) : under < .50 ? mix(.80, .50, pow((under - .20) / .30, .7)) : under < .72 ? mix(.50, .64, (under - .50) / .22) : mix(.64, .22, pow((under - .72) / .28, .7));
        float tip = in(z - v.uv.y); c = mix(mix(fur, ink(0xDD763B), in(.60 - under)), cream, tip); // two spikes of fur run up into the cream, and the underside is a shade darker
        d = mix(furShade, ink(0xF3C9A2), tip); break; }
    case 8: { c = sock; d = sockShade; if (n_rest_z(v) > .1 && v.body.z < .5) { float2 q = v.uv; float pad = (length((q - float2(0, .14)) / float2(1.25, 1)) - .085);
            for (int i = 0; i < 4; i++) { float a = (float[]){-1.08, -.37, .37, 1.08}[i], r = abs(a) < .5 ? .43 : .385; pad = min(pad, length((q - float2(sin(a), cos(a)) * r - float2(0, .02)) / float2(1, 1.25)) - .046); }
            float p = in(pad); c = mix(c, ink(0xA9533A), p); d = mix(d, ink(0x8A3F2C), p); } break; }
    case 7: { float crease = abs(v.uv.x - .5) - .03 * (1 - v.uv.y); c = mix(ink(0x2F8491), ink(0x246D7A), step(.5, v.uv.x)); c = mix(c, tealShade, in(crease) * step(v.uv.y, .8)); d = c * .88; break; }
    case 9: c = ink(0x3A2A26); d = ink(0x241815); break;
    case 10: { float2 q = (v.uv - .5) * float2(1.10, .86), a = abs(q) - float2(.55, .43) + .09; if (length(max(a, 0.0)) > .09) discard_fragment(); // a chart on paper; Progress shows him mirrored, so it is drawn to rise the other way
        c = ink(0xFFFBF3); c = mix(c, ink(0xD9CDBF), in(-(max(max(a.x, a.y), length(max(a, 0.0)) - .09 + .0) + .018) * 1.0) * step(-.012, max(a.x, a.y) - .09 + .02));
        for (int i = 0; i < 4; i++) { float2 b = q - float2(.33 - .22 * i, -.30), h = float2(.065, (float[]){.16, .25, .22, .42}[i]); c = mix(c, i == 3 ? ink(0xF48D47) : ink(0x7FB9C1), in(max(abs(b.x) - h.x, max(-b.y, b.y - h.y)))); }
        d = c; break; }
    default: { c = teal; d = tealShade; // folds run from the knot to the point
        if (rest.z > .1) { float2 q = rest.xy - float2(-.42, 2.54); float a = atan2(q.y, q.x), l = length(q); float fold = min(abs(a + .30 + .10 * l) - .010, abs(a + .62 - .06 * l) - .008); float f = in(fold) * smoothstep(.10, .2, l) * smoothstep(.86, .6, l); c = mix(c, tealShade, f); } break; }
    }
    if (v.body.z > .5 && (v.m == 0 || v.m == 8)) { // two lines part the toes
        float l = in(abs(abs(v.body.x) - .062) - .009) * smoothstep(.20, .15, v.eye.y) * smoothstep(.9, .75, n.y); c = mix(c, ink(0x2E1712), l); d = mix(d, ink(0x2E1712), l); }
    if (dot(n, float3(0, 0, 1)) < 0 && (v.m == 7 || v.m == 6)) n = -n;
    float light = dot(n, normalize(s.light.xyz)) * .5 + .5;
    float lit = v.m == 5 ? smoothstep(.44, .50, light) : smoothstep(.33, .40, light);
    if (v.m == 1) lit = max(lit, smoothstep(-.05, .30, v.rn.z)); // the face is painted, not lit
    if (v.m == 4) lit = 1;
    float3 out = mix(d, c, lit); if (v.m != 1 && v.m != 4) out *= mix(.955, 1.01, smoothstep(.45, 1.0, light));
    // fur turning away darkens a touch, so overlapping limbs of one colour read apart
    float away = smoothstep(.42, .05, abs(n.z)); if (v.m == 0 || v.m == 5) out = mix(out, d * .94, away * .55);
    if (v.m == 0 || v.m == 8) out = mix(out, d * .95, smoothstep(.15, .75, v.body.y) * v.body.z * .75); // soft shade where limbs meet the body
    out *= 1 + (hash(floor(v.at.xy / 2)) - .5) * .012;
    return float4(out, 1);
}

struct Blob { float4 at [[position]]; float2 q; };
vertex Blob blob_vertex(uint i [[vertex_id]], constant Scene &s [[buffer(2)]], constant float4 &b [[buffer(3)]]) {
    float2 q = float2(i & 1, i >> 1) * 2 - 1; Blob o; o.q = q; o.at = s.view * float4(b.x + q.x * b.z, 0, b.y + q.y * b.w, 1); return o; }
fragment float4 blob_fragment(Blob v [[stage_in]], constant Scene &s [[buffer(2)]]) { float a = in((length(v.q) - 1) * .1) * (s.face.dark > .5 ? .35 : .085); return float4(0, 0, 0, a); }


/// Hearts, landing dust and a sleeper's z, always facing the viewer.
struct Mote { float4 at; float4 look; }; // position and size; kind (0 heart, 1 dust, 2 z), tilt, alpha
struct MoteFrag { float4 at [[position]]; float2 q; float kind [[flat]], alpha [[flat]]; };
vertex MoteFrag mote_vertex(uint i [[vertex_id]], uint n [[instance_id]], const device Mote *ms [[buffer(0)]], constant Scene &s [[buffer(2)]]) {
    Mote m = ms[n]; float2 q = float2(i & 1, i >> 1) * 2 - 1; float c = cos(m.look.y), k = sin(m.look.y);
    MoteFrag o; o.q = q * .7; o.kind = m.look.x; o.alpha = m.look.z; o.at = s.view * float4(m.at.xyz + float3(c * q.x - k * q.y, k * q.x + c * q.y, 0) * m.at.w * .7, 1); return o; }
fragment float4 mote_fragment(MoteFrag v [[stage_in]], constant Scene &s [[buffer(2)]]) {
    float2 q = v.q; float d; float3 c;
    if (v.kind < .5) { d = heart(q); c = mix(ink(0xE8505B), ink(0xFFB9B0), in(length(q - float2(-.2, .14)) - .07)); }
    else if (v.kind < 1.5) { d = length(q) - .5; c = s.face.dark > .5 ? ink(0x8A8F92) : ink(0xCFC7BE); }
    else { float2 a = abs(q); float bar = max(a.x - .34, abs(a.y - .34) - .075), h = saturate((q.x + q.y) / 1.36 * .5 + .5); d = min(bar, max(length(q - mix(float2(-.30), float2(.30), h)) - .085, 0 - 1.0)); c = s.face.dark > .5 ? ink(0x9FD0D6) : ink(0x2E8490); }
    return float4(c, in(d) * v.alpha); }
