#version 150
#moj_import <fog.glsl>
#moj_import <monokit:fixture_emission.glsl>
uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform vec3 LightRight;
uniform vec3 LightUp;
uniform vec3 LightDirection;
uniform vec4 LightCone;
uniform vec4 LightHitCenter;
uniform float LightLength;
uniform vec4 LightColor;
uniform float FogStart;
uniform float FogEnd;
in vec4 vertexColor;
in vec2 texCoord;
in vec3 worldFromLight;
in vec3 worldFromHit;
in float vertexDistance;
out vec4 fragColor;
void main() {
    float axial = dot(worldFromLight, LightDirection);
    float zNorm = axial / LightLength;
    if (zNorm < 0.0 || zNorm > 1.0) discard;

    float distFromHit = length(worldFromHit);
    float envOuter = LightHitCenter.w;
    if (distFromHit >= envOuter) discard;
    float envFade = 1.0 - smoothstep(LightCone.w, envOuter, distFromHit);

    float localRadius = clamp(LightCone.x + max(axial, 0.0) * LightCone.y, 0.025, LightCone.z);
    vec2 radialCoord = vec2(dot(worldFromLight, LightRight), dot(worldFromLight, LightUp)) / localRadius;
    float radius = length(radialCoord);
    if (radius >= 1.38) discard;

    float radialFade = exp(-1.55 * radius * radius) * (1.0 - smoothstep(0.92, 1.38, radius));
    float rangeFade = 1.0 - smoothstep(0.75, 1.0, zNorm);
    float coverage = radialFade * rangeFade * envFade;
    if (coverage <= 0.0005) discard;

    vec4 surface = texture(Sampler0, texCoord);
    if (surface.a < 0.1) discard;
    vec4 color = surface * vertexColor * ColorModulator * LightColor;
    color.a *= coverage * linear_fog_fade(vertexDistance, FogStart, FogEnd);
    if (color.a <= 0.0005) discard;
    fragColor = fixtureEmission(color);
}
