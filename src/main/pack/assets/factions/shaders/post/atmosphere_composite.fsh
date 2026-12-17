#version 330
#extension GL_ARB_separate_shader_objects : require

// Puts the mist over the scene, lets things drift through the air and sets the mood of the light.

#include <minecraft:globals.glsl>

uniform sampler2D MainSampler;
uniform sampler2D MainDepthSampler;
uniform sampler2D PlaceSampler;
uniform sampler2D ColorSampler;
uniform sampler2D NoiseSampler;
uniform sampler2D MoodSampler;
uniform sampler2D MistSampler;

#include <factions:atmosphere.glsl>
#include <factions:dead_lands_noise.glsl>

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);
// Rows at the top edge that carry data, and the lower ones that only this effect and the Dead Lands share.
const int MINIMAP_ROW = 6;
const int LAST_ROW = 9;
const int SHARED_ROWS = 5;
const int MOTE_STEPS = 16;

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

// The mist is rendered small; only take neighbours that lie at a similar depth so edges stay sharp.
vec4 mistAt(vec2 uv, float depth) {
    ivec2 size = textureSize(MistSampler, 0);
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
            sum += texelFetch(MistSampler, pixel, 0) * weight;
            total += weight;
        }
    }
    return sum / total;
}

vec3 hash3(vec3 cell) {
    uvec3 v = uvec3(ivec3(cell) + 32768) * uvec3(1664525u, 1013904223u, 826366247u);
    v.x += v.y * v.z; v.y += v.z * v.x; v.z += v.x * v.y;
    v ^= v >> 16u;
    v.x += v.y * v.z; v.y += v.z * v.x; v.z += v.x * v.y;
    return vec3(v >> 8u) / 16777216.0;
}

// Walks through the cells of a grid that moves with the wind. Each can hold one mote.
// x: how much of the pixel motes cover, y: the same, only for those that shine.
vec2 motes(int mood, vec3 direction, float limit, float footprint) {
    vec3 drift = DRIFT[mood].xyz;
    float size = 1.5;
    vec3 start = (cameraPos + anchor - drift * seconds) / size;
    vec3 way = normalize(drift);
    float stretch = SHAPE[mood].y;
    vec3 cell = floor(start);
    vec3 side = sign(direction);
    vec3 pace = 1.0 / max(abs(direction), 0.00001);
    vec3 next = (cell + max(side, 0.0) - start) * side * pace;
    vec2 result = vec2(0.0);
    for (int i = 0; i < MOTE_STEPS; i++) {
        vec3 random = hash3(cell);
        if (random.x < DRIFT[mood].w) {
            float own = random.x / DRIFT[mood].w;
            float phase = own * 6.2831853;
            vec3 sway = vec3(sin(seconds * 0.7 + phase), cos(seconds * 0.5 + phase * 2.0), sin(seconds * 0.6 + phase * 3.0));
            vec3 center = (cell + 0.5 + (vec3(fract(own * 17.0), random.yz) - 0.5) * 0.6 + sway * 0.1 - start) * size;
            float along = dot(center, direction);
            if (along > 0.6 && along < limit) {
                vec3 offset = center - direction * along;
                // Shorter along its way, which makes the drawn mote longer.
                offset -= way * dot(offset, way) * (1.0 - 1.0 / stretch);
                float radius = SHAPE[mood].x * (0.6 + 0.8 * random.y);
                // One pixel is the smallest they get; from there on they fade instead.
                float drawn = max(radius, along * footprint);
                float cover = smoothstep(drawn, drawn * 0.35, length(offset)) * min(1.0, radius * radius / (drawn * drawn) * 1.6);
                cover *= smoothstep(0.6, 2.2, along) * (1.0 - smoothstep(12.0, 21.0, along));
                float flicker = 0.5 + 0.5 * sin(seconds * (0.8 + random.z * 1.6) + phase);
                result += cover * vec2(1.0, flicker * flicker);
            }
        }
        if (next.x < next.y && next.x < next.z) {
            if (next.x * size > limit) break;
            next.x += pace.x; cell.x += side.x;
        } else if (next.y < next.z) {
            if (next.y * size > limit) break;
            next.y += pace.y; cell.y += side.y;
        } else {
            if (next.z * size > limit) break;
            next.z += pace.z; cell.z += side.z;
        }
    }
    return min(result, 1.0);
}

