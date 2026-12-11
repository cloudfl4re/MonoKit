#version 150
in vec3 Position;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 BeamShape;
uniform vec4 BeamClipPlane;
uniform vec4 BeamFalloff;
uniform vec4 BeamColor;
out vec4 vertexColor;
out vec2 beamCoord;
out float vertexDistance;
out vec3 viewPos;
out vec3 viewNormal;
out float softRange;
out float fallbackPlane;
void main() {
    float t = Position.z;
    float aperture = BeamShape.x;
    float radius = mix(aperture, BeamShape.y, t);
    vec4 localPosition = vec4(Position.xy * radius, t * BeamShape.z, 1.0);
    vec4 vp = ModelViewMat * localPosition;
    gl_Position = ProjMat * vp;
    viewPos = vp.xyz;
    viewNormal = mat3(ModelViewMat) * vec3(Position.xy, -BeamFalloff.x);
    vertexDistance = length(vp.xyz);

    float spread = max(1.0, radius / max(aperture, 0.15));
    float alpha = clamp(BeamColor.a / (1.0 + 0.44 * (spread - 1.0)), 0.0, 1.0);
    vertexColor = vec4(BeamColor.rgb, floor(alpha * 255.0 + 0.5) / 255.0);

    float clipDistance = dot(BeamClipPlane, localPosition);
    beamCoord = vec2(t * BeamShape.w, clipDistance * BeamFalloff.y + BeamFalloff.z);
    softRange = floor(clamp(radius * 0.72, 0.20, 1.35) * 1000.0 + 0.5) * 0.001;
    fallbackPlane = floor(clamp(clipDistance * BeamFalloff.w, -30.0, 30.0) * 1000.0 + 0.5) * 0.001;
}
