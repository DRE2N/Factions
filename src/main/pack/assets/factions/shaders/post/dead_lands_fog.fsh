#version 330
#extension GL_ARB_separate_shader_objects : require

// Marches through the fog. Output: light scattered towards the camera, and in alpha how much of the scene remains.

#include <minecraft:globals.glsl>

uniform sampler2D MainSampler;
uniform sampler2D MainDepthSampler;
uniform sampler2D MapSampler;
uniform sampler2D NoiseSampler;

#include <factions:dead_lands.glsl>
#include <factions:dead_lands_noise.glsl>

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 MainSize;
    vec2 MainDepthSize;
    vec2 MapSize;
    vec2 NoiseSize;
};

layout(std140) uniform FogConfig {
    vec3 DeepColor;
    float Density;
    vec3 CrestColor;
    float WispStrength;
};

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

const int STEPS = 44;
const float REACH = 236.0;

void main() {
    fragColor = vec4(0.0, 0.0, 0.0, 1.0);
    if (!hasData()) {
        return;
    }
    loadZone();
    if (zoneStrength <= 0.002) {
        return;
    }

    mat4 inverseView = readInverseView();
    ivec2 depthSize = textureSize(MainDepthSampler, 0);
    float depth = texelFetch(MainDepthSampler, clamp(ivec2(texCoord * vec2(depthSize)), ivec2(0), depthSize - 1), 0).r;
    vec3 start = sceneOffset(inverseView, texCoord, 1.0);
    vec3 direction = normalize(sceneOffset(inverseView, texCoord, 0.01) - start);
    float far = REACH;
    if (depth > 0.0000001) {
        far = min(far, length(sceneOffset(inverseView, texCoord, depth) - start));
    }
    float near = 0.0;
    float ceiling = zoneTop + 11.0;
    if (cameraPos.y > ceiling) {
        if (direction.y >= -0.0001) {
            return;
        }
        near = (ceiling - cameraPos.y) / direction.y;
    } else if (direction.y > 0.0001) {
        far = min(far, (ceiling - cameraPos.y) / direction.y);
    }
    if (near >= far) {
        return;
    }

    // Noise is anchored to the world so the fog does not slide along with the player.
    vec3 anchor = vec3(float(zoneOrigin.x & 16383), 0.0, float(zoneOrigin.y & 16383));
    vec2 pixel = floor(texCoord * OutSize);
    float jitter = fract(52.9829189 * fract(dot(pixel, vec2(0.06711056, 0.00583715))));
    float day = mix(0.16, 1.0, daylight);
    vec3 skyTint = mix(vec3(0.62, 0.78, 1.15), vec3(1.0), daylight);

    // Now and then something flares up deep inside.
    float beat = floor(seconds / 5.0);
    float beatTime = seconds - beat * 5.0;
    vec2 flarePlace = vec2(hash1(beat + 3.1), hash1(beat + 8.7)) * WINDOW;
    float flare = step(0.55, hash1(beat)) * smoothstep(0.0, 0.35, beatTime) * exp(-beatTime * 1.5);

    vec3 light = vec3(0.0);
    float remaining = 1.0;
    float previous = near;
    for (int i = 0; i < STEPS; i++) {
        float end = near + (far - near) * pow(float(i + 1) / float(STEPS), 1.6);
        float stepLength = end - previous;
        vec3 p = cameraPos + direction * (previous + stepLength * jitter);
        previous = end;

        vec2 zone = zoneAt(p.xz);
        if (zone.y <= 0.003 || p.y > zone.x + 12.0) {
            continue;
        }
        vec3 q = p + anchor;
        float broad = mix(0.5, noise3(q / 32.0 + vec3(seconds * 0.030, seconds * 0.010, -seconds * 0.021)), billow);
        float fine = mix(0.5, noise3(q / 8.0 + vec3(-seconds * 0.085, seconds * 0.060, seconds * 0.055)), billow);
        float below = zone.x + (broad - 0.5) * 17.0 + (fine - 0.5) * 4.5 - p.y;
        if (below <= 0.0) {
            continue;
        }
        float density = zone.y * smoothstep(0.0, 8.0, below) * (0.35 + 0.75 * broad + 0.55 * fine) * (0.8 + 0.5 * smoothstep(4.0, 45.0, below));

        vec3 glow = vec3(0.0);
        for (int n = 0; n < lightCount; n++) {
            float d = lightDistance(p, n);
            float radius = lights[n].w;
            int state = lightStates[n];
            if (carves(state) && radius > 0.5) {
                float ragged = d + (fine - 0.5) * 7.0 + (broad - 0.5) * 4.0;
                density *= smoothstep(radius - 1.5, radius + 4.5, ragged);
                float outside = max(ragged - radius, 0.0);
                glow += EMBER * (0.95 * exp(-outside / 3.2) + 0.28 * exp(-outside / 15.0));
            } else if (state == STATE_UNLIT) {
                glow += COLD * 0.30 * exp(-d / 4.0);
            } else if (state == STATE_SOURCE) {
                float pulse = 0.65 + 0.35 * sin(seconds * 1.7 - d * 0.28);
                glow += BLIGHT * 1.15 * pulse * exp(-d / 17.0);
                density *= 1.0 + 1.1 * exp(-d / 12.0);
            }
            vec3 waveColor = state == STATE_SOURCE_DYING ? vec3(0.95, 0.90, 0.78) : EMBER;
            glow += waveColor * 3.2 * shockwave(d, n);
        }

        float extinction = density * Density * zoneStrength;
        if (extinction <= 0.00001) {
            continue;
        }
        float depthShade = exp(-below / 13.0);
        vec3 scatter = mix(DeepColor, CrestColor, depthShade) * skyTint * day;
        scatter *= 0.75 + 0.5 * broad;
        float ridge = 1.0 - abs(noise3(q / 16.0 + vec3(seconds * 0.05, -seconds * 0.04, 4.0)) * 2.0 - 1.0);
        ridge *= ridge;
        ridge *= ridge;
        scatter += COLD * WispStrength * ridge * ridge * ridge * billow * (1.0 - depthShade);
        scatter += COLD * 0.5 * flare * exp(-length(p.xz - flarePlace) / 26.0);
        scatter += glow;

        float passed = exp(-extinction * stepLength);
        light += scatter * remaining * (1.0 - passed);
        remaining *= passed;
        if (remaining < 0.01) {
            break;
        }
    }

    float dither = (jitter - 0.5) / 255.0;
    fragColor = vec4(clamp(light + dither, 0.0, 1.0), clamp(remaining + dither, 0.0, 1.0));
}