// Lights that wander over the ground at night.
vec3 wanderers(vec3 direction, float limit) {
    const float SPACING = 30.0;
    vec3 glow = vec3(0.0);
    ivec2 home = ivec2(floor((cameraPos.xz + anchor.xz) / SPACING));
    for (int z = -1; z <= 1; z++) {
        for (int x = -1; x <= 1; x++) {
            ivec2 cell = home + ivec2(x, z);
            vec3 random = hash3(vec3(cell, 7.0));
            float phase = random.x * 6.2831853;
            vec2 place = (vec2(cell) + 0.2 + 0.6 * random.yz) * SPACING - anchor.xz;
            place += vec2(sin(seconds * 0.17 + phase), cos(seconds * 0.13 + phase * 2.0)) * 4.0 * billow;
            vec4 here = textureLod(PlaceSampler, place / WINDOW, 0.0);
            if (here.a < 0.02) {
                continue;
            }
            float y = groundBase + here.r * 255.0 * groundStep + 2.6 + sin(seconds * 0.5 + phase) * 0.7;
            vec3 center = vec3(place.x, y, place.y) - cameraPos;
            float along = dot(center, direction);
            if (along <= 0.5) {
                continue;
            }
            float off = length(center - direction * along);
            float visible = smoothstep(along - 1.2, along + 0.2, limit);
            // They go out when someone comes close.
            float shy = smoothstep(4.0, 12.0, along) * (1.0 - smoothstep(34.0, 52.0, along));
            float pulse = 0.55 + 0.45 * sin(seconds * 0.9 + phase * 3.0);
            vec4 mist = textureLod(ColorSampler, place / WINDOW, 0.0);
            vec3 color = mist.b > mist.g ? vec3(0.62, 0.72, 1.0) : vec3(0.45, 0.95, 0.60);
            glow += (color * exp(-off * off * 1.1) * 0.42 + vec3(0.95, 1.0, 0.95) * exp(-off * off * 70.0) * 1.0) * visible * shy * pulse * here.a;
        }
    }
    return glow * (1.0 - daylight) * strength;
}

void main() {
    ivec2 size = textureSize(MainSampler, 0);
    if (!hasData()) {
        fragColor = vec4(texture(MainSampler, texCoord).rgb, 1.0);
        return;
    }
    if (int(texCoord.y * float(size.y)) >= size.y - SHARED_ROWS && hasDeadLands() || isMapData(ivec2(texCoord * vec2(size)))) {
        fragColor = vec4(texelFetch(MainSampler, ivec2(texCoord * vec2(size)), 0).rgb, 1.0);
        return;
    }
    loadSky();
    float moodShares[MOODS];
    int mood = 1;
    for (int i = 0; i < MOODS; i++) {
        moodShares[i] = texelFetch(MoodSampler, ivec2(i, 0), 0).r;
        if (i > 1 && moodShares[i] > moodShares[mood]) {
            mood = i;
        }
    }
    mat4 inverseView = readInverseView();
    vec3 start = sceneOffset(inverseView, texCoord, 1.0);
    vec3 direction = normalize(sceneOffset(inverseView, texCoord, 0.01) - start);

    vec2 uv = texCoord;
    float depth = depthAt(uv);
    float limit = depth > 0.0000001 ? length(sceneOffset(inverseView, uv, depth)) : 1000.0;

    // Hot air over distant ground.
    float heat = (moodShares[DUST] * daylight + moodShares[EMBER] * 0.8) * strength;
    if (heat > 0.02 && limit > 24.0) {
        vec2 wave = vec2(noise3(vec3(direction.xz * 60.0, direction.y * 90.0 - seconds * 1.1)), noise3(vec3(direction.xz * 60.0 + 70.0, direction.y * 90.0 - seconds * 1.3))) - 0.5;
        float level = 1.0 - smoothstep(0.02, 0.16, abs(direction.y + 0.03));
        vec2 moved = uv + wave * vec2(0.4, 1.0) * 0.0045 * heat * level * smoothstep(24.0, 90.0, limit);
        // Nothing near may be smeared into the distance.
        if (depthAt(moved) < depth * 2.0 + 0.0000001) {
            uv = moved;
        }
    }
    vec3 color = scene(uv);
    vec4 mist = mistAt(texCoord, depth);
    color = color * mist.a + mist.rgb;

    // Hand pixels are closer than anything in the world and keep their look.
    if (limit > 1.0) {
        if (daylight < 1.0) {
            color += wanderers(direction, limit);
        }
        float share = smoothstep(0.35, 0.8, moodShares[mood]) * strength * billow;
        if (share > 0.01) {
            vec2 mote = motes(mood, direction, limit, 1.1 / float(size.y)) * share;
            vec4 look = MOTE[mood];
            vec3 lit = look.rgb * mix(0.12, 0.95, daylight);
            // Shining motes are strong at night and only a hint by day.
            color = mix(color, lit, mote.x * (1.0 - look.a) * 0.75);
            color += look.rgb * mote.y * look.a * mix(1.0, 0.55, daylight);
        }
    }

    vec4 grade = vec4(0.0);
    for (int i = 0; i < MOODS; i++) {
        grade += GRADE[i] * moodShares[i];
    }
    grade = mix(vec4(1.0), grade, strength);
    color = max(mix(vec3(dot(color, LUMA)), color, grade.a), 0.0) * grade.rgb;
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
