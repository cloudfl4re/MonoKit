#version 330 core

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;

in vec2 texCoord0;
in vec4 vertexColor;
in float vertexDistance;

out vec4 fragColor;

void main() {
    float texA = texture(Sampler0, texCoord0).a;
    if (texA <= 0.004) discard;

    float nearFade = smoothstep(0.20, 0.90, vertexDistance);
    float alpha = texA * vertexColor.a * ColorModulator.a * nearFade;
    if (alpha <= 0.003) discard;

    float crossCenter = clamp(1.0 - abs(texCoord0.y * 2.0 - 1.0), 0.0, 1.0);
    float hotLine = crossCenter * crossCenter * crossCenter;
    vec3 col = vertexColor.rgb * ColorModulator.rgb * (alpha * 0.95)
        + vec3(1.0, 0.96, 0.88) * (hotLine * alpha * 0.32);
    fragColor = vec4(col, clamp(alpha, 0.0, 1.0));
}
