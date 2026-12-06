#version 150
#moj_import <light.glsl>
#moj_import <fog.glsl>
in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;
uniform sampler2D Sampler2;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 WorldMat;
uniform int FogShape;
uniform vec3 Light0_Direction;
uniform vec3 Light1_Direction;
uniform vec2 LightUV;
out float vertexDistance;
out vec4 vertexColor;
out vec4 lightMapColor;
out vec2 texCoord0;
void main() {
    vec3 worldPos = (WorldMat * vec4(Position, 1.0)).xyz;
    gl_Position = ProjMat * ModelViewMat * vec4(worldPos, 1.0);
    vertexDistance = fog_distance(worldPos, FogShape);
    vec3 worldNormal = normalize(mat3(WorldMat) * Normal);
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, worldNormal, Color);
    lightMapColor = texelFetch(Sampler2, clamp(ivec2(LightUV), ivec2(0), ivec2(15)), 0);
    texCoord0 = UV0;
}
