#version 150
#moj_import <monokit:fixture_emission.glsl>

uniform vec4 ColorModulator;
uniform vec4 SheetParams;

in vec4 vertexColor;
in vec2 beamCoord;
in float vertexDistance;
out vec4 fragColor;

void main() {
    bool hit = beamCoord.y < 0.0;
    float r = abs(beamCoord.y);
    float u = clamp(beamCoord.x / max(r, 0.0001), 0.0, 1.0);

    float rays = max(2.0, SheetParams.x);
    float fanAngleRad = max(0.01, SheetParams.y);
    float thickness = clamp(SheetParams.z, 0.01, 0.5);
    float maxLen = max(1.0, SheetParams.w);
    float v = clamp(r / maxLen, 0.0, 1.0);

    float fanWidth = max(r * fanAngleRad, 0.001);
    float pxArc = clamp(fwidth(u) * fanWidth, 0.0005, 0.5);
    float coreHalf = max(thickness * 0.42, pxArc * 0.85);
    float haloHalf = max(thickness * 1.85, pxArc * 2.60);

    float radialFade = smoothstep(0.02, 0.28, r);

    float rayPhase = u * (rays - 1.0);
    float rayArc = (abs(fract(rayPhase + 0.5) - 0.5) / max(rays - 1.0, 1.0)) * fanWidth;
    float rayCore = (1.0 - smoothstep(coreHalf * 0.30, coreHalf * 1.10, rayArc)) * radialFade;
    float rayRatio = max(rayArc / max(haloHalf, 0.001), 0.0001);
    float rayHalo = exp(-pow(rayRatio, 1.7)) * 0.34 * radialFade;

    float borderArc = min(u, 1.0 - u) * fanWidth;
    float edgeCore = (1.0 - smoothstep(coreHalf * 0.35, coreHalf * 1.25, borderArc)) * radialFade;
    float edgeRatio = max(borderArc / max(haloHalf * 1.10, 0.001), 0.0001);
    float edgeHalo = exp(-pow(edgeRatio, 1.7)) * 0.42 * radialFade;

    float filamentCore = max(rayCore, edgeCore * 1.12);
    float filamentHalo = max(rayHalo, edgeHalo);

    float veil = 0.16;
    float apex = exp(-r * 3.2) * 0.48;

    float axial = hit
            ? (0.45 + 0.55 * exp(-1.1 * v))
            : ((0.42 + 0.58 * exp(-1.2 * v)) * pow(max(1.0 - v, 0.0001), 1.15));
    float nearFade = smoothstep(0.08, 0.38, vertexDistance);

    vec3 baseRgb = vertexColor.rgb * ColorModulator.rgb;
    vec3 hotRgb = mix(baseRgb, vec3(1.0), 0.78);

    vec3 coreContrib = hotRgb * (filamentCore * 1.15 + apex * 0.85);
    vec3 pureContrib = baseRgb * (veil + filamentHalo + apex * 0.35);

    vec3 rgb = (coreContrib + pureContrib) * axial * nearFade * vertexColor.a * ColorModulator.a * 0.72 * FIXTURE_LIGHT_GAIN;
    float alpha = clamp(max(rgb.r, max(rgb.g, rgb.b)), 0.0, 1.0);
    if (alpha <= 0.0005) discard;
    fragColor = vec4(rgb, alpha);
}
