package com.visionmusic.app.ui.nav.glass

/**
 * Exact AGSL chromatic-dispersion liquid glass rim shader from NuvioMobile / VISION.
 */
internal const val GlassBarShader = """
uniform shader backdrop;
uniform float2 resolution;
uniform float density;
uniform float outset;
uniform float glowStrength;
uniform float isLight;

half3 sampleLight(float2 position, float2 tangent) {
    float2 spread = tangent * density * 10.0;
    return backdrop.eval(position).rgb * 0.5
        + backdrop.eval(position - spread).rgb * 0.25
        + backdrop.eval(position + spread).rgb * 0.25;
}

half4 main(float2 position) {
    float2 halfSize = resolution * 0.5 - outset;
    float radius = halfSize.y;
    float2 local = position - resolution * 0.5;
    float2 capsule = float2(max(abs(local.x) - halfSize.x + radius, 0.0), local.y);
    float distanceToCenter = length(capsule);
    float distanceToEdge = distanceToCenter - radius;
    float coverage = 1.0 - smoothstep(-0.5, 0.5, distanceToEdge);
    if (coverage <= 0.0) return half4(0.0);

    float2 normal = float2(capsule.x * sign(local.x), capsule.y)
        / max(distanceToCenter, 0.001);
    float2 tangent = float2(-normal.y, normal.x);
    float depth = max(-distanceToEdge, 0.0) / density;

    half3 bg = backdrop.eval(position).rgb;
    half3 tintColor = mix(half3(28.0, 28.0, 30.0) / 255.0, half3(248.0, 248.0, 252.0) / 255.0, isLight);
    float tintStrength = mix(0.55, 0.44, isLight);
    half3 surface = mix(bg, tintColor, tintStrength);
    if (depth >= 16.0 || glowStrength <= 0.0) return half4(surface * coverage, coverage);

    float rim = exp(-0.0565 * depth - 0.0322 * depth * depth);
    float upperLight = 0.18 + 0.82 * pow(max(-normal.y, 0.0), 0.65);
    float bend = pow(rim, 0.18);

    half3 redLight = sampleLight(position - normal * density * 16.0 * bend, tangent);
    half3 greenLight = sampleLight(position - normal * density * 62.0 * bend, tangent);
    half3 blueLight = sampleLight(position - normal * density * 57.0 * bend, tangent);
    half3 refracted = half3(redLight.r, greenLight.g, blueLight.b);
    half luminance = dot(refracted, half3(0.2126, 0.7152, 0.0722));
    refracted = clamp(mix(half3(luminance), refracted, mix(1.25, 1.45, isLight)), 0.0, 1.0);

    // Dark mode: luminous additive glass sheen
    half3 darkSheen = half3(0.1735, 0.0529, 0.0184) + refracted * half3(0.0953, 0.3152, 0.3822);
    half3 darkColor = surface + darkSheen * rim * upperLight * glowStrength;

    // Light mode: true frosted crystal — tinted optical refraction + cool inner depth edge + specular lip
    float rimInner = exp(-0.18 * depth);
    half3 refractedTint = mix(surface, refracted, 0.58 * rim * glowStrength);
    half3 lightColor = refractedTint - half3(0.045, 0.048, 0.058) * rimInner * glowStrength;
    half3 color = mix(darkColor, lightColor, isLight);

    float highlight = exp(-pow((depth - 0.35) / 0.42, 2.0));
    float highlightLight = 0.12 + 0.88 * sqrt(max((1.0 - normal.y) * 0.5, 0.0));
    float topSpec = mix(0.25, 0.42, isLight);
    color += half3(topSpec) * highlight * highlightLight * glowStrength;

    // Crisp hairline optical rim stroke in light mode so glass edges stay razor-sharp against white
    float outerLip = exp(-pow(depth / 0.65, 2.0));
    color -= half3(0.085) * outerLip * isLight * (1.0 - 0.5 * highlightLight) * glowStrength;

    return half4(clamp(color, 0.0, 1.0) * coverage, coverage);
}
"""
