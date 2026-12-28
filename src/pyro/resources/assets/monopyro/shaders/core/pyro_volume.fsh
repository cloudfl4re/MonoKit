#version 330 core

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform mat4 ProjMat;
uniform vec4 DepthViewport;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

in vec3 eyeRay;
flat in vec4 jetOrigin;
flat in vec4 jetAxis;
flat in vec4 jetColor;
flat in vec4 jetDynamics;
out vec4 fragColor;

vec2 noise3d(vec3 p) {
    vec3 cell = floor(p);
    vec3 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    vec2 uv = cell.xy + vec2(37.0, 17.0) * cell.z + f.xy;
    vec4 pair = textureLod(Sampler1, (uv + 0.5) / 128.0, 0.0);
    return mix(pair.rg, pair.ba, f.z);
}

void main() {
    vec2 uv = (gl_FragCoord.xy - DepthViewport.xy) * DepthViewport.zw;
    float ndc = texture(Sampler0, uv).r * 2.0 - 1.0;
    float z = (ProjMat[3][2] - ndc * ProjMat[3][3]) / (ProjMat[2][2] - ndc * ProjMat[2][3]);
    float limit = z * length(eyeRay);
    vec3 ray = normalize(eyeRay);
    vec3 origin = -jetOrigin.xyz;
    vec3 axis = jetAxis.xyz;
    float reach = jetOrigin.w;
    float width = jetAxis.w;
    float front = reach * jetDynamics.x;
    float tail = jetDynamics.y;
    float time = jetDynamics.z;
    float seed = jetDynamics.w;

    float axial = dot(ray, axis);
    float base = dot(origin, axis);
    vec3 perpendicular = ray - axis * axial;
    vec3 radial = origin - axis * base;
    float radius = width * (0.95 + tail * 0.41);
    float a = dot(perpendicular, perpendicular);
    float b = dot(perpendicular, radial);
    float c = dot(radial, radial) - radius * radius;
    float begin = 0.0;
    float end = limit;
    if (a > 1e-6) {
        float det = b * b - a * c;
        if (det <= 0.0) discard;
        float root = sqrt(det);
        begin = max(begin, (-b - root) / a);
        end = min(end, (-b + root) / a);
    } else if (c > 0.0) discard;
    float lower = max(0.0, tail * reach * 0.24 - 0.08 * width);
    float upper = front + width * (0.39 + tail * 0.48);
    if (abs(axial) > 1e-5) {
        float t0 = (lower - base) / axial;
        float t1 = (upper - base) / axial;
        begin = max(begin, min(t0, t1));
        end = min(end, max(t0, t1));
    } else if (base < lower || base > upper) discard;
    if (end <= begin || tail >= 1.0) discard;

    float quality = 1.0 - smoothstep(32.0, 96.0, begin);
    float steps = clamp(ceil((end - begin) * (7.0 + 6.0 * quality) / width), 6.0, 11.0 + 17.0 * quality);
    float ds = (end - begin) / steps;
    float jitter = fract(52.982 * fract(dot(gl_FragCoord.xy, vec2(0.06711, 0.005837))));
    float t = begin + ds * (0.18 + 0.64 * jitter);
    vec3 drift = vec3(cos(seed), 0.46, sin(seed)) * (tail * width * 0.28);
    float opacity = 0.0;
    vec3 radiance = vec3(0.0);
    float wind = time * min(6.0, 1.1 + reach * 0.22);
    float extinction = 3.35 * jetColor.a * (1.0 - smoothstep(0.02, 1.0, tail)) / width;
    for (int i = 0; i < 28; i++, t += ds) {
        if (i >= int(steps) || opacity > 0.985) break;
        vec3 local = origin + ray * t - drift;
        float h = dot(local, axis);
        float u = clamp(h / reach, 0.0, 1.0);
        vec3 r = local - axis * h;
        float billow = smoothstep(0.44, 1.0, u);
        float swell = 0.125 + 0.35 * smoothstep(0.0, 0.61, u) + 0.23 * billow + tail * 0.33;
        float normalized = length(r) / (width * swell);
        if (normalized > 1.42) continue;
        vec3 p = (local - axis * wind) * (1.83 / width) + vec3(seed, seed * 2.71, 0.0);
        vec2 warp = noise3d(p + vec3(time * 0.36, 0.0, -time * 0.22));
        vec3 q = p + vec3(warp.x, warp.y, warp.x - warp.y) * 1.36;
        vec2 curl = noise3d(q * 2.53 + vec3(0.0, time * 0.5, seed));
        float noise = dot(warp, vec2(0.42, 0.2)) + dot(curl, vec2(0.26, 0.12));
        if (quality > 0.45) noise = noise * 0.86 + noise3d(q * 6.1).x * 0.14;
        float edge = normalized + (0.5 - noise) * (1.42 + billow);
        float profile = 1.0 - smoothstep(0.33, 1.11, edge);
        float cap = 1.0 - smoothstep(front - width * 0.46, upper, h + width * (0.5 - warp.x) * 0.71);
        float foot = smoothstep(lower, lower + width * (0.1 + tail * 0.65), h);
        float density = profile * cap * foot * smoothstep(0.18 + tail * 0.2, 0.65, noise);
        density *= smoothstep(0.0, 0.23, limit - t);
        float absorb = 1.0 - exp(-density * extinction * ds);
        float lit = (1.0 - smoothstep(0.0, 0.5, u)) * (1.0 - smoothstep(0.0, 0.48, tail));
        vec3 tint = mix(vec3(0.89, 0.93, 0.99), jetColor.rgb, lit);
        float shade = 0.71 + 0.43 * curl.y + 0.16 * warp.x - 0.11 * density + 0.15 * lit;
        radiance += (1.0 - opacity) * absorb * shade * tint;
        opacity += (1.0 - opacity) * absorb;
    }
    if (opacity < 0.003) discard;
    vec3 color = radiance / opacity;
    if (FogEnd > FogStart) {
        float fog = smoothstep(FogStart, FogEnd, begin) * FogColor.a;
        color = mix(color, FogColor.rgb, fog * 0.65);
        opacity *= 1.0 - fog * 0.45;
    }
    fragColor = vec4(color, opacity);
}
