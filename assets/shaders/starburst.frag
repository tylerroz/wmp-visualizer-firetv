// Starburst: spectrum-length rays that can reach the screen edges, a bright
// bass-pulsing core, and a shockwave ring on each beat, all streaming outward
// through the feedback trail.
void main() {
    vec2 p = centered();
    float r = length(p);
    float a = atan(p.y, p.x) / TAU + 0.5;
    float n = 48.0;
    float id = floor(a * n);
    float f = fract(a * n);
    float s = spec(abs((id + 0.5) / n * 2.0 - 1.0));

    float len = 0.1 + 0.85 * pow(s, 0.8) * (0.8 + 0.4 * uLevel);
    float ray = smoothstep(0.5, 0.2, abs(f - 0.5))      // ray width
              * smoothstep(len, len * 0.55, r)           // full brightness, fading at the tip
              * step(0.04, r);
    vec3 col = hsv(fract(id / n + uPhase * 0.03), 0.7, 1.0) * ray * (0.75 + 0.5 * uBeat);

    float cr = 0.05 + 0.06 * uBass;
    vec3 coreCol = mix(vec3(1.0), hsv(fract(uPhase * 0.03), 0.5, 1.0), 0.4);
    col += coreCol * exp(-(r * r) / (cr * cr)) * (0.9 + 0.8 * uBeat);

    float shock = smoothstep(0.012, 0.0, abs(r - (1.0 - uBeat) * 0.9)) * uBeat;
    col += coreCol * shock;

    vec3 c = fade(prev(toUv(p * 0.985)), 0.92);
    o = vec4(max(c, min(col, vec3(1.0))), 1.0);
}
