#ifndef FACTIONS_ATMOSPHERE_GLSL
#define FACTIONS_ATMOSPHERE_GLSL

// Reads the moods around the player that the server writes into the top rows of the frame, and knows how each looks.
// Include after minecraft:globals.glsl; needs MainSampler.

const int CELLS = 14;
const float CELL_SIZE = 32.0;
const float WINDOW = 448.0;
const int HEADER = 382;
const int GRID = 400;

// In the order of the server. 0 is a place without a mood.
const int MOODS = 16;
const int EXALTED = 1;
const int ANCIENT = 2;
const int MIRE = 3;
const int BATTLEFIELD = 4;
const int DUST = 5;
const int SNOW = 6;
const int EMBER = 7;
const int BLOOD = 8;
const int GREENWOOD = 9;
const int ARBOR = 10;
const int BIRCH = 11;
const int TAIGA = 12;
const int PINE = 13;
const int BLOSSOM = 14;
const int AUTUMN = 15;

// Mist by day, and how much of it one block holds.
const vec4 MIST[MOODS] = vec4[](vec4(0.0),
        vec4(0.70, 0.75, 0.95, 0.017),
        vec4(0.55, 0.67, 0.52, 0.026),
        vec4(0.53, 0.62, 0.40, 0.050),
        vec4(0.47, 0.50, 0.54, 0.034),
        vec4(0.86, 0.74, 0.56, 0.020),
        vec4(0.88, 0.93, 1.00, 0.022),
        vec4(0.36, 0.27, 0.24, 0.028),
        vec4(0.55, 0.20, 0.18, 0.034),
        vec4(0.74, 0.80, 0.66, 0.015),
        vec4(0.58, 0.72, 0.50, 0.022),
        vec4(0.90, 0.90, 0.78, 0.014),
        vec4(0.56, 0.68, 0.74, 0.026),
        vec4(0.92, 0.82, 0.58, 0.014),
        vec4(0.88, 0.72, 0.80, 0.018),
        vec4(0.88, 0.68, 0.40, 0.020));
// x: height of the mist in blocks, y: beams of light, z: glow of the mist at night, w: wandering lights at night.
const vec4 AIR[MOODS] = vec4[](vec4(8.0, 0.0, 0.0, 0.0),
        vec4(11.0, 1.0, 0.30, 0.8),
        vec4(13.0, 1.2, 0.04, 0.25),
        vec4(6.0, 0.3, 0.06, 1.0),
        vec4(13.0, 0.0, 0.0, 0.0),
        vec4(10.0, 0.0, 0.0, 0.0),
        vec4(16.0, 0.0, 0.10, 0.0),
        vec4(20.0, 0.0, 0.60, 0.0),
        vec4(9.0, 0.4, 0.12, 0.0),
        vec4(12.0, 1.3, 0.03, 0.0),
        vec4(18.0, 1.5, 0.05, 0.35),
        vec4(9.0, 1.1, 0.05, 0.0),
        vec4(10.0, 0.55, 0.04, 0.0),
        vec4(14.0, 0.9, 0.0, 0.0),
        vec4(8.0, 0.8, 0.20, 0.5),
        vec4(12.0, 1.2, 0.05, 0.0));
// The mist lies in separate banks with clear air between them. How much of the ground they cover.
const float COVER[MOODS] = float[](0.0, 0.45, 0.45, 0.70, 0.55, 0.35, 0.40, 0.50, 0.55, 0.20, 0.40, 0.10, 0.42, 0.05, 0.38, 0.22);
// The colour cast over the whole view, and the saturation.
const vec4 GRADE[MOODS] = vec4[](vec4(1.0),
        vec4(1.00, 0.99, 1.05, 1.10),
        vec4(0.95, 1.03, 0.93, 1.05),
        vec4(0.96, 1.01, 0.88, 0.86),
        vec4(0.97, 0.98, 1.00, 0.72),
        vec4(1.06, 1.00, 0.90, 1.00),
        vec4(0.96, 1.00, 1.05, 0.90),
        vec4(1.05, 0.97, 0.91, 0.90),
        vec4(1.06, 0.94, 0.92, 0.92),
        vec4(1.01, 1.01, 0.96, 1.04),
        vec4(0.98, 1.02, 0.94, 1.01),
        vec4(1.03, 1.01, 0.95, 1.03),
        vec4(0.95, 1.00, 1.03, 0.93),
        vec4(1.04, 1.00, 0.91, 1.02),
        vec4(1.03, 0.99, 1.02, 1.06),
        vec4(1.05, 0.99, 0.88, 1.04));
// What drifts through the air: colour, and how much it shines by itself.
const vec4 MOTE[MOODS] = vec4[](vec4(0.0),
        vec4(0.72, 0.80, 1.00, 1.0),
        vec4(0.86, 0.92, 0.55, 0.45),
        vec4(0.72, 0.95, 0.35, 0.7),
        vec4(0.50, 0.50, 0.52, 0.0),
        vec4(0.92, 0.78, 0.55, 0.0),
        vec4(0.97, 0.98, 1.00, 0.1),
        vec4(1.00, 0.45, 0.12, 1.0),
        vec4(0.80, 0.16, 0.12, 0.4),
        vec4(0.95, 0.90, 0.50, 0.8),
        vec4(0.75, 1.00, 0.45, 0.9),
        vec4(1.00, 0.93, 0.70, 0.5),
        vec4(0.70, 0.80, 0.78, 0.1),
        vec4(1.00, 0.86, 0.50, 0.35),
        vec4(1.00, 0.70, 0.85, 0.7),
        vec4(1.00, 0.75, 0.35, 0.5));
