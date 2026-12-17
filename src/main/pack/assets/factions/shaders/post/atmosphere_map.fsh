#version 330
#extension GL_ARB_separate_shader_objects : require

// Blends the cells sent by the server into smooth maps of what the mist is like at every place. The third layer has one
// pixel for each mood, with its share at the camera. The fourth says how much of the ground is under mist.

#include <minecraft:globals.glsl>

uniform sampler2D MainSampler;

#include <factions:atmosphere.glsl>

layout(std140) uniform MapConfig {
    float Layer;
};

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

void main() {
    fragColor = vec4(0.0);
    if (!hasData()) {
        return;
    }
    bool shares = Layer > 1.5 && Layer < 2.5;
    if (shares) {
        loadSky();
    }
    vec2 position = (shares ? cameraPos.xz / WINDOW : texCoord) * float(CELLS) - 0.5;
    ivec2 cell = ivec2(floor(position));
    vec4 wx = spline(fract(position.x));
    vec4 wz = spline(fract(position.y));
    int own = int(gl_FragCoord.x);
    float share = 0.0, cover = 0.0;
    float known = 0.0, covered = 0.0, height = 0.0;
    vec4 mist = vec4(0.0), air = vec4(0.0);
    for (int z = 0; z < 4; z++) {
        for (int x = 0; x < 4; x++) {
            ivec2 value = cellAt(cell + ivec2(x - 1, z - 1));
            float weight = wx[x] * wz[z];
            if (value.y == own) {
                share += weight;
            }
            if (value.x >= 0) {
                height += float(value.x) * weight;
                known += weight;
            }
            if (value.y > 0) {
                mist += vec4(MIST[value.y].rgb, MIST[value.y].a) * weight;
                air += AIR[value.y] * weight;
                cover += COVER[value.y] * weight;
                covered += weight;
            }
        }
    }
    if (shares) {
        fragColor = vec4(share);
        return;
    }
    if (covered <= 0.001) {
        return;
    }
    // Colours and heights are those of the moods alone, only the density fades towards places without one.
    if (Layer < 0.5) {
        fragColor = vec4(height / max(known, 0.001) / 255.0, mist.a * 12.0, air.x / covered / 32.0, air.w);
    } else if (Layer > 2.5) {
        fragColor = vec4(cover / covered);
    } else {
        fragColor = vec4(mist.rgb / covered, air.y / covered * 0.5);
    }
}
