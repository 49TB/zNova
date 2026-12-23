#version 330

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};
layout(std140) uniform Projection {
    mat4 ProjMat;
};

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

out vec4 vColor;
out vec2 vLocal;
out vec2 vScreenUV;
out float vTime;
flat out ivec2 vRadiiPacked;
flat out ivec2 vSizePacked;
flat out vec3 vParams;

void main() {
    vec4 clip = ProjMat * ModelViewMat * vec4(Position, 1.0);
    gl_Position = clip;

    vColor = Color;
    // Local shape coordinates in GUI pixels (0..size).
    vLocal = UV0;
    // Position.z carries the animation clock; it is read before the projection can clip it.
    vTime = Position.z;
    // Normalised device coordinates across the framebuffer, used to look up the wallpaper.
    vScreenUV = (clip.xy / clip.w) * 0.5 + 0.5;

    vRadiiPacked = UV1;
    vSizePacked = UV2;
    vParams = Normal;
}
