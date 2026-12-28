#version 330 core

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;
uniform mat4 ProjMat;
uniform vec4 ColorModulator;
uniform vec4 DepthViewport;
uniform float TimeSec;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

in vec2 texCoord0;
in vec4 vertexColor;
in vec4 particleMeta;
in vec3 viewPos;
in float vertexDistance;
in float softRange;

out vec4 fragColor;

void main() {
    vec2 uv = texCoord0;
    vec2 centered = uv - 0.5;
    float r = length(centered) * 2.0;
    if (r > 1.02) discard;

    vec2 seedOff = vec2(particleMeta.y * 5.37, particleMeta.y * 8.91);
    vec4 noise = texture(Sampler1, uv * 1.15 + seedOff + vec2(0.04, 0.06) * TimeSec);
    float edgeMask = 1.0 - smoothstep(0.55, 1.0, r);
    vec2 warpedUv = clamp(uv + (noise.gb * 2.0 - 1.0) * particleMeta.z * edgeMask, 0.0, 1.0);

    vec4 tex = texture(Sampler0, warpedUv);
    float cloud = mix(1.0, 0.62 + 0.58 * noise.r, particleMeta.w);
    float ageDissolve = smoothstep(0.55, 1.0, particleMeta.x);
    float wisp = mix(1.0, smoothstep(0.10, 0.85, noise.r * 0.72 + tex.a * 0.52), ageDissolve * 0.42);
    float alpha = tex.a * vertexColor.a * ColorModulator.a * cloud * wisp;
    if (DepthViewport.z <= 0.0 && softRange > 0.001) {
        alpha *= 0.78;
    }
    if (alpha <= 0.004) discard;

    if (DepthViewport.z > 0.0 && softRange > 0.001) {
        vec2 depthUv = clamp((gl_FragCoord.xy - DepthViewport.xy) * DepthViewport.zw, vec2(0.0), vec2(1.0));
        float sceneDepth = texture(Sampler2, depthUv).r;
        float zNdc = sceneDepth * 2.0 - 1.0;
        float denom = ProjMat[2][2] - zNdc * ProjMat[2][3];
        if (abs(denom) > 1e-6) {
            float sceneLinearDepth = -(zNdc * ProjMat[3][3] - ProjMat[3][2]) / denom;
            float fragLinearDepth = -viewPos.z;
            if (sceneLinearDepth > 0.0 && fragLinearDepth > 0.0) {
                float depthDiff = max(0.0, sceneLinearDepth - fragLinearDepth);
                alpha *= smoothstep(0.0, max(softRange, 0.08), depthDiff);
            }
        }
    }

    alpha *= smoothstep(0.32, 1.35, vertexDistance);
    if (alpha <= 0.004) discard;

    float shade = mix(0.86, 1.05, clamp(uv.y * 0.65 + tex.r * 0.35, 0.0, 1.0));
    float cloudShade = mix(1.0, 0.72 + 0.36 * noise.r, particleMeta.w * 1.6);
    vec3 col = vertexColor.rgb * ColorModulator.rgb * tex.rgb * (shade * cloudShade);
    col = col / (vec3(1.0) + max(col - vec3(0.85), vec3(0.0)) * 0.45);

    if (FogEnd > FogStart) {
        float fogFactor = smoothstep(FogStart, FogEnd, vertexDistance) * FogColor.a;
        col = mix(col, FogColor.rgb, fogFactor * 0.65);
        alpha *= 1.0 - fogFactor * 0.45;
    }

    fragColor = vec4(col, clamp(alpha, 0.0, 1.0));
}
