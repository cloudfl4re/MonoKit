#version 330 core

layout(location = 0) in vec2 Position;
layout(location = 1) in vec4 InstPosSize;
layout(location = 2) in vec4 InstVelStretch;
layout(location = 3) in vec4 InstColor;
layout(location = 4) in vec4 InstMeta;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float TimeSec;

out vec2 stripCoord;
out vec3 worldNormal;
out vec3 worldViewDir;
flat out vec4 vertexColor;
flat out float twistSigned;

void main() {
    float sp = sin(InstVelStretch.x);
    float cp = cos(InstVelStretch.x);
    float sy = sin(InstVelStretch.y);
    float cy = cos(InstVelStretch.y);
    vec3 T = vec3(sy * sp, cp, cy * sp);
    vec3 U0 = vec3(cy, 0.0, -sy);
    vec3 V0 = vec3(-sy * cp, sp, -cy * cp);

    float s = Position.y;
    float aspect = max(1.0, InstVelStretch.w);
    twistSigned = InstMeta.w;
    float twist = abs(twistSigned);
    float angle = InstVelStretch.z + s * twist;
    vec3 U = U0 * cos(angle) + V0 * sin(angle);
    vec3 dU = (V0 * cos(angle) - U0 * sin(angle)) * twist;

    float seed = InstMeta.y;
    float amp = aspect * InstMeta.z * smoothstep(0.01, 0.10, twist);
    float phase = TimeSec * (3.2 + 2.7 * seed) + seed * 6.283185 + InstMeta.x * 2.0;
    float wave = s * 3.8 + phase;
    float curl = s * 5.2 - phase * 0.73;
    vec3 spine = T * (s * aspect) + amp * (V0 * sin(wave) + U0 * (0.36 * sin(curl)));
    vec3 dSpine = T * aspect + amp * (V0 * (3.8 * cos(wave)) + U0 * (0.36 * 5.2 * cos(curl)));
    vec3 relPos = InstPosSize.xyz + InstPosSize.w * (spine - Position.x * U);
    worldNormal = normalize(cross(dSpine - Position.x * dU, U));
    worldViewDir = -relPos;
    stripCoord = Position;
    vertexColor = InstColor;
    gl_Position = ProjMat * ModelViewMat * vec4(relPos, 1.0);
}
