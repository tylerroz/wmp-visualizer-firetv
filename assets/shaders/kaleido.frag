// Kaleido Bars: spectrum bars folded into an 8-way mirror, swirled by a
// bass-driven rotating feedback.
void main() {
    vec2 p = centered();
    float r = length(p);
    float seg = TAU / 8.0;
    float a = mod(atan(p.y, p.x) + uPhase * 0.15, seg);
    a = abs(a - seg * 0.5);
    vec2 k = vec2(cos(a), sin(a)) * r;

    float bin = clamp(k.x * 1.6, 0.0, 1.0);
    float h = spec(bin);
    float bar = step(abs(k.y), h * 0.22) * step(fract(bin * 32.0), 0.75) * step(0.02, k.x);
    vec3 col = hsv(fract(bin * 0.6 + uTime * 0.03), 0.85, 1.0) * bar * (0.6 + 0.6 * uLevel + 0.5 * uBeat);

    vec3 c = fade(prev(toUv(rot(0.015 + 0.04 * uBass) * p * 0.99)), 0.9);
    o = vec4(max(c, col), 1.0);
}
