#version 330 core

layout(location = 0) in vec2 Position;
layout(location = 1) in vec4 InstOrigin;
layout(location = 2) in vec4 InstAxis;
layout(location = 3) in vec4 InstColor;
layout(location = 4) in vec4 InstDynamics;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec3 eyeRay;
flat out vec4 jetOrigin;
flat out vec4 jetAxis;
flat out vec4 jetColor;
flat out vec4 jetDynamics;

void main() {
    vec3 base = (ModelViewMat * vec4(InstOrigin.xyz, 1.0)).xyz;
    vec3 tip = base + mat3(ModelViewMat) * InstAxis.xyz * InstOrigin.w * InstDynamics.x;
    float radius = InstAxis.w < 0.0 ? -InstAxis.w : InstAxis.w * 1.7;
    vec3 low = min(base, tip) - vec3(radius);
    vec3 high = max(base, tip) + vec3(radius);
    vec2 lo = vec2(1.0);
    vec2 hi = vec2(-1.0);
    for (int i = 0; i < 8; i++) {
        vec3 corner = vec3((i & 1) == 0 ? low.x : high.x,
                           (i & 2) == 0 ? low.y : high.y,
                           (i & 4) == 0 ? low.z : high.z);
        corner.z = min(corner.z, -0.01);
        vec4 projected = ProjMat * vec4(corner, 1.0);
        vec2 ndc = clamp(projected.xy / projected.w, vec2(-1.0), vec2(1.0));
        lo = min(lo, ndc);
        hi = max(hi, ndc);
    }
    vec2 point = mix(lo, hi, Position * 0.5 + 0.5);
    if (low.z >= 0.0) point = vec2(2.0);
    gl_Position = vec4(point, 0.0, 1.0);
    vec4 viewRay = inverse(ProjMat) * vec4(point, -1.0, 1.0);
    mat4 inverseView = inverse(ModelViewMat);
    eyeRay = mat3(inverseView) * (viewRay.xyz / -viewRay.z);
    jetOrigin = vec4(InstOrigin.xyz - inverseView[3].xyz, InstOrigin.w);
    jetAxis = InstAxis;
    jetColor = InstColor;
    jetDynamics = InstDynamics;
}
