#version 300 es
precision highp float;
precision highp int;
uniform float uDark;
in vec2 vAt;
flat in vec4 vLook;
out vec4 color;

vec3 ink(int c) { return vec3(c >> 16 & 255, c >> 8 & 255, c & 255) / 255.; }
float inside(float d) { return clamp(.5 - d / clamp(fwidth(d), 1e-5, .025), 0., 1.); }
float heart(vec2 p) { p = vec2(abs(p.x), p.y + .45); return p.x + p.y > .75 ? length(p - vec2(.25, .60)) - .30 : max(length(p - vec2(0, .85)) - .85, (p.x - p.y) * .707); }

void main() {
    vec2 q = vAt; float d; vec3 c; float kind = vLook.x;
    if (kind > 2.5) { color = vec4(0, 0, 0, inside((length(q) - 1.) * .1) * (uDark > .5 ? .35 : .085)); return; }
    if (kind < .5) { d = heart(q); c = mix(ink(0xE8505B), ink(0xFFB9B0), inside(length(q - vec2(-.2, .14)) - .07)); }
    else if (kind < 1.5) { d = length(q) - .5; c = uDark > .5 ? ink(0x8A8F92) : ink(0xCFC7BE); }
    else { vec2 a = abs(q); float bar = max(a.x - .34, abs(a.y - .34) - .075), h = clamp((q.x + q.y) / 1.36 * .5 + .5, 0., 1.); d = min(bar, length(q - mix(vec2(-.30), vec2(.30), h)) - .085); c = uDark > .5 ? ink(0x9FD0D6) : ink(0x2E8490); }
    color = vec4(c, inside(d) * vLook.z);
}
