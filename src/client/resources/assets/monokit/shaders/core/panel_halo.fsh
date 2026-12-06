#version 150
#moj_import <fog.glsl>

uniform vec4 ColorModulator;
uniform vec2 HalfSize;
uniform float HaloPad;
uniform float FogStart;
uniform float FogEnd;

in vec4 vertexColor;
in vec2 localCoord;
in float vertexDistance;

out vec4 fragColor;

void main() {
    vec2 q = abs(localCoord) - HalfSize;
    float d = length(max(q, vec2(0.0))) + min(max(q.x, q.y), 0.0);
    float outside = max(d, 0.0);
    if (outside >= HaloPad) discard;

    float inner = exp(-outside * 7.5);
    float outer = exp(-outside * 3.0) * 0.36;
    float edgeMask = 1.0 - smoothstep(HaloPad * 0.52, HaloPad, outside);
    float interiorSoft = mix(0.52, 1.0, smoothstep(-0.04, 0.02, d));
    float glow = (inner * 0.68 + outer) * edgeMask * interiorSoft;
    if (glow <= 0.001) discard;

    float power = vertexColor.a * ColorModulator.a;
    vec3 baseColor = vertexColor.rgb * ColorModulator.rgb;

    float rimHot = smoothstep(0.50, 1.0, power) * exp(-outside * 14.0) * 0.28;
    vec3 haloRgb = mix(baseColor, vec3(1.0), rimHot);

    float nearFade = smoothstep(0.10, 0.50, vertexDistance);
    float fogFade = linear_fog_fade(vertexDistance, FogStart, FogEnd);
    float intensity = power * glow * nearFade * fogFade * 0.72;
    if (intensity <= 0.0005) discard;

    fragColor = vec4(haloRgb * intensity, intensity);
}
