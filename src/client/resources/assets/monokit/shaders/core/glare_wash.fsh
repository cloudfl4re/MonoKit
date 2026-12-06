#version 150
uniform vec4 ColorModulator;
uniform vec2 LightScreen;
uniform float ScreenAspect;
uniform vec4 WashColor;
in vec2 screenPos;
out vec4 fragColor;
void main() {
    vec2 delta = screenPos - LightScreen;
    delta.x *= ScreenAspect;
    float falloff = 0.10 + 0.26 * exp(-length(delta) * 0.95);
    vec3 rgb = WashColor.rgb * falloff * ColorModulator.rgb * ColorModulator.a;
    float alpha = clamp(max(rgb.r, max(rgb.g, rgb.b)), 0.0, 1.0);
    if (alpha <= 0.0005) discard;
    fragColor = vec4(rgb, alpha);
}
