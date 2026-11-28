// Spectral Tunnel: a spectrum ring at the center, fed outward by a zooming,
// rotating feedback loop. Bass speeds the zoom, mids twist it.
void main() {
    vec2 p = centered();
    float z = 0.965 - 0.03 * uBass;
    vec3 c = fade(prev(toUv(rot(0.006 + 0.02 * uMid) * (p * z))), 0.95);

    float d = length(p);
    float th = atan(p.y, p.x) / TAU + 0.5;
    float s = spec(abs(th * 2.0 - 1.0));          // mirrored so the ring is seamless
    float ring = 0.05 + 0.2 * s;
    float line = smoothstep(0.009 + 0.006 * uBeat, 0.0, abs(d - ring));
    c += hsv(fract(uPhase * 0.04 + th * 0.5), 0.75, 1.0) * line * (0.7 + 0.8 * uBeat);
    o = vec4(c, 1.0);
}
