#version 300 es
// Paints Pip from his pose alone, a line for line port of `pip_fragment` in ios/Mivu/Design/PipShaders.metal: change both.
precision highp float;
precision highp int;

in vec3 vRest;
in vec3 vNormal;
in vec3 vRestNormal;
in vec3 vBody;
in vec2 vUV;
in float vFloor;
flat in int vMaterial;
out vec4 color;

// x is the viewer's left eye, y the right
uniform vec4 uEyes;  // lid, smile
uniform vec4 uBrows; // brow, tilt
uniform vec4 uLook;  // gaze, wide, open
uniform vec4 uMood;  // mood, round, blush, adore

vec3 ink(int c) { return vec3(c >> 16 & 255, c >> 8 & 255, c & 255) / 255.; }
float sat(float x) { return clamp(x, 0., 1.); }
/// smoothstep, but also defined from a high edge to a low one.
float ramp(float a, float b, float x) { float t = sat((x - a) / (b - a)); return t * t * (3. - 2. * t); }
/// 1 inside (d < 0), smooth over one pixel.
float inside(float d) { return sat(.5 - d / clamp(fwidth(d), 1e-5, .025)); }
float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }

float heart(vec2 p) { // 1 across, its point down
    p = vec2(abs(p.x), p.y + .45); return p.x + p.y > .75 ? length(p - vec2(.25, .60)) - .30 : max(length(p - vec2(0, .85)) - .85, (p.x - p.y) * .707); }

/// The two locks of darker fur inside an ear.
const vec2 TUFT[14] = vec2[14](vec2(.55, 3.76), vec2(.735, 4.01), vec2(.80, 4.065), vec2(.89, 4.12), vec2(1.045, 4.235), vec2(1.045, 4.13), vec2(1.02, 4.03),
    vec2(.985, 3.94), vec2(.94, 3.865), vec2(1.025, 3.87), vec2(.985, 3.785), vec2(.92, 3.70), vec2(.86, 3.65), vec2(.80, 3.62));
float tuft(vec2 p) {
    float d = dot(p - TUFT[0], p - TUFT[0]), s = 1.;
    for (int i = 0, j = 13; i < 14; j = i++) {
        vec2 e = TUFT[j] - TUFT[i], w = p - TUFT[i], b = w - e * sat(dot(w, e) / dot(e, e)); d = min(d, dot(b, b));
        bool a = p.y >= TUFT[i].y, h = p.y < TUFT[j].y, k = e.x * w.y > e.y * w.x; if ((a && h && k) || (!a && !h && !k)) s = -s;
    }
    return s * sqrt(d);
}

