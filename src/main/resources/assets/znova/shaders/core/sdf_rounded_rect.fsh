#version 330

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

// The runtime GUI renderer batches arbitrary elements per pipeline, so the per-element
// uniforms documented by the material specification arrive as interpolated vertex data
// and are named exactly as specified below. Sampler0 is bound from the element's
// TextureSetup; the alias gives the backdrop sampler its documented uBackdrop name.
uniform sampler2D Sampler0;
#define uBackdrop Sampler0

in vec4 vColor;
in vec2 vLocal;
in vec2 vScreenUV;
in float vTime;
flat in ivec2 vRadiiPacked;
flat in ivec2 vSizePacked;
flat in vec3 vParams;

out vec4 fragColor;

const float TAU = 6.2831853;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

vec2 hash22(vec2 p) {
    float n = hash21(p);
    return vec2(n, hash21(p + n * 37.0 + 11.0));
}

// Exact signed distance to a rounded box with per-corner radii.
// radii = (top-left, top-right, bottom-right, bottom-left); p is relative to the centre.
float sdRoundedBox(vec2 p, vec2 halfSize, vec4 radii) {
    float radius = (p.x > 0.0)
            ? ((p.y > 0.0) ? radii.z : radii.y)
            : ((p.y > 0.0) ? radii.w : radii.x);
    radius = min(radius, min(halfSize.x, halfSize.y));
    vec2 q = abs(p) - halfSize + radius;
    return min(max(q.x, q.y), 0.0) + length(max(q, vec2(0.0))) - radius;
}

// Nine-tap frosted lookup of the wallpaper backdrop. uBlur widens the kernel, so the
// "Glass Blur / Refraction" setting visibly frosts more or less of the background.
vec3 sampleBackdrop(vec2 uv, float blur, float edge) {
    vec2 clamped = clamp(uv, vec2(0.001), vec2(0.999));
    float radius = mix(0.0012, 0.0075, clamp(blur, 0.0, 1.0)) * (0.35 + 0.65 * edge);
    vec3 sum = texture(uBackdrop, clamped).rgb * 0.24;
    sum += texture(uBackdrop, clamped + vec2(radius, 0.0)).rgb * 0.11;
    sum += texture(uBackdrop, clamped - vec2(radius, 0.0)).rgb * 0.11;
    sum += texture(uBackdrop, clamped + vec2(0.0, radius)).rgb * 0.11;
    sum += texture(uBackdrop, clamped - vec2(0.0, radius)).rgb * 0.11;
    sum += texture(uBackdrop, clamped + vec2(radius, radius) * 0.8).rgb * 0.08;
    sum += texture(uBackdrop, clamped + vec2(-radius, radius) * 0.8).rgb * 0.08;
    sum += texture(uBackdrop, clamped + vec2(radius, -radius) * 0.8).rgb * 0.08;
    sum += texture(uBackdrop, clamped + vec2(-radius, -radius) * 0.8).rgb * 0.08;
    return sum;
}

// Cosine rainbow palette used by the prismatic diamond dispersion.
vec3 spectrum(float phase) {
    return 0.5 + 0.5 * cos(TAU * (phase + vec3(0.0, 0.3333, 0.6667)));
}

// Sharp four-point star glint, local coordinates in 0..1.
float starGlint(vec2 p, vec2 center, float seed, float time) {
    vec2 d = p - center;
    float twinkle = 0.62 + 0.38 * sin(time * (1.7 + seed * 0.9) + seed * 5.0);
    float core = exp(-dot(d, d) * 900.0);
    float beams = exp(-abs(d.x) * 150.0 - abs(d.y) * 12.0)
            + exp(-abs(d.y) * 150.0 - abs(d.x) * 12.0);
    return (core * 1.15 + beams * 0.75) * twinkle;
}

