#version 300 es
// The soft shadow under Pip, and the hearts, dust and z's around him, always facing the viewer: `blob_vertex` and `mote_vertex` on iOS.
precision highp float;
uniform mat4 uView;
uniform vec4 uMotes[64]; // position and size; then kind (0 heart, 1 dust, 2 z, 3 the shadow), tilt, alpha, depth of the shadow
out vec2 vAt;
flat out vec4 vLook;

void main() {
    vec4 at = uMotes[gl_InstanceID * 2]; vLook = uMotes[gl_InstanceID * 2 + 1];
    vec2 q = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2. - 1.;
    if (vLook.x > 2.5) { vAt = q; gl_Position = uView * vec4(at.x + q.x * at.w, 0, at.z + q.y * vLook.w, 1); return; }
    float c = cos(vLook.y), k = sin(vLook.y);
    vAt = q * .7; gl_Position = uView * vec4(at.xyz + vec3(c * q.x - k * q.y, k * q.x + c * q.y, 0) * at.w * .7, 1);
}
