#version 330
#extension GL_ARB_separate_shader_objects : require

// Puts the fog over the scene, drains colour from dead ground, and draws what exposure does to the player's sight.

#include <minecraft:globals.glsl>

uniform sampler2D MainSampler;
uniform sampler2D MainDepthSampler;
uniform sampler2D MapSampler;
uniform sampler2D NoiseSampler;
uniform sampler2D FogSampler;

#include <factions:dead_lands.glsl>
#include <factions:dead_lands_noise.glsl>

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

const int MINIMAP_ROW = 6;
const int LAST_ROW = 9;
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

// The data rows at the top edge repeat the first clean row below them.
vec3 scene(vec2 uv) {
    ivec2 size = textureSize(MainSampler, 0);
    ivec2 pixel = clamp(ivec2(uv * vec2(size)), ivec2(0), size - 1);
    pixel.y = min(pixel.y, size.y - 2 - LAST_ROW);
    return texelFetch(MainSampler, pixel, 0).rgb;
}

// The minimap and the full map run last and hide their rows of data by themselves.
bool isMapData(ivec2 pixel) {
    int top = textureSize(MainSampler, 0).y - 1, row = top - pixel.y;
    if (row < MINIMAP_ROW || row > LAST_ROW || pixel.x > 255) {
        return false;
    }
    return row == MINIMAP_ROW && ivec3(texelFetch(MainSampler, ivec2(0, pixel.y), 0).rgb * 255.0 + 0.5) == ivec3(0x3A, 0x7D, 0x21)
            || ivec3(texelFetch(MainSampler, ivec2(0, top - MINIMAP_ROW - 1), 0).rgb * 255.0 + 0.5) == ivec3(0x3A, 0x7D, 0x31);
}

float depthAt(vec2 uv) {
    ivec2 size = textureSize(MainDepthSampler, 0);
    return texelFetch(MainDepthSampler, clamp(ivec2(uv * vec2(size)), ivec2(0), size - 1), 0).r;
}

// The fog is rendered small; only take neighbours that lie at a similar depth so edges stay sharp.
vec4 fogAt(vec2 uv, float depth) {
    ivec2 size = textureSize(FogSampler, 0);
    ivec2 center = ivec2(floor(uv * vec2(size)));
    vec4 sum = vec4(0.0);
    float total = 0.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            ivec2 pixel = clamp(center + ivec2(x, y), ivec2(0), size - 1);
            vec2 pixelUv = (vec2(pixel) + 0.5) / vec2(size);
            float other = depthAt(pixelUv);
            float difference = abs(other - depth) / max(max(other, depth), 0.0000001);
            vec2 offset = (pixelUv - uv) * vec2(size);
            float weight = exp(-dot(offset, offset) * 0.7) / (0.02 + difference);
            sum += texelFetch(FogSampler, pixel, 0) * weight;
            total += weight;
        }
    }
    return sum / total;
}

void main() {
    if (!hasData() || isMapData(ivec2(gl_FragCoord.xy))) {
        fragColor = vec4(texture(MainSampler, texCoord).rgb, 1.0);
        return;
    }
    loadZone();

    float stress = (1.0 - exposureLeft) * insideZone;
    vec2 centered = (texCoord - 0.5) * vec2(ScreenSize.x / ScreenSize.y, 1.0);
    float radial = length(centered);

    vec3 color = scene(texCoord);
    float split = smoothstep(0.6, 1.0, stress) * radial * radial * 0.012;
    if (split > 0.0002) {
        vec2 shift = (texCoord - 0.5) * split * 2.0;
        color.r = scene(texCoord + shift).r;
        color.b = scene(texCoord - shift).b;
    }

    float depth = depthAt(texCoord);
    // Hand pixels are closer than anything in the world and keep their look.
    if (depth > 0.0000001) {
        vec3 offset = sceneOffset(readInverseView(), texCoord, depth);
        vec3 p = cameraPos + offset;
        float world = smoothstep(0.4, 1.2, length(offset));
        vec2 zone = zoneAt(p.xz);
        float dead = zone.y * zoneStrength * (1.0 - smoothstep(zone.x, zone.x + 14.0, p.y));
        float warmth = 0.0;
        float wave = 0.0;
        vec3 waveColor = EMBER;
        for (int i = 0; i < lightCount; i++) {
            float d = lightDistance(p, i);
            float radius = lights[i].w;
            if (carves(lightStates[i]) && radius > 0.5) {
                float within = 1.0 - smoothstep(radius - 3.0, radius + 1.0, d);
                dead *= 1.0 - within;
                warmth = max(warmth, within * (1.0 - 0.6 * d / max(radius, 1.0)));
            }
            float ring = shockwave(d, i);
            if (ring > wave) {
                wave = ring;
                waveColor = lightStates[i] == STATE_SOURCE_DYING ? vec3(1.0, 0.95, 0.82) : EMBER;
            }
        }
        float luma = dot(color, LUMA);
        color = mix(color, luma * vec3(0.80, 0.90, 0.94), 0.72 * dead * world);
        color = mix(color, mix(vec3(luma), color, 1.22) * vec3(1.13, 1.02, 0.84), warmth * world);
        color += waveColor * wave * world * (luma * 1.6 + 0.16);
    }

    vec4 fog = fogAt(texCoord, depth);
    color = color * fog.a + fog.rgb;

    if (stress > 0.001) {
        float luma = dot(color, LUMA);
        color = mix(color, vec3(luma) * vec3(0.86, 0.93, 0.96), 0.65 * smoothstep(0.2, 1.0, stress));

        vec2 outward = centered / max(radial, 0.0001);
        float veins = noise3(vec3(outward * 5.0 + 20.0, radial * 2.2 - seconds * 0.10));
        veins = veins * 0.6 + 0.4 * noise3(vec3(outward * 14.0 + 60.0, radial * 6.0 - seconds * 0.22));
        float beat = fract(seconds * mix(0.9, 1.7, stress));
        float heart = smoothstep(0.65, 1.0, stress) * (exp(-beat * 9.0) + 0.6 * exp(-abs(beat - 0.22) * 16.0));
        float reach = mix(1.30, 0.42, smoothstep(0.0, 1.0, stress)) - heart * 0.05;
        float veil = smoothstep(reach - 0.10, reach + 0.34, radial + (veins - 0.5) * 0.55);
        float rim = veil * (1.0 - veil) * 4.0;
        color = mix(color, vec3(0.012, 0.016, 0.022), veil * 0.94);
        color += COLD * rim * 0.10 * stress;
    }
    // Standing in a brazier's light.
    color *= mix(vec3(1.0), mix(vec3(1.05, 1.01, 0.95), vec3(0.96, 0.80, 0.62), smoothstep(0.45, 1.05, radial)), insideLight * 0.7);

    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
