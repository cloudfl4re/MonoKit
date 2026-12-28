#version 330 core

layout(location = 0) in vec2 Position;
layout(location = 1) in vec4 InstPosSize;
layout(location = 2) in vec4 InstVelStretch;
layout(location = 3) in vec4 InstColor;
layout(location = 4) in vec4 InstMeta;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 CameraRight;
uniform vec3 CameraUp;
uniform vec2 QuadBounds;

out vec2 texCoord0;
out vec4 vertexColor;
out vec4 particleMeta;
out vec3 viewPos;
out float vertexDistance;
out float softRange;

void main() {
    vec3 relPos = InstPosSize.xyz;
    float size = InstPosSize.w;
    float stretch = InstVelStretch.w;
    vec2 corner = Position * QuadBounds.x;

    vec3 worldOffset;
    if (stretch > 0.001) {
        vec3 vel = InstVelStretch.xyz;
        float speed = length(vel);
        vec3 axis = speed > 1e-4 ? (vel / speed) : CameraUp;
        float relLen = length(relPos);
        vec3 viewDir = relLen > 1e-4 ? (-relPos / relLen) : vec3(0.0, 0.0, 1.0);
        vec3 side = cross(axis, viewDir);
        float sideLen = length(side);
        if (sideLen > 1e-4) {
            side /= sideLen;
        } else {
            side = CameraRight;
            axis = CameraUp;
        }
        float halfLen = size * stretch + speed * 0.02;
        worldOffset = side * (corner.x * size) + axis * (corner.y * halfLen);
        softRange = clamp(size * 0.55, 0.18, 1.1);
    } else {
        float c = InstVelStretch.x;
        float s = InstVelStretch.y;
        vec2 rotated = vec2(corner.x * c - corner.y * s, corner.x * s + corner.y * c) * size;
        worldOffset = CameraRight * rotated.x + CameraUp * rotated.y;
        softRange = InstVelStretch.z > 0.001 ? clamp(size * InstVelStretch.z, 0.15, 1.45) : 0.0;
    }

    vec4 vp = ModelViewMat * vec4(relPos + worldOffset, 1.0);
    gl_Position = ProjMat * vp;
    viewPos = vp.xyz;
    vertexDistance = length(vp.xyz);
    texCoord0 = Position * (0.5 * QuadBounds.x) + 0.5;
    vertexColor = InstColor;
    particleMeta = InstMeta;
}
