#version 300 es
// Skins Pip, a port of `pip_vertex` in ios/Mivu/Design/PipShaders.metal. Attributes are laid out in PipRenderer.kt.
precision highp float;
precision highp int;

layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec4 aNormal; // -127..127; w is the material
layout(location = 2) in vec2 aUV;
layout(location = 3) in uvec4 aJoints;
layout(location = 4) in vec4 aWeights;
// The body as sculpted in up to three other poses. Packed: normal, uv, across the paw and crease, joints.
layout(location = 5) in vec3 aPosition0;
layout(location = 6) in uvec4 aPacked0;
layout(location = 7) in vec4 aWeights0;
layout(location = 8) in vec3 aPosition1;
layout(location = 9) in uvec4 aPacked1;
layout(location = 10) in vec4 aWeights1;
layout(location = 11) in vec3 aPosition2;
layout(location = 12) in uvec4 aPacked2;
layout(location = 13) in vec4 aWeights2;

// Three rows for each of 35 bones, for the upright body and then for each sculpted one.
layout(std140) uniform Bones { vec4 uBones[420]; };
uniform mat4 uView;
uniform vec3 uBlend;
uniform vec2 uRaised;
uniform int uShaped;

out vec3 vRest;
out vec3 vNormal;
out vec3 vRestNormal;
out vec3 vBody; // across, crease, how far from the upright body
out vec2 vUV;
out float vFloor;
flat out int vMaterial;

vec3 position = vec3(0), normal = vec3(0), more = vec3(0);

void skin(int body, vec3 p, vec3 n, uvec4 joints, vec4 weights, float share) {
    vec4 x = vec4(0), y = vec4(0), z = vec4(0);
    for (int k = 0; k < 4; k++) {
        int bone = (body * 35 + int(joints[k])) * 3;
        x += weights[k] * uBones[bone]; y += weights[k] * uBones[bone + 1]; z += weights[k] * uBones[bone + 2];
    }
    position += share * vec3(dot(x, vec4(p, 1)), dot(y, vec4(p, 1)), dot(z, vec4(p, 1)));
    normal += share * vec3(dot(x.xyz, n), dot(y.xyz, n), dot(z.xyz, n));
}

ivec4 bytes(uint v) { int i = int(v); return ivec4(i << 24, i << 16, i << 8, i) >> 24; }

void sculpted(int body, vec3 p, uvec4 packed_, vec4 weights, float share, inout vec2 uv) {
    if (share < .001) return;
    uv += share * unpackHalf2x16(packed_.y);
    more.xy += share * unpackHalf2x16(packed_.z);
    skin(body, p, vec3(bytes(packed_.x).xyz) / 127., uvec4(bytes(packed_.w)), weights, share);
}

void main() {
    vRest = aPosition; vRestNormal = aNormal.xyz / 127.; vMaterial = int(aNormal.w); vBody = vec3(9, 0, 0); vUV = aUV;
    float arm = 0.; // a raised arm is the upright body's: only that one can open its paw
    for (int k = 0; k < 4; k++) { int b = int(aJoints[k]); arm += aWeights[k] * (b >= 8 && b <= 11 ? uRaised.x : b >= 17 && b <= 20 ? uRaised.y : 0.); }
    vec3 worn = uBlend * (1. - clamp(arm, 0., 1.));
    float own = gl_VertexID < uShaped ? 1. - worn.x - worn.y - worn.z : 1.;
    if (own > .001) skin(0, aPosition, vRestNormal, aJoints, aWeights, own);
    if (own < .999) {
        vec2 uv = aUV * own;
        sculpted(1, aPosition0, aPacked0, aWeights0, worn.x, uv);
        sculpted(2, aPosition1, aPacked1, aWeights1, worn.y, uv);
        sculpted(3, aPosition2, aPacked2, aWeights2, worn.z, uv);
        if (vMaterial == 0) vUV = uv;
        vBody = vec3(more.xy / (1. - own), 1. - own);
    }
    gl_Position = uView * vec4(position, 1); vFloor = position.y; vNormal = normal;
}
