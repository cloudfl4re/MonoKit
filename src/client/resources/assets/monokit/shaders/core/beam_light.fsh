#version 150
#moj_import <monokit:fixture_emission.glsl>

const float BEAM_BASE_OPACITY = 0.26;

uniform sampler2D Sampler0;
uniform mat4 ProjMat;
uniform vec4 ColorModulator;
uniform vec4 DepthViewport;
in vec4 vertexColor;
in vec2 beamCoord;
in float vertexDistance;
in vec3 viewPos;
in vec3 viewNormal;
in float softRange;
in float fallbackPlane;
out vec4 fragColor;

void main() {
    float zNorm = clamp(beamCoord.x, 0.0, 1.0);
    float airDecay = 0.65 + 0.35 * exp(-1.4 * zNorm);
    float rangeFade = 1.0 - smoothstep(0.75, 1.0, zNorm);
    float contactFade;
    if (DepthViewport.z > 0.0) {
        vec2 depthUv = clamp((gl_FragCoord.xy - DepthViewport.xy) * DepthViewport.zw, vec2(0.0), vec2(1.0));
        float sceneDepth = texture(Sampler0, depthUv).r;
        float depthFade = 1.0;
        float zNdc = sceneDepth * 2.0 - 1.0;
        float denom = ProjMat[2][2] - zNdc * ProjMat[2][3];
        if (abs(denom) > 1e-6) {
            float sceneLinearDepth = -(zNdc * ProjMat[3][3] - ProjMat[3][2]) / denom;
            float fragLinearDepth = -viewPos.z;
            if (sceneLinearDepth > 0.0 && fragLinearDepth > 0.0) {
                float depthDiff = max(0.0, sceneLinearDepth - fragLinearDepth);
                depthFade = smoothstep(0.0, max(softRange, 0.05), depthDiff);
            }
        }
        float clipFade = smoothstep(0.0, 1.0, clamp(beamCoord.y, 0.0, 1.0));
        contactFade = depthFade * clipFade;
    } else {
        contactFade = smoothstep(0.0, 1.0, clamp(fallbackPlane, 0.0, 1.0));
    }
    float axial = airDecay * rangeFade * contactFade;

    float nLen = length(viewNormal);
    float vLen = length(viewPos);
    if (nLen <= 1e-4 || vLen <= 1e-4) discard;
    float ndotv = abs(dot(viewNormal / nLen, -viewPos / vLen));
    if (ndotv <= 1e-4) discard;
    float edge = pow(ndotv, 2.2);

    float nearFade = smoothstep(0.35, 1.35, vertexDistance);
    vec4 color = vertexColor * ColorModulator;
    color.a *= BEAM_BASE_OPACITY * axial * edge * nearFade;
    if (color.a <= 0.0005) discard;
    fragColor = fixtureEmission(color);
}
