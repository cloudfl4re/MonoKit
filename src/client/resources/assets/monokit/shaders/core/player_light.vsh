#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 LightOrigin;

out vec4 vertexColor;
out vec2 texCoord0;
out vec3 worldFromLight;
out vec3 worldNormal;
out float vertexDistance;

void main() {
    vec4 vp = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * vp;
    vertexDistance = length(vp.xyz);
    vertexColor = Color;
    texCoord0 = UV0;
    worldFromLight = Position - LightOrigin;
    worldNormal = Normal;
}
