#version 330 core

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;
uniform mat4 ProjMat;
uniform vec4 ColorModulator;
uniform vec4 DepthViewport;
uniform float TimeSec;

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
    if (r > 1.0) discard;

    vec2 seedOff = vec2(particleMeta.y * 7.13, particleMeta.y * 3.71);
    vec4 n1 = texture(Sampler1, uv * 1.35 + seedOff - vec2(0.0, TimeSec * 0.60));
    float edgeMask = 1.0 - smoothstep(0.45, 1.0, r);
    vec2 warpedUv = clamp(uv + (n1.gb * 2.0 - 1.0) * particleMeta.z * edgeMask, 0.0, 1.0);

    float flameTex = texture(Sampler0, warpedUv).a;
    vec2 wc = warpedUv - 0.5;
    float radialGlow = exp(-12.5 * dot(wc, wc));
    float shape = mix(radialGlow, flameTex, 0.52);

    float dissolveNoise = texture(Sampler1, uv * 1.10 + seedOff * 1.37 - vec2(0.0, TimeSec * 0.40)).r;
    float progress = clamp(1.0 - vertexColor.a, 0.0, 1.0);
    float soft = max(particleMeta.w, 0.08);
    float dissolve = smoothstep(progress - soft, progress + soft, dissolveNoise * 0.74 + shape * 0.24);
    float fadeTail = smoothstep(0.0, 0.14, vertexColor.a);

    float mask = shape * dissolve * fadeTail;
    if (mask <= 0.004) discard;

    if (DepthViewport.z > 0.0) {
        vec2 depthUv = clamp((gl_FragCoord.xy - DepthViewport.xy) * DepthViewport.zw, vec2(0.0), vec2(1.0));
        float sceneDepth = texture(Sampler2, depthUv).r;
        float zNdc = sceneDepth * 2.0 - 1.0;
        float denom = ProjMat[2][2] - zNdc * ProjMat[2][3];
        if (abs(denom) > 1e-6) {
            float sceneLinearDepth = -(zNdc * ProjMat[3][3] - ProjMat[3][2]) / denom;
            float fragLinearDepth = -viewPos.z;
            if (sceneLinearDepth > 0.0 && fragLinearDepth > 0.0) {
                float depthDiff = max(0.0, sceneLinearDepth - fragLinearDepth);
                mask *= smoothstep(0.0, max(softRange, 0.08), depthDiff);
            }
        }
    }

    mask *= smoothstep(0.22, 1.05, vertexDistance);
    if (mask <= 0.004) discard;

    vec3 base = vertexColor.rgb * ColorModulator.rgb;
    float hotCore = smoothstep(0.42, 0.92, mask);
    vec3 col = mix(base, mix(base, vec3(1.0, 0.94, 0.72), 0.36), hotCore);
    float emission = mask * 0.68 * ColorModulator.a;
    fragColor = vec4(col * emission, clamp(emission, 0.0, 1.0));
}
