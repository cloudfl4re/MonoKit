#version 150
in vec3 Position;
in vec4 Color;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 LightOrigin;
uniform vec4 LightHitCenter;
out vec4 vertexColor;
out vec2 texCoord;
out vec3 worldFromLight;
out vec3 worldFromHit;
out float vertexDistance;
void main() {
    vec4 position = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * position;
    vertexDistance = length(position.xyz);
    vertexColor = Color;
    texCoord = UV0;
    worldFromLight = Position - LightOrigin;
    worldFromHit = Position - LightHitCenter.xyz;
}