// Its speed in blocks per second, and how many of the places for a mote are taken.
const vec4 DRIFT[MOODS] = vec4[](vec4(0.0),
        vec4(0.10, 0.16, 0.06, 0.40),
        vec4(0.12, -0.05, 0.07, 0.35),
        vec4(0.05, 0.06, 0.04, 0.30),
        vec4(0.70, -0.30, 0.25, 0.45),
        vec4(5.50, -0.15, 1.80, 0.55),
        vec4(6.00, -1.60, 2.40, 0.85),
        vec4(0.50, 1.10, 0.30, 0.55),
        vec4(0.25, -0.22, 0.15, 0.35),
        vec4(0.14, -0.03, 0.08, 0.28),
        vec4(0.08, 0.04, 0.06, 0.38),
        vec4(0.22, -0.04, 0.10, 0.30),
        vec4(0.18, -0.10, 0.10, 0.25),
        vec4(0.35, 0.05, 0.15, 0.35),
        vec4(0.08, 0.08, 0.05, 0.35),
        vec4(0.16, -0.05, 0.08, 0.30));
// x: radius in blocks, y: how far it is drawn out along its way.
const vec2 SHAPE[MOODS] = vec2[](vec2(0.0),
        vec2(0.028, 1.0),
        vec2(0.020, 1.0),
        vec2(0.024, 1.0),
        vec2(0.030, 1.3),
        vec2(0.016, 9.0),
        vec2(0.022, 4.0),
        vec2(0.024, 2.2),
        vec2(0.026, 1.0),
        vec2(0.018, 1.0),
        vec2(0.022, 1.0),
        vec2(0.016, 1.0),
        vec2(0.014, 1.0),
        vec2(0.014, 1.0),
        vec2(0.020, 1.0),
        vec2(0.018, 1.0));

ivec3 slotBytes(int slot) {
    ivec2 pixel = ivec2(slot % 256, textureSize(MainSampler, 0).y - 1 - slot / 256);
    return ivec3(texelFetch(MainSampler, pixel, 0).rgb * 255.0 + 0.5);
}

int slotValue(int slot) {
    ivec3 b = slotBytes(slot);
    return (b.r << 16) | (b.g << 8) | b.b;
}

bool hasData() {
    return textureSize(MainSampler, 0).x >= 256 && slotValue(HEADER) == 0xA7305E && slotValue(HEADER + 6) == 0xA7305F;
}

// The Dead Lands use the same rows, run later, and clean them up.
bool hasDeadLands() {
    return slotValue(0) == 0xDEAD1A;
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

// x: height above the base in steps, -1 for unknown terrain, y: mood.
ivec2 cellAt(ivec2 cell) {
    if (any(lessThan(cell, ivec2(0))) || any(greaterThanEqual(cell, ivec2(CELLS)))) {
        return ivec2(-1, 0);
    }
    int index = cell.y * CELLS + cell.x;
    int value = slotValue(GRID + index / 2);
    value = index % 2 == 0 ? value >> 12 : value & 4095;
    return ivec2((value >> 4) - 1, min(value & 15, MOODS - 1));
}

vec4 spline(float t) {
    float s = 1.0 - t;
    return vec4(s * s * s, 3.0 * t * t * t - 6.0 * t * t + 4.0, 3.0 * s * s * s - 6.0 * s * s + 4.0, t * t * t) / 6.0;
}

vec3 sceneOffset(mat4 inverseView, vec2 uv, float depth) {
    vec4 p = inverseView * vec4(uv * 2.0 - 1.0, depth, 1.0);
    return p.xyz / p.w;
}

// Filled by loadSky().
vec2 origin;
float groundBase;
float groundStep;
// How much of the effect shows: less under a roof, and less for those who have been here for a while.
float strength;
float daylight;
vec3 sun;
vec3 cameraPos;
// Noise and motes are anchored to the world so they do not slide along with the player.
vec3 anchor;
float seconds;
float billow;

void loadSky() {
    ivec2 corner = ivec2(slotValue(HEADER + 1), slotValue(HEADER + 2)) - 8388608;
    int heights = slotValue(HEADER + 3);
    groundBase = float(heights >> 12) - 2048.0;
    groundStep = float(heights & 4095);
    ivec3 shown = slotBytes(HEADER + 5);
    strength = float(shown.g * shown.b) / 65025.0;

    // Either the distance to the game time or, marked with a bit, the time itself where it stands still.
    int clock = slotValue(HEADER + 4);
    float day = fract(((clock >= 65536 ? 0.0 : GameTime * 24000.0) + float(clock & 65535)) / 24000.0);
    float angle = (day - 0.25) * 6.2831853;
    daylight = clamp(cos(angle) * 2.0 + 0.5, 0.0, 1.0);
    // Never flat, or the beams would get endlessly long. The moon takes over at night.
    sun = normalize(vec3(-sin(angle) * sign(cos(angle)), max(abs(cos(angle)), 0.45), 0.22));

    cameraPos = vec3(ivec3(CameraBlockPos.x - corner.x, CameraBlockPos.y, CameraBlockPos.z - corner.y)) - CameraOffset;
    anchor = vec3(float(corner.x & 16383), 0.0, float(corner.y & 16383));
    seconds = GameTime * 1200.0;
    // The clock wraps every 20 minutes, so everything that moves settles around that point.
    billow = smoothstep(0.0, 0.01, GameTime) * (1.0 - smoothstep(0.99, 1.0, GameTime));
}

#endif
