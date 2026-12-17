#ifndef FACTIONS_DEAD_LANDS_GLSL
#define FACTIONS_DEAD_LANDS_GLSL

// Reads the zone data the server writes into the top-left pixels of the frame.
// Include after minecraft:globals.glsl; needs MainSampler and MapSampler.

const float WINDOW = 512.0;
const int MAX_LIGHTS = 10;

const int STATE_UNLIT = 0;
const int STATE_IGNITING = 1;
const int STATE_LIT = 2;
const int STATE_DYING = 3;
const int STATE_SOURCE = 4;
const int STATE_SOURCE_DYING = 5;

const vec3 EMBER = vec3(1.0, 0.56, 0.20);
const vec3 COLD = vec3(0.16, 0.62, 0.56);
const vec3 BLIGHT = vec3(0.56, 0.14, 0.62);

ivec3 slotBytes(int slot) {
    ivec2 pixel = ivec2(slot % 256, textureSize(MainSampler, 0).y - 1 - slot / 256);
    return ivec3(texelFetch(MainSampler, pixel, 0).rgb * 255.0 + 0.5);
}

int slotValue(int slot) {
    ivec3 b = slotBytes(slot);
    return (b.r << 16) | (b.g << 8) | b.b;
}

bool hasData() {
    return textureSize(MainSampler, 0).x >= 256 && slotValue(0) == 0xDEAD1A && slotValue(9) == 0xDEAD1B;
}

mat4 readInverseView() {
    mat4 result;
    for (int i = 0; i < 16; i++) {
        int high = slotValue(512 + i * 2);
        int low = slotValue(513 + i * 2);
        result[i / 4][i % 4] = uintBitsToFloat((uint(high) << 8) | uint(low));
    }
    return result;
}

// Zone state, filled by loadZone().
ivec2 zoneOrigin;
float zoneBase;
float zoneTop;
float zoneStrength;
float exposureLeft;
float insideZone;
float insideLight;
float daylight;
vec3 cameraPos;
float seconds;
float billow;
int lightCount;
vec4 lights[MAX_LIGHTS];
int lightStates[MAX_LIGHTS];
float lightAges[MAX_LIGHTS];

float ticksSince(int start) {
    float age = mod(GameTime * 24000.0 - float(start) + 24000.0, 24000.0);
    // A start slightly ahead of the client clock wraps to almost a full day.
    return age > 23000.0 ? 0.0 : age;
}

void loadZone() {
    zoneOrigin = ivec2(slotValue(1), slotValue(2)) - 8388608;
    int heights = slotValue(3);
    zoneBase = float(heights >> 12) - 2048.0;
    zoneTop = zoneBase + float(heights & 4095);

    ivec3 fade = slotBytes(5);
    int timing = slotValue(6);
    lightCount = min(timing & 15, MAX_LIGHTS);
    zoneStrength = float(fade.g) / 255.0;
    if (fade.b > 0) {
        zoneStrength = mix(float(fade.r) / 255.0, zoneStrength, smoothstep(0.0, 1.0, ticksSince(timing >> 4) / (float(fade.b) * 20.0)));
    }
    ivec3 player = slotBytes(7);
    exposureLeft = float(player.r) / 255.0;
    insideZone = float(player.g) / 255.0;
    daylight = float(player.b) / 255.0;
    insideLight = float(slotBytes(8).r) / 255.0;

    cameraPos = vec3(ivec3(CameraBlockPos.x - zoneOrigin.x, CameraBlockPos.y, CameraBlockPos.z - zoneOrigin.y)) - CameraOffset;
    seconds = GameTime * 1200.0;
    // The clock wraps every 20 minutes, so the moving noise settles around that point.
    billow = smoothstep(0.0, 0.01, GameTime) * (1.0 - smoothstep(0.99, 1.0, GameTime));

    for (int i = 0; i < lightCount; i++) {
        int place = slotValue(10 + i * 3);
        int shape = slotValue(11 + i * 3);
        float radius = float((shape >> 4) & 255);
        int state = shape & 15;
        float age = ticksSince(slotValue(12 + i * 3)) / 20.0;
        if (state == STATE_IGNITING) {
            float t = clamp(age / 2.6, 0.0, 1.0) - 1.0;
            radius *= 1.0 + 2.4 * t * t * t + 1.4 * t * t;
        } else if (state == STATE_DYING) {
            radius *= 1.0 - smoothstep(0.0, 3.0, age);
        }
        lights[i] = vec4(float(place >> 12) + 0.5, float(shape >> 12) - 63.5, float(place & 4095) + 0.5, radius);
        lightStates[i] = state;
        lightAges[i] = age;
    }
}

bool carves(int state) {
    return state == STATE_IGNITING || state == STATE_LIT || state == STATE_DYING;
}

float lightDistance(vec3 p, int i) {
    return length((p - lights[i].xyz) * vec3(1.0, 0.85, 1.0));
}

// The wave that runs outwards when a brazier is lit or a source breaks.
float shockwave(float d, int i) {
    float age = lightAges[i];
    bool source = lightStates[i] == STATE_SOURCE_DYING;
    if (lightStates[i] != STATE_IGNITING && !source) {
        return 0.0;
    }
    float duration = source ? 9.0 : 4.0;
    if (age >= duration) {
        return 0.0;
    }
    float offset = (d - age * (source ? 26.0 : 19.0)) / (source ? 4.0 : 2.2);
    float fade = 1.0 - age / duration;
    return exp(-offset * offset) * fade * fade;
}

// rgb: smoothed fog top (r) and how much of the zone covers this spot (g).
vec2 zoneAt(vec2 p) {
    vec2 uv = p / WINDOW;
    if (any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) {
        return vec2(zoneBase, 0.0);
    }
    vec2 m = textureLod(MapSampler, uv, 0.0).rg;
    float edge = 1.0 - smoothstep(185.0, 235.0, length(p - cameraPos.xz));
    return vec2(zoneBase + m.r * 255.0, smoothstep(0.08, 0.75, m.g) * edge);
}

vec3 sceneOffset(mat4 inverseView, vec2 uv, float depth) {
    vec4 p = inverseView * vec4(uv * 2.0 - 1.0, depth, 1.0);
    return p.xyz / p.w;
}

#endif
