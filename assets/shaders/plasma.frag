// Plasma Pulse: layered sine plasma; flow speed follows bass, saturation
// follows treble, beats push brightness.
void main() {
    vec2 p = centered() * 3.0;
    float t = uPhase;
    float v = sin(p.x * 1.1 + t)
            + sin(p.y * 1.3 - t * 1.1)
            + sin((p.x + p.y) * 0.7 + t * 0.6)
            + sin(length(p + vec2(sin(t * 0.3), cos(t * 0.4)) * 2.0) * 2.0 - t);
    vec3 c = hsv(fract(v * 0.12 + uTime * 0.02), 0.55 + 0.45 * uTreb,
                 0.45 + 0.45 * sin(v * 3.14159 + uBass * 3.0) * (0.6 + 0.4 * uLevel));
    c *= 0.8 + 0.5 * uBeat;
    o = vec4(mix(prev(vUv), c, 0.35), 1.0);
}
