#version 150
#moj_import <fog.glsl>
#moj_import <monokit:fixture_emission.glsl>

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform vec3 LightDirection;
uniform vec3 LightRight;
uniform vec3 LightUp;
uniform vec4 LightCone;
uniform float LightLength;
uniform vec4 LightColor;
uniform float FogStart;
uniform float FogEnd;

in vec4 vertexColor;
in vec2 texCoord0;
in vec3 worldFromLight;
in vec3 worldNormal;
in float vertexDistance;

out vec4 fragColor;

void main() {
    float coverage;
    if (LightCone.w < 0.5) {
        float axial = dot(worldFromLight, LightDirection);
        float zNorm = axial / LightLength;
        if (zNorm < 0.0 || zNorm > 1.0) discard;
        float localRadius = clamp(LightCone.x + max(axial, 0.0) * LightCone.y, 0.025, LightCone.z);
        vec2 radialCoord = vec2(dot(worldFromLight, LightRight), dot(worldFromLight, LightUp)) / localRadius;
        float r = length(radialCoord);
        if (r >= 1.38) discard;
        coverage = exp(-1.55 * r * r) * (1.0 - smoothstep(0.92, 1.38, r))
                * (1.0 - smoothstep(0.75, 1.0, zNorm));
    } else {
        float distSq = dot(worldFromLight, worldFromLight);
        if (distSq > 30.25) discard;
        float dist = sqrt(max(distSq, 1e-6));
        float fwd = dot(worldFromLight / dist, LightDirection);
        float hemi = smoothstep(-0.14, 0.40, fwd);
        if (hemi <= 0.001) discard;
        float atten = (1.0 / (1.0 + 0.50 * distSq)) * (1.0 - smoothstep(3.0, 5.5, dist));
        coverage = hemi * atten * 0.42;
    }
    if (coverage <= 0.0005) discard;

    vec4 surface = texture(Sampler0, texCoord0);
    if (surface.a < 0.1) discard;

    float nLen = length(worldNormal);
    float dLen = length(worldFromLight);
    vec3 N = nLen > 1e-4 ? (worldNormal / nLen) : vec3(0.0, 1.0, 0.0);
    vec3 toLight = dLen > 1e-4 ? (-worldFromLight / dLen) : -LightDirection;
    float ndl = dot(N, toLight);
    float shade = 0.16 + 0.84 * pow(clamp(ndl * 0.5 + 0.5, 0.0, 1.0), 1.35);

    vec4 color = surface * vertexColor * ColorModulator * LightColor;
    color.rgb *= shade;
    color.a *= coverage * linear_fog_fade(vertexDistance, FogStart, FogEnd);
    if (color.a <= 0.0005) discard;
    fragColor = fixtureEmission(color);
}
