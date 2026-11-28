#version 300 es
precision highp float;
// Shared header prepended to every preset.
uniform sampler2D uPrev;   // previous frame (feedback)
uniform sampler2D uSpec;   // 64-bin log spectrum, 0..1, low -> high freq
uniform sampler2D uWave;   // 1024-sample waveform, 0.5 = silence
uniform vec2 uRes;
uniform float uTime;       // seconds
uniform float uPhase;      // time that runs faster with bass
uniform float uBass, uMid, uTreb, uLevel;  // 0..1, auto-gained
uniform float uBeat;       // 1 on a beat, decays to 0
in vec2 vUv;
out vec4 o;

const float TAU = 6.2831853;
float spec(float x) { return texture(uSpec, vec2(clamp(x, 0.0, 1.0), 0.5)).r; }
float wave(float x) { return texture(uWave, vec2(clamp(x, 0.0, 1.0), 0.5)).r * 2.0 - 1.0; }
vec3 hsv(float h, float s, float v) {
    vec3 k = clamp(abs(mod(h * 6.0 + vec3(0.0, 4.0, 2.0), 6.0) - 3.0) - 1.0, 0.0, 1.0);
    return v * mix(vec3(1.0), k, s);
}
mat2 rot(float a) { float c = cos(a), s = sin(a); return mat2(c, -s, s, c); }
vec3 prev(vec2 uv) { return texture(uPrev, uv).rgb; }
// Decay with a small subtraction so 8-bit trails fully fade instead of leaving haze
vec3 fade(vec3 c, float k) { return max(c * k - 1.5 / 255.0, 0.0); }
float aspect() { return uRes.x / uRes.y; }
// Centered coordinates with square pixels: y in -0.5..0.5
vec2 centered() { return (vUv - 0.5) * vec2(aspect(), 1.0); }
vec2 toUv(vec2 p) { return p / vec2(aspect(), 1.0) + 0.5; }
