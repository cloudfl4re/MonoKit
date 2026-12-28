#version 330 core

uniform sampler2D Sampler0;
uniform mat4 ProjMat;
uniform vec4 DepthViewport;

in vec3 eyeRay;
flat in vec4 jetOrigin;
flat in vec4 jetAxis;
flat in vec4 jetColor;
flat in vec4 jetDynamics;
out vec4 fragColor;

void main() {
    vec2 uv = (gl_FragCoord.xy - DepthViewport.xy) * DepthViewport.zw;
    float depth = texture(Sampler0, uv).r;
    float ndc = depth * 2.0 - 1.0;
    float z = (ProjMat[3][2] - ndc * ProjMat[3][3]) / (ProjMat[2][2] - ndc * ProjMat[2][3]);
    vec3 point = eyeRay * z;
    vec3 n = cross(dFdx(point), dFdy(point));
    vec3 normal = n * inversesqrt(max(dot(n,n), 1e-16));
    if (dot(normal, eyeRay) > 0.0) normal = -normal;
    if (depth >= 0.999999 || z <= 0.0) discard;
    vec3 p = point - jetOrigin.xyz;
    float radius = -jetAxis.w;
    float height = jetOrigin.w * jetDynamics.x;
    float axial = clamp(dot(p, jetAxis.xyz), min(height * 0.42, radius * 0.30), height);
    vec3 toward = jetAxis.xyz * axial - p;
    float distanceSq = dot(toward, toward);
    if (distanceSq > radius * radius) discard;
    float facing = dot(normal, toward) * inversesqrt(max(0.00001, distanceSq));
    float d = sqrt(distanceSq) / radius;
    float diffuse = smoothstep(-0.04, 0.16, facing) * (0.32 + 0.68 * max(0.0, facing));
    float fade = (1.0 - smoothstep(0.0, 1.0, d)) / (1.0 + 3.5 * d * d);
    float strength = diffuse * fade * jetColor.a * (0.79 - 0.25 * axial / jetOrigin.w);
    vec3 tint = mix(jetColor.rgb, vec3(1.0, 0.90, 0.73), 0.11);
    fragColor = vec4(clamp(tint * strength, 0.0, 0.94), 0.0);
}
