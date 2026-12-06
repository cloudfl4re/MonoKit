#version 150
#moj_import <monokit:fixture_emission.glsl>

uniform vec4 ColorModulator;
in vec4 vertexColor;
in vec2 beamCoord;
in float vertexDistance;
out vec4 fragColor;

void main() {
    bool hit = beamCoord.x >= 1.5;
    float t = clamp(hit ? beamCoord.x - 2.0 : beamCoord.x, 0.0, 1.0);
    float across = abs(beamCoord.y);

    float core = exp(-(across * across) * 34.0);
    float halo = exp(-across * 5.2) * 0.44 * (1.0 - smoothstep(0.72, 1.0, across));
    float axial = hit
            ? (0.62 + 0.38 * exp(-1.0 * t))
            : ((0.58 + 0.42 * exp(-1.1 * t)) * pow(max(1.0 - t, 0.0001), 1.15));
    float nearFade = smoothstep(0.08, 0.32, vertexDistance);

    vec3 baseRgb = vertexColor.rgb * ColorModulator.rgb;
    vec3 hotRgb = mix(baseRgb, vec3(1.0), 0.78);
    vec3 rgb = (hotRgb * core * 1.50 + baseRgb * halo) * axial * nearFade * vertexColor.a * ColorModulator.a * FIXTURE_LIGHT_GAIN;
    float alpha = clamp(max(rgb.r, max(rgb.g, rgb.b)), 0.0, 1.0);
    if (alpha <= 0.0005) discard;
    fragColor = vec4(rgb, alpha);
}
