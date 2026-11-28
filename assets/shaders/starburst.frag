// Starburst: radial rays sized by the spectrum, a bass-pulsing core, and
// an outward-streaming feedback trail.
void main() {
    vec2 p = centered();
    float r = length(p);
    float a = atan(p.y, p.x) / TAU + 0.5;
    float n = 48.0;
    float id = floor(a * n);
    float f = fract(a * n);
    float s = spec(abs((id + 0.5) / n * 2.0 - 1.0));
    float ray = smoothstep(0.5, 0.15, abs(f - 0.5))
              * smoothstep(0.05 + 0.45 * s, 0.0, r) * step(0.03, r);
    vec3 col = hsv(fract(id / n + uPhase * 0.03), 0.7, 1.0) * ray;
    col += vec3(1.0, 0.85, 0.65) * smoothstep(0.06 + 0.08 * uBass, 0.0, r) * (0.5 + uBeat);

    vec3 c = fade(prev(toUv(p * 0.985)), 0.9);
    o = vec4(max(c, col), 1.0);
}
