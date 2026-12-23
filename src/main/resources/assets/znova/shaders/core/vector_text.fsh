#version 330

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

uniform sampler2D Sampler0;

in vec2 vUv;
in vec4 vColor;

out vec4 fragColor;

void main() {
    // The atlas stores glyph coverage in the alpha channel and white in RGB, so the vertex
    // colour supplies the complete text colour and the linear sampler softens every curve.
    float coverage = texture(Sampler0, vUv).a;
    if (coverage <= 0.004) {
        discard;
    }
    float alpha = vColor.a * coverage;
    fragColor = vec4(vColor.rgb, alpha) * ColorModulator;
}
