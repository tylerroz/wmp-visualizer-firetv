// Scope Bloom: a glowing oscilloscope trace whose history slowly shrinks
// inward and drifts in hue, leaving layered echoes.
void main() {
    vec2 p = vUv - 0.5;
    vec3 c = prev(p * (1.015 + 0.01 * uBass) + 0.5);
    c = fade(c * 0.96 + c.gbr * 0.03, 0.97);

    float w = wave(vUv.x) * (0.3 + 0.15 * uLevel);
    float dy = abs(p.y - w);
    float line = smoothstep(0.005 + 0.008 * uBeat, 0.0, dy);
    vec3 col = hsv(fract(uTime * 0.05 + vUv.x * 0.25), 0.6, 1.0);
    o = vec4(c + col * line, 1.0);
}