/// Traced from the approved drawings laid back onto the head seen straight on; x and y are the head's own.
vec3 paintHead(vec3 p, vec3 fur) {
    vec3 cream = ink(0xFEE4C6), lash = ink(0x100A0A);
    float ax = abs(p.x); int k = p.x < 0. ? 0 : 1;
    float wide = uLook.z, opened = uLook.w, mood = uMood.x, rounded = uMood.y, blush = uMood.z, adore = uMood.w;
    float front = ramp(-.05, .1, p.z), facing = step(0., p.z);
    // forehead: a darker stripe down to the nose, the light catching the brow bone beside it
    float stripe = ax - .150 - .085 * ramp(3.48, 3.84, p.y);
    vec3 c = fur * mix(1.0, .965, mix(ramp(.10, -.10, stripe), inside(stripe), ramp(3.95, 3.70, p.y)) * ramp(4.12, 3.70, p.y) * front);
    c = mix(c, ink(0xFBA868), .62 * inside(-stripe) * ramp(.20, .0, stripe) * ramp(3.40, 3.62, p.y) * ramp(3.90, 3.78, p.y) * front);
    c = mix(c, ink(0xF8A367), inside(p.y - 3.262 + 1.1 * p.x * p.x) * inside(ax - .2) * front);
    // the cream runs under the eyes, a sliver of fur between, out to a point on the cheek and down along the jaw
    float edge = 3.228 - .083 * ramp(.12, .36, ax) + .048 * ramp(.44, .68, ax) - .145 * ramp(.70, .98, ax) - .5 * max(0.0, ax - .94);
    float jaw = 2.655 + .42 * pow(ax / .985, 2.1);
    float mask = inside(max(p.y - edge, jaw - p.y)) * front;
    c = mix(c, cream, mask);
    c = mix(c, ink(0xE9BE98), mask * ramp(.055, .0, p.y - jaw) * .75);
    c = mix(c, ink(0xF0603F), blush * .42 * ramp(.20, .02, length((vec2(ax, p.y) - vec2(.72, 3.12)) * vec2(1, 1.5))) * front);
    vec3 behind = c;
    // brows: blunt inside, arched, running out to a point
    vec2 b = vec2(ax - .42, p.y - 3.82 - uBrows[k]); float t = uBrows[k + 2]; b = vec2(b.x * cos(t) - b.y * sin(t), b.x * sin(t) + b.y * cos(t));
    float bt = (b.x + .185) / .365, by = b.y - (.012 + .200 * bt - .290 * bt * bt), bw = .038 * pow(sat(1. - bt), .62) * sqrt(sat(bt / .13));
    c = mix(c, ink(0x4E2A20), inside(max(abs(by) * .9 - bw, max(-bt, bt - 1.) * .365)));
    // eyes: leaning almonds, the outer corner higher
    vec2 half_ = vec2(.216, .210);
    vec2 e = vec2(ax - .408, p.y - 3.375), raw = e; e.y -= .17 * e.x;
    float hh = half_.y * (1. + .14 * wide), x = e.x / half_.x, r = sqrt(max(0.0, 1. - x * x)), lid = uEyes[k], sm = uEyes[k + 2];
    float shut = -.34 * hh - .40 * hh * r - .16 * hh * x, happy = -.40 * hh + .62 * hh * r - .20 * hh * x;
    float up = mix(hh * r, shut, lid); up += hh * lid * (1. - lid) * (1.3 * r - .85 - .5 * x); // heavy lids stay round and droop outwards: sleepy, never sly
    up = mix(up, happy, sm * sm);
    float low = mix(-hh * pow(r, .86), shut, lid * lid); low = mix(low, happy, sm);
    float eyeEdge = max(max(e.y - up, low - e.y), abs(x) - 1.);
    vec3 white = mix(ink(0xFFF3E2), ink(0xF0DCC8), ramp(.06, -.01, up - e.y));
    vec2 g = vec2(p.x < 0. ? -raw.x : raw.x, raw.y); // back to the viewer's left and right
    vec2 ball = vec2(.136, .202);
    vec2 q = (g - uLook.xy * vec2(.102, .070) - vec2(0, .024)) / (ball * (1. - .28 * wide)); float iris = length(q);
    vec3 dark = mix(ink(0x74351D), ink(0x2A120C), ramp(-.80, .15, q.y));
    dark = mix(ink(0x120706), dark, ramp(-.02, .06, length((q - vec2(0, .16)) / vec2(.62, .72)) - 1.));
    vec3 eye = mix(white, dark, inside((iris - 1.) * .15));
    eye = mix(eye, ink(0xFFE9D0), inside(length(q * ball - vec2(-.050, .066)) - .028));
    eye = mix(eye, mix(ink(0xE5484D), ink(0xFFB3A8), inside(length(g - vec2(-.07, .08)) - .028)), inside(heart(raw / .36) * .36) * step(.5, adore));
    c = mix(c, ink(0xEF8440), inside(max(eyeEdge - .024, e.y)) * (1. - max(lid, sm)) * mask); // the lower lid
    c = mix(c, eye, inside(eyeEdge));
    // the lash rides the upper lid, swells towards the outer corner and wraps a little way down behind it
    vec2 o = vec2(x, e.y / (hh * max(.1, 1. - 1.42 * lid))); float rho = length(o), phi = atan(o.y, o.x);
    float swell = .034 * ramp(3.1, 2.0, phi) + .012 * ramp(1.9, .6, phi) + .010 * ramp(.22, .0, abs(phi - .06)); swell *= ramp(-.80, .45, phi);
    float ring = max((rho - 1.) * hh - swell, (.975 - rho) * hh); ring = max(ring, -(phi + .70) * hh);
    float slope = mix(-.40 * hh * lid + hh * (1. - lid), .62 * hh, sm * sm) / half_.x * x / max(r, .10);
    float thick = (.044 + .020 * sm) * pow(r, .5) * (.78 + .32 * x), line = abs(e.y - up) / sqrt(1. + slope * slope) - thick * .62; line = max(line, abs(x) - .995);
    c = mix(c, lash, mix(inside(ring), inside(line), ramp(.07, .16, max(lid, sm))));
    // mouth: a soft w, its corners tucked up into the cheeks
    float mw = mix(.300, .222, opened) * mix(1., .60, rounded), mx = p.x / mw, cup = exp(-(p.x / .062) * (p.x / .062));
    float top = 2.972 + mood * mix(.112, .085, opened) * pow(abs(mx), 2.3) + .022 * cup * (1. - rounded) - .05 * rounded * opened + .012 * opened;
    float bottom = top - opened * .285 * pow(max(0.0, 1. - pow(abs(mx), 1.7)), .80);
    float hole = max(max(p.y - top, bottom - p.y), abs(mx) - 1.), open = step(.03, opened);
    vec3 m = mix(ink(0x3E1512), ink(0xD2604E), inside(length((p.xy - vec2(.03, 2.965 - opened * .215)) / vec2(1.15, .95)) - .135));
    c = mix(c, m, inside(hole) * open);
    c = mix(c, mix(ink(0x5B2E22), ink(0x3E1512), open), inside(max(abs(p.y - top) * .92 - .0085 * sat(1.25 - mx * mx), abs(mx) - 1.03)));
    return mix(behind, c, facing);
}

