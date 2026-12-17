#ifndef FACTIONS_DEAD_LANDS_NOISE_GLSL
#define FACTIONS_DEAD_LANDS_NOISE_GLSL

// Smooth 3D value noise from one 2D lookup: green holds the red channel of the next slice.
float noise3(vec3 p) {
    vec3 cell = floor(p);
    vec3 f = p - cell;
    f = f * f * (3.0 - 2.0 * f);
    vec2 uv = mod(cell.xy + vec2(37.0, 239.0) * cell.z, 256.0) + f.xy;
    vec2 slices = textureLod(NoiseSampler, (uv + 0.5) / 257.0, 0.0).rg;
    return mix(slices.r, slices.g, f.z);
}

float hash1(float n) {
    return fract(sin(n * 91.3458) * 47453.5453);
}

#endif
