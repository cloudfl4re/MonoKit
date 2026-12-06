#version 150
#moj_import <fog.glsl>

uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;

in float vertexDistance;
in vec4 vertexColor;
in vec2 panelCoord;

out vec4 fragColor;

void main() {
    float power = clamp(vertexColor.a * ColorModulator.a, 0.0, 1.0);
    vec3 baseColor = vertexColor.rgb * ColorModulator.rgb;

    vec2 p = clamp(panelCoord, vec2(-1.0), vec2(1.0));
    float edgeDist = max(abs(p.x), abs(p.y));
    float centerWeight = 1.0 - smoothstep(0.12, 1.0, length(p * vec2(0.84, 0.94)));
    float bezelSoft = 1.0 - 0.16 * smoothstep(0.72, 1.0, edgeDist);

    float hot = smoothstep(0.40, 1.0, power) * (0.18 + 0.36 * centerWeight);
    vec3 coreColor = mix(baseColor, vec3(1.0), hot);

    vec3 offTint = vec3(0.10, 0.105, 0.115);
    vec3 emitted = coreColor * power * 1.75 * bezelSoft;
    vec3 finalRgb = mix(offTint, emitted, smoothstep(0.0, 0.08, power));

    float fogFade = linear_fog_fade(vertexDistance, FogStart, FogEnd);
    fragColor = vec4(finalRgb * fogFade, fogFade);
}
