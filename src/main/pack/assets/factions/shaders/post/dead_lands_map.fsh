#version 330
#extension GL_ARB_separate_shader_objects : require

// Turns the 32x32 cells sent by the server into a smooth fog height and coverage map.

uniform sampler2D MainSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

int cellHeight(ivec2 cell) {
    if (cell.x < 0 || cell.y < 0 || cell.x > 31 || cell.y > 31) {
        return 0;
    }
    int index = cell.y * 32 + cell.x;
    int slot = 40 + index / 3;
    ivec2 pixel = ivec2(slot % 256, textureSize(MainSampler, 0).y - 1 - slot / 256);
    ivec3 bytes = ivec3(texelFetch(MainSampler, pixel, 0).rgb * 255.0 + 0.5);
    return bytes[index % 3];
}

vec4 spline(float t) {
    float s = 1.0 - t;
    return vec4(s * s * s, 3.0 * t * t * t - 6.0 * t * t + 4.0, 3.0 * s * s * s - 6.0 * s * s + 4.0, t * t * t) / 6.0;
}

void main() {
    vec2 position = texCoord * 32.0 - 0.5;
    ivec2 cell = ivec2(floor(position));
    vec4 wx = spline(fract(position.x));
    vec4 wz = spline(fract(position.y));
    float height = 0.0;
    float coverage = 0.0;
    for (int z = 0; z < 4; z++) {
        for (int x = 0; x < 4; x++) {
            int value = cellHeight(cell + ivec2(x - 1, z - 1));
            if (value > 0) {
                float weight = wx[x] * wz[z];
                height += float(value) * weight;
                coverage += weight;
            }
        }
    }
    fragColor = vec4(coverage > 0.0 ? height / coverage / 255.0 : 0.0, coverage, 0.0, 1.0);
}
