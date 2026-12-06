#version 150
uniform vec4 ColorModulator;
uniform vec2 LightScreen;
uniform float ScreenAspect;
uniform vec4 GlareColor;
uniform vec4 GlareParams;
in vec2 screenPos;
out vec4 fragColor;
void main() {
    float intensity = GlareColor.a;
    if (intensity <= 0.0005) discard;
    vec2 delta = screenPos - LightScreen;
    delta.x *= ScreenAspect;
    float r = length(delta);

    float scale = GlareParams.x;
    float streakStrength = GlareParams.y;
    float maxR = GlareParams.z;
    float roll = GlareParams.w;
    if (r >= maxR) discard;

    float edgeFade = 1.0 - smoothstep(maxR * 0.78, maxR, r);
    vec3 tint = GlareColor.rgb;
    vec3 hotWhite = mix(tint, vec3(1.0), 0.78);
    vec3 rayTint = mix(tint, vec3(1.0), 0.45);

    float coreRadius = 0.055 * scale;
    float core = exp(-(r * r) / (coreRadius * coreRadius));
    float innerHalo = exp(-r / (0.14 * scale));
    float outerHalo = exp(-r / (0.58 * scale));

    float c = cos(roll);
    float s = sin(roll);
    vec2 rot = vec2(delta.x * c - delta.y * s, delta.x * s + delta.y * c);
    vec2 dir = r > 0.0001 ? rot / r : vec2(1.0, 0.0);
    float c1 = dir.x;
    float s1 = dir.y;
    float c3 = c1 * (4.0 * c1 * c1 - 3.0);
    float s3 = s1 * (3.0 - 4.0 * s1 * s1);
    float c3sq = c3 * c3;
    float p4 = c3sq * c3sq;
    float p8 = p4 * p4;
    float ray6 = p8 * p8 * c3sq;

    float c6 = 2.0 * c3sq - 1.0;
    float s6 = 2.0 * s3 * c3;
    float m = c6 * 0.87758256 - s6 * 0.47942554;
    float m2 = m * m;
    float m4 = m2 * m2;
    float m8 = m4 * m4;
    float ray12 = m8 * m8 * m8 * m4 * 0.45;
    float starburst = (ray6 + ray12) * exp(-r / (0.42 * scale));

    float anamorphic = exp(-abs(delta.y) / (0.015 * scale)) * exp(-abs(delta.x) / (0.85 * scale)) * streakStrength;

    vec3 rgb = (hotWhite * (core * 1.45 + innerHalo * 0.55)
            + tint * (outerHalo * 0.42)
            + rayTint * (starburst * 0.52 + anamorphic)) * edgeFade;
    rgb *= intensity * ColorModulator.rgb * ColorModulator.a;
    float alpha = clamp(max(rgb.r, max(rgb.g, rgb.b)), 0.0, 1.0);
    if (alpha <= 0.0005) discard;
    fragColor = vec4(rgb, alpha);
}
