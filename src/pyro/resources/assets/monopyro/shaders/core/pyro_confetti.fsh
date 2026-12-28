#version 330 core

uniform vec4 ColorModulator;
uniform float AmbientLight;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

in vec2 stripCoord;
in vec3 worldNormal;
in vec3 worldViewDir;
flat in vec4 vertexColor;
flat in float twistSigned;

out vec4 fragColor;

void main() {
    vec2 aa = clamp(fwidth(stripCoord) * 0.65, vec2(0.001), vec2(0.86));
    vec2 edge = smoothstep(vec2(0.0), aa, 1.0 - abs(stripCoord));
    float distanceToEye = length(worldViewDir);
    float alpha = vertexColor.a * ColorModulator.a * edge.x * edge.y * smoothstep(0.18, 0.85, distanceToEye);
    if (alpha <= 0.004) discard;

    vec3 N = normalize(gl_FrontFacing ? worldNormal : -worldNormal);
    vec3 V = worldViewDir / distanceToEye;
    vec3 key = normalize(vec3(0.52, 0.83, 0.36));
    vec3 fill = normalize(vec3(-0.69, 0.31, -0.72));
    float diffuse = 0.32 * max(dot(N, key), 0.0) + 0.20 * max(dot(N, fill), 0.0);
    vec3 color = vertexColor.rgb;
    if (twistSigned >= 0.0) {
        vec3 reflected = reflect(-V, N);
        float glint = pow(max(dot(reflected, key), 0.0), 42.0);
        float sparkle = pow(max(dot(reflected, fill), 0.0), 24.0);
        float rim = pow(1.0 - clamp(dot(N, V), 0.0, 1.0), 3.0);
        if (gl_FrontFacing) {
            color *= (0.78 + diffuse) * AmbientLight;
        } else {
            color = vec3(0.85, 0.91, 0.99) * (0.65 + diffuse + 0.22 * reflected.y) * AmbientLight;
        }
        color += vec3(1.0, 0.94, 0.81) * (1.45 * glint) + vec3(0.75, 0.9, 1.0) * sparkle + 0.24 * rim;
    } else {
        if (!gl_FrontFacing) color = mix(color, vec3(1.0, 0.95, 0.87), 0.16);
        color *= (0.81 + diffuse * 0.68) * AmbientLight;
    }
    color *= ColorModulator.rgb;
    if (FogEnd > FogStart) {
        float fog = smoothstep(FogStart, FogEnd, distanceToEye) * FogColor.a;
        color = mix(color, FogColor.rgb, fog);
    }
    fragColor = vec4(color, clamp(alpha, 0.0, 1.0));
}
