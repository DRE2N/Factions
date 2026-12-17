#version 330
#extension GL_ARB_separate_shader_objects : require

// Marches through the mist. Output: light scattered towards the camera, and in alpha how much of the scene remains.

#include <minecraft:globals.glsl>

uniform sampler2D MainSampler;
uniform sampler2D MainDepthSampler;
uniform sampler2D PlaceSampler;
uniform sampler2D ColorSampler;
uniform sampler2D NoiseSampler;
uniform sampler2D MoodSampler;
uniform sampler2D CoverSampler;

#include <factions:atmosphere.glsl>
#include <factions:dead_lands_noise.glsl>

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 MainSize;
    vec2 MainDepthSize;
    vec2 PlaceSize;
    vec2 ColorSize;
    vec2 NoiseSize;
    vec2 MoodSize;
    vec2 CoverSize;
};

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

const int STEPS = 26;
const float REACH = 190.0;

// 1 inside a bank of mist, 0 in the clear air between them.
float bank(vec2 world, float cover, vec2 wind) {
    // Turned and bent, or the edges would line up with the blocks and look like walls.
    vec2 place = mat2(0.79, 0.61, -0.61, 0.79) * (world + wind);
    vec2 cell = floor(place / 21.0);
    vec2 f = place / 21.0 - cell;
    f = f * f * (3.0 - 2.0 * f);
    // The two channels are unrelated here, so one lookup bends both ways.
    place += (textureLod(NoiseSampler, (mod(cell, 256.0) + f + 0.5) / 257.0, 0.0).rg - 0.5) * 34.0;
    float edge = 0.70 - 0.50 * cover;
    return smoothstep(edge, edge + 0.26, noise3(vec3(place / 44.0, 5.0)));
}

void main() {
    fragColor = vec4(0.0, 0.0, 0.0, 1.0);
    if (!hasData()) {
        return;
    }
    loadSky();
    if (strength <= 0.01) {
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

    vec2 pixel = floor(texCoord * OutSize);
    float jitter = fract(52.9829189 * fract(dot(pixel, vec2(0.06711056, 0.00583715))));
    // At night the mist keeps some light of its own, how much depends on the place.
    float glow = 0.0;
    for (int i = 0; i < MOODS; i++) {
        glow += AIR[i].z * texelFetch(MoodSampler, ivec2(i, 0), 0).r;
    }
    vec3 ambient = mix(vec3(0.10, 0.12, 0.18) + glow, vec3(0.90), daylight);
    float toSun = max(dot(direction, sun), 0.0);
    // Beams are easiest to see when looking towards the light.
    float beamLight = (0.35 + 1.1 * toSun * toSun * toSun) * mix(0.16, 0.62, daylight);
    vec3 beamColor = mix(vec3(0.55, 0.70, 1.0), vec3(1.0, 0.93, 0.74), daylight);

    // The banks wander in a wide circle that closes when the clock wraps.
    vec2 wind = vec2(cos(GameTime * 6.2831853), sin(GameTime * 6.2831853)) * 60.0;

    vec3 light = vec3(0.0);
    float remaining = 1.0;
    float previous = 0.0;
    for (int i = 0; i < STEPS; i++) {
        float end = far * pow(float(i + 1) / float(STEPS), 1.7);
        float stepLength = end - previous;
        float s = previous + stepLength * jitter;
        previous = end;
        vec3 p = cameraPos + direction * s;
        vec2 uv = p.xz / WINDOW;
        if (any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) {
            break;
        }
        vec4 place = textureLod(PlaceSampler, uv, 0.0);
        if (place.g <= 0.003) {
            continue;
        }
        float ground = groundBase + place.r * 255.0 * groundStep;
        float thickness = place.b * 32.0;
        float above = p.y - ground;
        // Beams reach higher than the mist, up into the crowns of the trees.
        if (above > max(thickness * 3.2, 34.0)) {
            continue;
        }
        vec4 color = textureLod(ColorSampler, uv, 0.0);
        vec3 q = p + anchor;
        float beaming = color.a * 2.0;
        float banked = bank(q.xz, textureLod(CoverSampler, uv, 0.0).r, wind);
        if (banked <= 0.0 && beaming <= 0.02) {
            continue;
        }
        // A bank is lower towards its edge.
        thickness *= 0.45 + 0.75 * banked;
        float broad = mix(0.5, noise3(q / vec3(30.0, 14.0, 30.0) + vec3(seconds * 0.030, 0.0, -seconds * 0.022)), billow);
        float fine = mix(0.5, noise3(q / vec3(9.0, 5.0, 9.0) + vec3(-seconds * 0.06, seconds * 0.03, seconds * 0.05)), billow);
        float body = broad * 0.65 + fine * 0.35;
        float layer = smoothstep(1.0, 0.0, (above - thickness * (body * 1.9 - 0.6)) / (thickness * 1.1));
        // The space around the player stays clear.
        float clearing = smoothstep(2.0, 22.0, s) * (1.0 - smoothstep(150.0, REACH, s));
        float density = place.g / 12.0 * clearing * (layer * banked * (0.45 + 2.5 * body * body));

        float beams = 0.0;
        if (beaming > 0.02) {
            vec2 foot = (q.xz - sun.xz / sun.y * p.y) / 5.5;
            float gap = noise3(vec3(foot, 3.0 + seconds * 0.012 * billow)) * 0.6 + noise3(vec3(foot * 2.3 + 40.0, 9.0)) * 0.4;
            beams = smoothstep(0.54, 0.70, gap) * smoothstep(34.0, 14.0, above) * smoothstep(-6.0, 0.0, above);
            density += place.g / 12.0 * clearing * beams * beaming * 0.45;
        }
        float extinction = density * strength;
        if (extinction <= 0.00001) {
            continue;
        }
        // Scattered light is brighter at the top of the mist.
        vec3 scatter = color.rgb * ambient * (0.72 + 0.28 * smoothstep(-2.0, thickness, above));
        scatter += beamColor * beams * beaming * beamLight;
        float passed = exp(-extinction * stepLength);
        light += scatter * remaining * (1.0 - passed);
        remaining *= passed;
    }
    float dither = (jitter - 0.5) / 255.0;
    fragColor = vec4(clamp(light + dither, 0.0, 1.0), clamp(remaining + dither, 0.0, 1.0));
}
