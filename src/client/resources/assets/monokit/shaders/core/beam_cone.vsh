#version 150
in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec3 Normal;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
out vec4 vertexColor;
out vec2 beamCoord;
out float vertexDistance;
out vec3 viewPos;
out vec3 viewNormal;
out float softRange;
out float fallbackPlane;
void main() {
    vec4 vp = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * vp;
    viewPos = vp.xyz;
    viewNormal = mat3(ModelViewMat) * Normal;
    vertexDistance = length(vp.xyz);
    vertexColor = Color;
    beamCoord = UV0;
    softRange = max(float(UV2.x) * 0.001, 0.05);
    fallbackPlane = float(UV2.y) * 0.001;
}