void main() {
    // ---------------------------------------------------------------- per-element values
    vec2 uSize = vec2(vSizePacked) * 0.25;
    // Per-corner radii (top-left, top-right, bottom-right, bottom-left) in pixels.
    vec4 uRadii = vec4(
            float(vRadiiPacked.x & 0xFF),
            float((vRadiiPacked.x >> 8) & 0xFF),
            float(vRadiiPacked.y & 0xFF),
            float((vRadiiPacked.y >> 8) & 0xFF)) * 0.5;

    int materialPacked = int(floor(vParams.x * 127.0 + 0.5));
    int uMaterial = materialPacked & 3;
    float uIntensity = float((materialPacked >> 2) & 31) / 31.0 * 2.0;

    int flags = int(floor(vParams.y * 127.0 + 0.5));
    bool uHasBackdrop = (flags & 1) != 0;
    bool uSurface = (flags & 2) != 0;
    float uBlur = float((flags >> 2) & 15) / 15.0;

    float uBorderWidth = float(int(floor(vParams.z * 127.0 + 0.5))) * 0.5;
    float uTime = vTime;
    float uSoftness = 0.65;

    vec2 halfSize = max(uSize * 0.5, vec2(0.0));
    vec2 p = vLocal - halfSize;
    float dist = sdRoundedBox(p, halfSize, uRadii);

    // Outward surface gradient near the rounded bevel (central differences in pixels).
    float eps = 0.75;
    vec2 grad = vec2(
            sdRoundedBox(p + vec2(eps, 0.0), halfSize, uRadii)
                    - sdRoundedBox(p - vec2(eps, 0.0), halfSize, uRadii),
            sdRoundedBox(p + vec2(0.0, eps), halfSize, uRadii)
                    - sdRoundedBox(p - vec2(0.0, eps), halfSize, uRadii));
    grad = grad / max(length(grad), 0.0001);

    // Sub-pixel vector anti-aliasing at every GUI scale.
    float aa = max(uSoftness, fwidth(dist));
    float coverage = 1.0 - smoothstep(-aa * 0.5, aa * 0.5, dist);

    if (!uSurface) {
        // Classic tinted SDF shape: sliders, hairline strokes, swatches and accent pills.
        float thickness = uBorderWidth;
        float alpha;
        if (thickness > 0.0001) {
            float ring = abs(dist + thickness * 0.5) - thickness * 0.5;
            alpha = (1.0 - smoothstep(-aa * 0.5, aa * 0.5, ring)) * vColor.a;
        } else {
            alpha = coverage * vColor.a;
        }
        if (alpha <= 0.001) {
            discard;
        }
        fragColor = vec4(vColor.rgb, alpha) * ColorModulator;
        return;
    }

    // ------------------------------------------------------------------ material surface
    vec2 uv = clamp(vLocal / max(uSize, vec2(1.0)), vec2(0.0), vec2(1.0));
    float px = max(uSize.x, 1.0);
    float py = max(uSize.y, 1.0);
    // Fresnel edge falloff: 1 on the bevel, fading out over 14 GUI pixels into the face.
    float uEdge = pow(clamp(1.0 + dist / 14.0, 0.0, 1.0), 2.4);

    vec3 uBorderColor = (uMaterial == 1)
            ? vec3(1.0, 0.93, 0.72)
            : ((uMaterial == 2) ? vec3(0.92, 0.96, 1.0)
            : ((uMaterial == 3) ? vec3(0.96, 0.99, 1.0) : vec3(0.86, 0.96, 1.0)));

    // Directional top-left key light and bottom-right rim light.
    vec2 key2 = normalize(vec2(-0.65, -0.75));
    vec2 rim2 = normalize(vec2(0.70, 0.70));
    vec3 keyDir = normalize(vec3(key2, 0.62));
    vec3 rimDir = normalize(vec3(rim2, 0.42));
    vec3 viewDir = vec3(0.0, 0.0, 1.0);
    vec3 n = normalize(vec3(grad * (0.15 + 0.95 * uEdge), 1.0));
    vec3 keyHalf = normalize(keyDir + viewDir);
    vec3 rimHalf = normalize(rimDir + viewDir);
    float keySpec = pow(max(dot(n, keyHalf), 0.0), 56.0);
    float rimSpec = pow(max(dot(n, rimHalf), 0.0), 36.0);
    float keyDiff = max(dot(n, keyDir), 0.0);
    float rimDiff = max(dot(n, rimDir), 0.0);
    float rim = pow(1.0 - clamp(n.z, 0.0, 1.0), 2.0) * (0.35 + 0.65 * rimDiff);

    // Refracted backdrop: bend the lookup along the surface gradient (strongest in the
    // bevel) and add a slow liquid wave so the frosted background keeps moving gently.
    vec2 screenUV = vec2(vScreenUV.x, 1.0 - vScreenUV.y);
    vec2 wave = vec2(sin(uv.y * 4.2 + uTime * 0.55), cos(uv.x * 3.8 - uTime * 0.47)) * 0.0022;
    vec2 refr = grad * uEdge * 0.028 * (0.65 + 0.35 * clamp(uIntensity, 0.0, 2.0)) + wave;
    vec3 backdrop = vec3(0.05, 0.075, 0.12);
    if (uHasBackdrop) {
        backdrop = sampleBackdrop(screenUV + refr, uBlur, uEdge);
    }

    vec3 fill = clamp(vColor.rgb, vec3(0.0), vec3(1.0));
    float fillAlpha = clamp(vColor.a, 0.0, 1.0);
    vec3 color;
    float alpha;
    vec3 dispersion = vec3(0.0);

    if (uMaterial == 0) {
        // -------------------------------------------------------------- LIQUID GLASS
        // Chromatic rim dispersion: red and blue are refracted slightly differently.
        if (uHasBackdrop && uEdge > 0.02) {
            vec3 redSample = texture(uBackdrop,
                    clamp(screenUV + refr * 1.16, vec2(0.001), vec2(0.999))).rgb;
            vec3 blueSample = texture(uBackdrop,
                    clamp(screenUV + refr * 0.84, vec2(0.001), vec2(0.999))).rgb;
            dispersion = vec3(redSample.r - backdrop.r, 0.0,
                    blueSample.b - backdrop.b) * uEdge * 1.5;
        }
        vec3 frostTint = mix(vec3(0.055, 0.085, 0.13), fill, 0.24);
        float frost = clamp(0.42 + 0.34 * fillAlpha + 0.10 * uBlur, 0.0, 0.86);
        vec3 glass = mix(backdrop * 0.96, frostTint + backdrop * 0.22, frost);
        // Flowing internal caustics: two warped light curtains drifting through the glass.
        float phase = uTime * 0.55;
        float flowA = uv.x * 4.6 + uv.y * 2.1 + sin(uv.y * 5.0 - phase * 1.4) * 0.65 + phase;
        float causticA = pow(0.5 + 0.5 * sin(flowA * 1.9 + uv.x * 3.1 - phase * 0.8), 6.0);
        float flowB = uv.y * 5.4 - uv.x * 1.7 + sin(uv.x * 4.2 + phase * 1.1) * 0.6 - phase * 0.7;
        float causticB = pow(0.5 + 0.5 * sin(flowB * 2.2), 7.0);
        float caustic = (causticA + causticB * 0.7) * (0.35 + 0.65 * uEdge);
        glass += mix(vec3(0.55, 0.86, 1.0), fill, 0.35) * caustic * 0.24 * uIntensity;
        // Diagonal specular sheen band sweeping slowly across the panel.
        float sweep = fract(uTime * 0.09);
        float bandPos = uv.x * 0.85 + uv.y * 0.55;
        float sheen = exp(-pow((bandPos - (sweep * 1.9 - 0.35)) * 3.4, 2.0));
        glass += vec3(1.0) * sheen * 0.15 * uIntensity;
        // Crisp directional specular rim, cool fresnel and bottom-right rim light.
        glass += vec3(1.0) * keySpec * 0.95 * uIntensity;
        glass += vec3(0.72, 0.90, 1.0) * uEdge * (0.22 + 0.55 * keyDiff) * uIntensity;
        glass += vec3(0.62, 0.82, 1.0) * rim * 0.30 * uIntensity;
        glass += vec3(0.80, 0.92, 1.0) * rimSpec * 0.22 * uIntensity;
        glass += dispersion;
        color = glass;
        alpha = clamp(0.50 + 0.38 * fillAlpha, 0.0, 0.94);
    } else if (uMaterial == 1) {
        // --------------------------------------------------------------- LIQUID GOLD
        vec3 tint = mix(vec3(1.0), fill / max(max(fill.r, max(fill.g, fill.b)), 0.25), 0.22);
        float u = uv.x + (uv.y - 0.5) * 0.32;
        float t = uTime;
        // Anisotropic brushed bands stretched along the diagonal, warped by a slow wave.
        float warp = sin(uv.y * 4.6 + t * 0.42 + uv.x * 1.3) * 0.55;
        float bands = 0.5 + 0.5 * sin((u + warp * 0.08) * 10.5 - t * 0.75);
        float fine = 0.5 + 0.5 * sin((u + warp * 0.05) * 27.0 + t * 1.15 + uv.y * 2.0);
        float molten = 0.5 + 0.5 * sin(u * 4.4 - t * 0.5 + sin(uv.y * 3.1 + t * 0.3) * 1.1);
        float energy = clamp(molten * 0.72 + bands * 0.20 + fine * 0.08, 0.0, 1.0);
        vec3 deepGold = vec3(0.30, 0.16, 0.035) * tint;
        vec3 richGold = vec3(0.86, 0.58, 0.17) * tint;
        vec3 whiteGold = vec3(1.0, 0.93, 0.72);
        vec3 gold = mix(deepGold, richGold, smoothstep(0.12, 0.72, energy));
        gold = mix(gold, whiteGold, smoothstep(0.74, 1.0, energy) * 0.82);
        // Warm bronze ambient occlusion toward the lower-right and under the bevel.
        float ao = smoothstep(0.05, 1.0, uv.y * 0.6 + uv.x * 0.4) * (1.0 - uEdge * 0.45);
        gold *= mix(1.08, 0.66, ao);
        // Animated specular wave and a travelling glint.
        gold += whiteGold * keySpec * 1.35 * uIntensity;
        gold += vec3(1.0, 0.85, 0.55) * rimSpec * 0.55 * uIntensity;
        float glintPhase = fract(t * 0.11);
        float glint = exp(-pow((uv.x * 0.8 + uv.y * 0.9 - (glintPhase * 1.9 - 0.3)) * 7.0, 2.0));
        gold += vec3(1.0, 0.97, 0.86) * glint * 0.42 * uIntensity;
        // Bright white-gold rims, key side strongest.
        gold += vec3(1.0, 0.95, 0.80) * uEdge * (0.28 + 0.72 * keyDiff) * 0.72 * uIntensity;
        gold += vec3(1.0, 0.88, 0.62) * rim * 0.38 * uIntensity;
        if (uHasBackdrop) {
            gold += (backdrop - vec3(0.06, 0.06, 0.08)) * 0.20;
        }
        color = gold;
        alpha = clamp(max(fillAlpha, 0.88), 0.0, 1.0);
    } else if (uMaterial == 2) {
        // ------------------------------------------------------------- LIQUID SILVER
        vec3 tint = mix(vec3(1.0), fill / max(max(fill.r, max(fill.g, fill.b)), 0.25), 0.16);
        float t = uTime;
        float warp = sin(uv.y * 4.1 + t * 0.5 + sin(uv.x * 2.6 - t * 0.35) * 0.9);
        float chrome = 0.5 + 0.5 * sin((uv.x * 1.05 + uv.y * 1.55) * 5.2 + warp * 1.15 + t * 0.25);
        float ripple = 0.5 + 0.5 * sin(uv.x * 7.5 - uv.y * 2.2
                + sin(uv.y * 5.0 + t * 0.6) * 1.4 - t * 0.85);
        vec3 darkSteel = vec3(0.055, 0.075, 0.105);
        vec3 silver = vec3(0.72, 0.78, 0.86) * tint;
        vec3 white = vec3(1.0);
        vec3 metal = mix(darkSteel, silver, smoothstep(0.08, 0.62, chrome));
        metal = mix(metal, white, smoothstep(0.70, 1.0, chrome) * 0.86);
        // Mercury wave distortion.
        metal += vec3(0.80, 0.90, 1.0) * smoothstep(0.66, 1.0, ripple) * 0.30;
        // Studio contrast: bright top-left, dark lower-right occlusion.
        float studio = smoothstep(0.15, 1.0, uv.y * 0.55 + uv.x * 0.45) * (1.0 - uEdge * 0.4);
        metal *= mix(1.12, 0.62, studio);
        // Cool-white studio rim highlights.
        metal += white * keySpec * 1.5 * uIntensity;
        metal += vec3(0.88, 0.95, 1.0) * rimSpec * 0.60 * uIntensity;
        metal += vec3(0.90, 0.96, 1.0) * uEdge * (0.24 + 0.68 * keyDiff) * 0.66 * uIntensity;
        metal += vec3(0.78, 0.88, 1.0) * rim * 0.42 * uIntensity;
        if (uHasBackdrop) {
            metal += (backdrop - vec3(0.06, 0.06, 0.08)) * 0.16;
        }
        color = metal;
        alpha = clamp(max(fillAlpha, 0.88), 0.0, 1.0);
    } else {
        // ------------------------------------------------------------------ DIAMOND
        float t = uTime;
        // Faceted crystalline structure: two scales of triangular cells, each with its own tilt.
        vec2 facetUV = vec2(uv.x * px / max(py, 1.0), uv.y - 0.5) * 3.4;
        vec2 cell = floor(facetUV);
        vec2 f = fract(facetUV);
        float tri = step(f.x + f.y, 1.0);
        vec2 scaledUV = facetUV * 2.1 + vec2(3.7, 1.9);
        vec2 cellB = floor(scaledUV);
        float triB = step(fract(scaledUV.x) + fract(scaledUV.y), 1.0);
        float facetLight = mix(hash21(cell), hash21(cell + 13.1), tri);
        float facetFine = mix(hash21(cellB), hash21(cellB + 7.3), triB);
        vec2 facetTilt = (vec2(tri, 1.0 - tri) - 0.5) * (hash22(cell) - 0.5) * 2.4;
        vec2 facetRefr = grad * uEdge * 0.03 + facetTilt * 0.012;
        vec3 refracted = backdrop;
        if (uHasBackdrop) {
            refracted = sampleBackdrop(screenUV + facetRefr, uBlur * 0.55, 0.5);
        }
        vec3 icy = mix(vec3(0.62, 0.84, 1.0), vec3(0.97, 0.99, 1.0),
                facetLight * 0.8 + facetFine * 0.2);
        icy = mix(icy, fill, 0.22);
        float crystal = 0.55 + 0.25 * facetLight + 0.12 * facetFine;
        vec3 diamond = mix(refracted * 1.04, icy, clamp(crystal, 0.0, 1.0));
        // Prismatic spectral dispersion along the facets and bevels.
        float phase = uv.x * 0.55 + uv.y * 0.35 + facetLight * 0.45 + facetTilt.x * 0.25 + t * 0.04;
        vec3 prism = spectrum(phase);
        diamond += prism * (0.10 + 0.35 * facetFine) * (0.35 + 0.65 * uEdge) * uIntensity;
        if (uHasBackdrop && uEdge > 0.02) {
            vec3 redSample = texture(uBackdrop,
                    clamp(screenUV + facetRefr * 1.3, vec2(0.001), vec2(0.999))).rgb;
            vec3 blueSample = texture(uBackdrop,
                    clamp(screenUV + facetRefr * 0.7, vec2(0.001), vec2(0.999))).rgb;
            diamond += vec3(redSample.r - refracted.r, 0.0,
                    blueSample.b - refracted.b) * uEdge * 1.4;
        }
        // Sharp star glints, laid out in local 0..1 coordinates so they follow the shape.
        vec2 lp = vLocal / max(uSize, vec2(1.0));
        float glints = starGlint(lp, vec2(0.26, 0.30), 0.7, t)
                + starGlint(lp, vec2(0.74, 0.24), 2.3, t)
                + starGlint(lp, vec2(0.62, 0.74), 4.1, t)
                + starGlint(lp, vec2(0.18, 0.78), 5.6, t);
        diamond += vec3(1.0, 0.99, 1.0) * glints * 0.85 * uIntensity;
        // Sharp specular, spectral bevel light and cool rim.
        diamond += vec3(1.0) * keySpec * 1.25 * uIntensity;
        diamond += spectrum(phase + 0.33) * uEdge * 0.55 * uIntensity;
        diamond += vec3(0.82, 0.94, 1.0) * uEdge * 0.25 * uIntensity;
        diamond += vec3(0.86, 0.95, 1.0) * rimSpec * 0.35 * uIntensity;
        color = diamond;
        alpha = clamp(0.66 + 0.28 * fillAlpha, 0.0, 0.96);
    }

    // ------------------------------------------------------ metallic / prismatic stroke
    float stroke = 0.0;
    float thickness = uBorderWidth;
    if (thickness > 0.001) {
        float ring = abs(dist + thickness * 0.5) - thickness * 0.5;
        stroke = 1.0 - smoothstep(-aa * 0.5, aa * 0.5, ring);
    }
    vec3 border = uBorderColor;
    if (uMaterial == 0) {
        border = mix(vec3(0.80, 0.95, 1.0), uBorderColor, 0.5) * (0.82 + 0.45 * keyDiff);
        border += dispersion * 2.2;
    } else if (uMaterial == 1) {
        border = mix(vec3(1.0, 0.86, 0.55), uBorderColor, 0.62) * (0.86 + 0.30 * keyDiff);
        border += vec3(1.0, 0.97, 0.86) * keySpec * 0.6;
    } else if (uMaterial == 2) {
        border = mix(vec3(0.80, 0.88, 0.98), uBorderColor, 0.55) * (0.88 + 0.26 * keyDiff);
        border += vec3(1.0) * keySpec * 0.7;
    } else {
        border = mix(uBorderColor, spectrum(uv.x * 0.6 + uv.y * 0.4 + uTime * 0.05), 0.55) * 1.05;
        border += vec3(1.0) * keySpec * 0.5;
    }
    color = mix(color, border, stroke * 0.94);
    // Soft inner glow hugging the stroke for a polished, lit edge.
    float innerGlow = uEdge * (1.0 - stroke);
    color += border * innerGlow * 0.16 * uIntensity;
    alpha = mix(alpha, 0.96, stroke);

    color = clamp(color, vec3(0.0), vec3(1.35));
    float outAlpha = coverage * alpha;
    if (outAlpha <= 0.001) {
        discard;
    }
    fragColor = vec4(color, outAlpha) * ColorModulator;
}
