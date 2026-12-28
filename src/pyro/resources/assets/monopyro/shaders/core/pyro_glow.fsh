#version 330 core

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;

in vec2 texCoord0;
in vec4 vertexColor;
in vec4 particleMeta;
in vec3 viewPos;
in float vertexDistance;
in float softRange;

out vec4 fragColor;

void main() {
    float texA = texture(Sampler0, texCoord0).a;
    if (texA <= 0.003) discard;

    float nearFade = particleMeta.z > 0.5
        ? smoothstep(0.30, 1.50, vertexDistance)
        : smoothstep(0.15, 0.70, vertexDistance);
    if (nearFade <= 0.003) discard;

    float core = texA * texA;
    float boost = particleMeta.w;
    float alpha = vertexColor.a * ColorModulator.a * nearFade;
    float halo = (texA * 0.82 + core * boost) * alpha;
    vec3 col = vertexColor.rgb * ColorModulator.rgb * halo
        + vec3(1.0, 0.97, 0.90) * (core * texA * alpha * boost * 0.38);
    fragColor = vec4(col, clamp(halo, 0.0, 1.0));
}
