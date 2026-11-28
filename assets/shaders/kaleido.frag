// Kaleido Bars: spectrum bars folded into an 8-way mirror, swirled by a
// bass-driven rotating feedback. Bars are thin outlines with a faint fill
// and the trail fades quickly so the screen never floods with color.
void main() {
    vec2 p = centered();
    float r = length(p);
    float seg = TAU / 8.0;
    float a = mod(atan(p.y, p.x) + uPhase * 0.15, seg);
    a = abs(a - seg * 0.5);
    vec2 k = vec2(cos(a), sin(a)) * r;

    float bin = clamp(k.x * 1.6, 0.0, 1.0);
    float h = spec(bin) * 0.09;                       // bar half-width
    float d = abs(k.y) - h;                           // < 0 inside the bar
    float slot = step(fract(bin * 32.0), 0.6) * step(0.03, k.x) * step(k.x, 0.62);
    float fill = step(d, 0.0) * 0.3;
    float edge = smoothstep(0.006, 0.0, abs(d)) * step(0.002, h);
    vec3 col = hsv(fract(bin * 0.6 + uTime * 0.03), 0.85, 1.0)
             * (fill + edge) * slot * (0.7 + 0.5 * uLevel + 0.6 * uBeat);

    vec3 c = fade(prev(toUv(rot(0.01 + 0.03 * uBass) * p * 0.992)), 0.84);
    o = vec4(max(c, col), 1.0);
}
