#version 150
#moj_import <fog.glsl>
#moj_import <monokit:fixture_emission.glsl>

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform vec3 LightPos;
uniform vec3 LightForward;
uniform vec4 LightColor;
uniform float FogStart;
uniform float FogEnd;

in vec4 vertexColor;
in vec2 texCoord;
in vec3 localPos;
in float vertexDistance;
out vec4 fragColor;

void main() {
    vec3 delta = localPos - LightPos;
    float distSq = dot(delta, delta);
    if (distSq > 18.0625) discard;
    float dist = sqrt(max(distSq, 1e-6));
    vec3 dir = delta / dist;
    float fwd = dot(dir, LightForward);
    float hemi = smoothstep(-0.14, 0.40, fwd);
    if (hemi <= 0.001) discard;

    float atten = (1.0 / (1.0 + 0.65 * distSq)) * (1.0 - smoothstep(2.4, 4.25, dist));
    float wash = hemi * atten * 0.34;
    if (wash <= 0.001) discard;

    vec4 surface = texture(Sampler0, texCoord);
    if (surface.a < 0.1) discard;

    vec4 color = surface * vertexColor * ColorModulator;
    color.rgb *= LightColor.rgb;
    color.a = LightColor.a * wash * linear_fog_fade(vertexDistance, FogStart, FogEnd);
    fragColor = fixtureEmission(color);
}