const float PADS[4] = float[4](-1.08, -.37, .37, 1.08);
const float BARS[4] = float[4](.16, .25, .22, .42);

void main() {
    vec3 fur = ink(0xF48D47), furShade = ink(0xCB6C3A), cream = ink(0xFDE3C6), creamShade = ink(0xEBC09A), rust = ink(0xA9522E), sock = ink(0x553026), sockShade = ink(0x3B1F19);
    vec3 teal = ink(0x2E8490), tealShade = ink(0x1F616E);
    vec3 n = normalize(vNormal), c, d, rest = vRest;
    float alpha = 1.;
    switch (vMaterial) {
    case 0: { float a = inside(vUV.x), b = inside(vUV.y); c = mix(mix(fur, cream, a), sock, b); d = mix(mix(furShade, creamShade, a), sockShade, b);
        if (rest.y < .22 && rest.z > .20 && vBody.z < .5) { float x = abs(abs(rest.x) - .375); float l = inside(abs(x - .048) - .008) * ramp(.20, .27, rest.z) * inside(rest.y - .17); c = mix(c, ink(0x2E1712), l); d = mix(d, ink(0x2E1712), l); }
        break; }
    case 1: c = paintHead(rest, fur); d = c * vec3(.93, .83, .78); break;
    case 2: c = mix(ink(0x33191A), ink(0x523530), ramp(3.14, 3.19, rest.y)); d = c; break;
    case 3: { float dusk = ramp(4.38, 4.56, rest.y); c = mix(fur, mix(ink(0xC4622F), rust, ramp(4.50, 4.72, rest.y)), dusk); d = c * .94; break; }
    case 4: { vec2 q = vec2(abs(rest.x), rest.y); float cup = inside(-vUV.x), y = rest.y;
        float dusk = ramp(-.09, .09, y - 4.475 + .10 * (q.x - .75)); // the dark tip
        vec3 lobe = mix(fur, mix(ink(0xC4622F), ink(0xA94F2C), ramp(.55, 1.0, q.x)), dusk);
        vec3 bowl = mix(ink(0xFDDCBB), ink(0xF9CFA6), ramp(4.0, 4.8, y) * .8); bowl = mix(bowl, ink(0xE9B48C), ramp(.05, .0, vUV.x) * .5);
        bowl = mix(bowl, mix(ink(0xB85A38), ink(0xC96A40), ramp(4.1, 3.7, y)), inside(tuft(q)));
        c = mix(lobe, bowl, cup); c = mix(c, mix(ink(0xF08A45), ink(0xAE5230), ramp(3.95, 4.35, y)), inside(vUV.y - mix(.014, .046, ramp(3.8, 4.7, y)))); d = c * .95; break; }
    case 5: { float under = .5 - .5 * cos(vUV.x * 6.2832), z = under < .20 ? mix(.62, .80, under / .20) : under < .50 ? mix(.80, .50, pow((under - .20) / .30, .7)) : under < .72 ? mix(.50, .64, (under - .50) / .22) : mix(.64, .22, pow((under - .72) / .28, .7));
        float tip = inside(z - vUV.y); c = mix(mix(fur, ink(0xDD763B), inside(.60 - under)), cream, tip); // two spikes of fur run up into the cream, and the underside is a shade darker
        d = mix(furShade, ink(0xF3C9A2), tip); break; }
    case 8: { c = sock; d = sockShade; if (vRestNormal.z > .1 && vBody.z < .5) { vec2 q = vUV; float pad = (length((q - vec2(0, .14)) / vec2(1.25, 1)) - .085);
            for (int i = 0; i < 4; i++) { float a = PADS[i], r = abs(a) < .5 ? .43 : .385; pad = min(pad, length((q - vec2(sin(a), cos(a)) * r - vec2(0, .02)) / vec2(1, 1.25)) - .046); }
            float p = inside(pad); c = mix(c, ink(0xA9533A), p); d = mix(d, ink(0x8A3F2C), p); } break; }
    case 7: { float crease = abs(vUV.x - .5) - .03 * (1. - vUV.y); c = mix(ink(0x2F8491), ink(0x246D7A), step(.5, vUV.x)); c = mix(c, tealShade, inside(crease) * step(vUV.y, .8)); d = c * .88; break; }
    case 9: c = ink(0x3A2A26); d = ink(0x241815); break;
    case 10: { vec2 q = (vUV - .5) * vec2(1.10, .86), a = abs(q) - vec2(.55, .43) + .09; alpha = step(length(max(a, 0.0)), .09); // a chart on paper; Progress shows him mirrored, so it is drawn to rise the other way
        c = ink(0xFFFBF3); c = mix(c, ink(0xD9CDBF), inside(-(max(max(a.x, a.y), length(max(a, 0.0)) - .09) + .018)) * step(-.012, max(a.x, a.y) - .09 + .02));
        for (int i = 0; i < 4; i++) { vec2 b = q - vec2(.33 - .22 * float(i), -.30), h = vec2(.065, BARS[i]); c = mix(c, i == 3 ? ink(0xF48D47) : ink(0x7FB9C1), inside(max(abs(b.x) - h.x, max(-b.y, b.y - h.y)))); }
        d = c; break; }
    default: { c = teal; d = tealShade; // folds run from the knot to the point
        if (rest.z > .1) { vec2 q = rest.xy - vec2(-.42, 2.54); float a = atan(q.y, q.x), l = length(q); float fold = min(abs(a + .30 + .10 * l) - .010, abs(a + .62 - .06 * l) - .008); float f = inside(fold) * ramp(.10, .2, l) * ramp(.86, .6, l); c = mix(c, tealShade, f); } break; }
    }
    if (vBody.z > .5 && (vMaterial == 0 || vMaterial == 8)) { // two lines part the toes
        float l = inside(abs(abs(vBody.x) - .062) - .009) * ramp(.20, .15, vFloor) * ramp(.9, .75, n.y); c = mix(c, ink(0x2E1712), l); d = mix(d, ink(0x2E1712), l); }
    if (n.z < 0. && (vMaterial == 7 || vMaterial == 6)) n = -n;
    float light = dot(n, normalize(vec3(-.40, .70, .85))) * .5 + .5;
    float lit = vMaterial == 5 ? ramp(.44, .50, light) : ramp(.33, .40, light);
    if (vMaterial == 1) lit = max(lit, ramp(-.05, .30, vRestNormal.z)); // the face is painted, not lit
    if (vMaterial == 4) lit = 1.;
    vec3 paint = mix(d, c, lit); if (vMaterial != 1 && vMaterial != 4) paint *= mix(.955, 1.01, ramp(.45, 1.0, light));
    // fur turning away darkens a touch, so overlapping limbs of one colour read apart
    float away = ramp(.42, .05, abs(n.z)); if (vMaterial == 0 || vMaterial == 5) paint = mix(paint, d * .94, away * .55);
    if (vMaterial == 0 || vMaterial == 8) paint = mix(paint, d * .95, ramp(.15, .75, vBody.y) * vBody.z * .75); // soft shade where limbs meet the body
    paint *= 1. + (hash(floor(gl_FragCoord.xy / 2.)) - .5) * .012;
    color = vec4(paint, alpha);
}
