package com.example.ui.render.gl

import android.opengl.GLES30
import android.util.Log

/**
 * GLSL ES 3.00 shader programs for Apex GP's hardware-accelerated 3D renderer:
 * - SkyDomeProgram: Procedural atmospheric gradient sky, Mie sun disc/halo, storm overcast,
 *   drifting layered clouds, and twinkling night stars.
 * - PbrProgram: Per-pixel Cook-Torrance GGX PBR + automotive clearcoat lacquer + Fresnel sky
 *   environment reflection + procedural twill carbon weave + wet-asphalt Fresnel puddle sheen +
 *   ACES filmic tone mapping + exponential aerial perspective fog.
 * - ParticleProgram: Soft alpha/additive camera-facing 3D billboards & wind-slanted rain streaks.
 */
object GLShaders {

    private const val TAG = "GLShaders"

    fun linkProgram(vertSrc: String, fragSrc: String, name: String): Int {
        val vs = compile(GLES30.GL_VERTEX_SHADER, vertSrc, "$name.vert")
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, fragSrc, "$name.frag")
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(prog)
            GLES30.glDeleteProgram(prog)
            Log.e(TAG, "Link failed for $name: $log")
            throw IllegalStateException("GLSL link failed ($name): $log")
        }
        return prog
    }

    private fun compile(type: Int, src: String, label: String): Int {
        val sh = GLES30.glCreateShader(type)
        GLES30.glShaderSource(sh, src)
        GLES30.glCompileShader(sh)
        val status = IntArray(1)
        GLES30.glGetShaderiv(sh, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(sh)
            GLES30.glDeleteShader(sh)
            Log.e(TAG, "Compile failed for $label: $log")
            throw IllegalStateException("GLSL compile failed ($label): $log")
        }
        return sh
    }

    // =========================================================================
    // 1. Procedural HDR Sky Dome Shader
    // =========================================================================
    const val SKY_VERT = """#version 300 es
layout(location = 0) in vec2 aPos;
out vec2 vNdc;
void main() {
    vNdc = aPos;
    gl_Position = vec4(aPos, 0.9999, 1.0);
}
"""

    const val SKY_FRAG = """#version 300 es
precision highp float;
in vec2 vNdc;
out vec4 fragColor;

uniform mat4 uInvProjView;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform vec3 uSkyTop;
uniform vec3 uSkyHorizon;
uniform vec3 uGroundColor;
uniform float uTime;
uniform float uRain;
uniform float uStarAlpha;
uniform float uWindMs;
uniform float uExposure;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm(vec2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * noise(p);
        p = p * 2.04 + vec2(1.7, 9.2);
        a *= 0.5;
    }
    return v;
}

vec3 aces(vec3 x) {
    x = max(x, vec3(0.0));
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

void main() {
    vec4 farW = uInvProjView * vec4(vNdc, 1.0, 1.0);
    vec4 nearW = uInvProjView * vec4(vNdc, -1.0, 1.0);
    vec3 dir = normalize(farW.xyz / farW.w - nearW.xyz / nearW.w);

    float h = clamp(dir.y, -1.0, 1.0);
    vec3 col;
    if (h >= 0.0) {
        float t = pow(h, 0.52);
        col = mix(uSkyHorizon, uSkyTop, t);
        // Subtle horizon scattering glow band
        float glowBand = exp(-abs(h) * 8.5);
        col += uSunColor * glowBand * (0.22 * (1.0 - uRain * 0.72));
    } else {
        col = mix(uSkyHorizon * 0.72, uGroundColor * 0.55, clamp(-h * 4.5, 0.0, 1.0));
    }

    // Sun disc + Mie atmospheric scattering halo
    float sunCos = max(dot(dir, normalize(uSunDir)), 0.0);
    float mie = pow(sunCos, 10.0) * 0.36 + pow(sunCos, 140.0) * 0.85;
    float disc = smoothstep(0.9985, 0.9996, sunCos) * 4.5;
    float sunVis = (1.0 - uRain * 0.85) * smoothstep(-0.04, 0.03, dir.y);
    col += uSunColor * (mie + disc) * sunVis;

    // Drifting FBM cumulus clouds above horizon
    if (dir.y > 0.025) {
        vec2 cloudUv = dir.xz / (dir.y + 0.18) * 1.15;
        cloudUv += vec2(uTime * (0.012 + uWindMs * 0.0025), uTime * 0.004);
        float c = fbm(cloudUv);
        float cov = mix(0.50, 0.28, uRain);
        float cloudAlpha = smoothstep(cov, cov + 0.28, c) * smoothstep(0.025, 0.16, dir.y);
        vec3 cloudLit = mix(vec3(0.42, 0.46, 0.54), vec3(1.15, 1.08, 1.02) * max(uSunColor, vec3(0.35)), smoothstep(0.4, 0.9, c));
        cloudLit = mix(cloudLit, vec3(0.24, 0.29, 0.36), uRain * 0.65);
        col = mix(col, cloudLit, cloudAlpha * mix(0.68, 0.88, uRain));
    }

    // Night / sunset twinkling stars
    if (uStarAlpha > 0.02 && dir.y > 0.05) {
        vec2 stUv = floor(vec2(atan(dir.z, dir.x), asin(clamp(dir.y, -1.0, 1.0))) * 110.0);
        float sVal = hash21(stUv);
        if (sVal > 0.9935) {
            float tw = 0.55 + 0.45 * sin(uTime * 2.4 + sVal * 900.0);
            col += vec3(0.88, 0.94, 1.0) * tw * uStarAlpha * smoothstep(0.05, 0.35, dir.y) * (1.0 - uRain);
        }
    }

    // Overcast storm tint
    col = mix(col, vec3(0.11, 0.15, 0.21), uRain * 0.50);
    col = pow(aces(col * uExposure), vec3(1.0 / 2.2));
    fragColor = vec4(col, 1.0);
}
"""

    // =========================================================================
    // 2. Per-Pixel Cook-Torrance GGX PBR + Clearcoat + Wet Asphalt Shader
    // =========================================================================
    const val PBR_VERT = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;
layout(location = 3) in float aAo;

uniform mat4 uMvp;
uniform mat4 uModel;
uniform mat3 uNormalMat;

out vec3 vWorldPos;
out vec3 vNormal;
out vec2 vUv;
out float vAo;

void main() {
    vec4 wp = uModel * vec4(aPos, 1.0);
    vWorldPos = wp.xyz;
    vNormal = normalize(uNormalMat * aNormal);
    vUv = aUv;
    vAo = aAo;
    gl_Position = uMvp * vec4(aPos, 1.0);
}
"""

    const val PBR_FRAG = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vNormal;
in vec2 vUv;
in float vAo;

out vec4 fragColor;

uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform vec3 uSkyTop;
uniform vec3 uSkyHorizon;
uniform vec3 uGroundColor;
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform float uExposure;

uniform vec3 uBaseColor;
uniform float uMetallic;
uniform float uRoughness;
uniform float uClearcoat;
uniform float uEmissive;
uniform vec3 uEmissiveColor;

uniform sampler2D uAlbedoMap;
uniform int uHasTex;
uniform int uIsCarbon;
uniform int uIsRoad;
uniform int uIsShowroomFloor;
uniform int uIsShadow;

uniform float uWetness;
uniform float uLineWetness;
uniform float uRain;
uniform float uTime;

const float PI = 3.14159265;

float dGGX(float ndoth, float rough) {
    float a = rough * rough;
    float a2 = a * a;
    float d = ndoth * ndoth * (a2 - 1.0) + 1.0;
    return a2 / max(PI * d * d, 0.0001);
}

float gSchlick(float ndotv, float rough) {
    float r = rough + 1.0;
    float k = (r * r) * 0.125;
    return ndotv / max(ndotv * (1.0 - k) + k, 0.0001);
}

vec3 fresnelSchlick(float cosT, vec3 f0) {
    return f0 + (1.0 - f0) * pow(clamp(1.0 - cosT, 0.0, 1.0), 5.0);
}

vec3 envSample(vec3 r, float rough) {
    float h = clamp(r.y, -1.0, 1.0);
    vec3 sky = h >= 0.0
        ? mix(uSkyHorizon, uSkyTop, pow(h, 0.55))
        : mix(uSkyHorizon * 0.55, uGroundColor * 0.35, clamp(-h * 3.0, 0.0, 1.0));
    float sunAmt = pow(max(dot(r, normalize(uSunDir)), 0.0), mix(96.0, 8.0, rough));
    sky += uSunColor * sunAmt * (1.2 - uRain * 0.85) * (1.0 - rough * 0.65);
    return mix(sky, vec3(0.14, 0.18, 0.24), uRain * 0.45);
}

vec3 aces(vec3 x) {
    x = max(x, vec3(0.0));
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

void main() {
    vec3 N = normalize(vNormal);
    // Double-sided lighting so thin airfoils/floors never render pitch black from behind
    vec3 V = normalize(uCamPos - vWorldPos);
    if (dot(N, V) < 0.0) N = -N;

    vec3 albedo = uBaseColor;
    float rough = clamp(uRoughness, 0.05, 1.0);
    float metal = clamp(uMetallic, 0.0, 1.0);
    float cc = uClearcoat;

    if (uHasTex == 1) {
        vec3 texCol = texture(uAlbedoMap, vUv).rgb;
        // sRGB -> Linear
        albedo = pow(texCol, vec3(2.2)) * uBaseColor;
    }

    // Procedural diagonal twill carbon-fibre weave normal/roughness detail
    if (uIsCarbon == 1) {
        vec2 cUv = (vWorldPos.xz + vWorldPos.xy * 0.45) * 42.0;
        float w1 = sin(cUv.x + cUv.y);
        float w2 = sin(cUv.x - cUv.y);
        float weave = 0.5 + 0.5 * (w1 * w2);
        albedo = mix(vec3(0.014, 0.017, 0.022), vec3(0.045, 0.052, 0.068), weave);
        rough = mix(0.24, 0.44, weave);
        N = normalize(N + vec3(w1 * 0.04, 0.0, w2 * 0.04));
        cc = 0.45;
    }

    // Wet asphalt sheen, drying racing line & specular puddle mirror reflections
    if (uIsRoad == 1) {
        float uLine = abs(vUv.x - 0.5) * 2.0; // 0 = center racing line, 1 = edge
        float offLine = smoothstep(0.26, 0.62, uLine);
        float localWet = mix(uLineWetness, uWetness, offLine);
        float puddleMask = smoothstep(0.70, 0.90, abs(sin(vUv.y * 0.34)) * offLine) * step(0.32, uWetness);
        localWet = clamp(localWet + puddleMask * 0.45, 0.0, 1.0);
        // Darken rubberized groove subtly along racing line
        float groove = (1.0 - smoothstep(0.0, 0.38, uLine)) * 0.22;
        albedo *= (1.0 - groove) * (1.0 - localWet * 0.42);
        rough = mix(0.78, 0.14, localWet);
        // Subtle fine asphalt ripple perturbation when dry; mirror smooth in puddles
        float micro = sin(vWorldPos.x * 19.0 + vWorldPos.z * 23.0) * 0.018 * (1.0 - puddleMask);
        N = normalize(N + vec3(micro, 0.0, -micro));
        cc = localWet * 0.85;
    }

    // Soft feathered capsule contact shadow + 4 tyre ambient occlusion patches (zero hard box edges!)
    if (uIsShadow == 1) {
        vec2 p = vUv * 2.0 - 1.0; // -1..1 across car footprint (p.x width, p.y length)
        // Soft body underfloor AO ellipse
        float bodyD = length(vec2(p.x * 1.15, p.y * 1.02));
        float bodyA = smoothstep(0.96, 0.25, bodyD) * 0.72;
        // 4 localized darker tyre contact patches matching front/rear axle positions
        vec2 wFL = vec2(p.x + 0.76, p.y - 0.59);
        vec2 wFR = vec2(p.x - 0.76, p.y - 0.59);
        vec2 wRL = vec2(p.x + 0.72, p.y + 0.59);
        vec2 wRR = vec2(p.x - 0.72, p.y + 0.59);
        float tyres = max(
            max(smoothstep(0.26, 0.04, length(wFL * vec2(1.0, 1.35))), smoothstep(0.26, 0.04, length(wFR * vec2(1.0, 1.35)))),
            max(smoothstep(0.28, 0.04, length(wRL * vec2(0.9, 1.35))), smoothstep(0.28, 0.04, length(wRR * vec2(0.9, 1.35))))
        ) * 0.85;
        float alpha = clamp(max(bodyA, tyres), 0.0, 0.88);
        if (alpha < 0.01) discard;
        fragColor = vec4(0.0, 0.0, 0.0, alpha);
        return;
    }

    // Sleek dark reflective studio turntable floor fading seamlessly into studio horizon
    if (uIsShowroomFloor == 1) {
        float dist = length(vWorldPos.xz);
        float ring1 = smoothstep(0.045, 0.0, abs(dist - 3.6));
        float ring2 = smoothstep(0.030, 0.0, abs(dist - 4.4));
        float radial = smoothstep(0.025, 0.0, abs(sin(atan(vWorldPos.z, vWorldPos.x) * 12.0))) * smoothstep(3.6, 4.4, dist);
        albedo = vec3(0.012, 0.016, 0.024);
        albedo += vec3(0.0, 0.35, 0.45) * (ring1 * 0.45 + ring2 * 0.25 + radial * 0.12);
        rough = mix(0.18, 0.62, smoothstep(3.2, 11.0, dist));
        cc = mix(0.75, 0.05, smoothstep(3.2, 12.0, dist));
    }

    // Direct sun lighting (Cook-Torrance GGX)
    vec3 L = normalize(uSunDir);
    vec3 H = normalize(V + L);
    float ndotl = max(dot(N, L), 0.0);
    float ndotv = max(dot(N, V), 0.001);
    float ndoth = max(dot(N, H), 0.0);
    float vdoth = max(dot(V, H), 0.0);

    vec3 f0 = mix(vec3(0.04), albedo, metal);
    vec3 F = fresnelSchlick(vdoth, f0);
    float D = dGGX(ndoth, rough);
    float G = gSchlick(ndotv, rough) * gSchlick(ndotl, rough);
    vec3 spec = (D * G * F) / max(4.0 * ndotv * ndotl, 0.001);
    vec3 kD = (vec3(1.0) - F) * (1.0 - metal);

    float sunDim = 1.0 - uRain * 0.60;
    vec3 color = (kD * albedo / PI + spec) * uSunColor * ndotl * 2.65 * sunDim;

    // Clearcoat lacquer specular highlight layer (gives real wet-lacquer F1 car paint pop!)
    if (cc > 0.01) {
        float ccRough = 0.08;
        float ccD = dGGX(ndoth, ccRough);
        float ccG = gSchlick(ndotv, ccRough) * gSchlick(ndotl, ccRough);
        vec3 ccF = fresnelSchlick(vdoth, vec3(0.04));
        vec3 ccSpec = (ccD * ccG * ccF) / max(4.0 * ndotv * ndotl, 0.001);
        color += ccSpec * uSunColor * ndotl * cc * 1.45 * sunDim;
    }

    // Image-based hemisphere + Fresnel sky environment reflection
    vec3 R = reflect(-V, N);
    vec3 envIrr = mix(uGroundColor * 0.32, uSkyHorizon * 0.58 + uSkyTop * 0.35, clamp(N.y * 0.5 + 0.5, 0.0, 1.0));
    vec3 envRefl = envSample(R, rough);
    vec3 envF = fresnelSchlick(ndotv, f0) * (1.0 - rough * 0.68);
    vec3 ambient = (kD * albedo * envIrr * 0.92 + envRefl * envF * 0.85) * vAo;

    if (cc > 0.01) {
        float ccFres = 0.04 + 0.96 * pow(clamp(1.0 - ndotv, 0.0, 1.0), 5.0);
        ambient += envSample(R, 0.07) * ccFres * cc * 0.62 * vAo;
    }

    color += ambient;

    // Soft cool fill light from opposite horizon so shadow side stays sculptural & readable
    vec3 fillDir = normalize(vec3(-L.x, 0.38, -L.z));
    float fillDot = max(dot(N, fillDir), 0.0);
    color += albedo * (1.0 - metal * 0.5) * uSkyHorizon * fillDot * 0.24 * vAo;

    // Emissive lights (rain light, glowing carbon brake rotors, start gantry bulbs, floodlights)
    color += uEmissiveColor * uEmissive;

    // Exponential aerial perspective fog
    if (uFogDensity > 0.0001) {
        float dist = length(uCamPos - vWorldPos);
        float fogF = clamp(1.0 - exp(-max(0.0, dist - 22.0) * uFogDensity), 0.0, 0.88);
        color = mix(color, uFogColor, fogF);
    }

    // ACES Filmic tone map + gamma correction
    color = pow(aces(color * uExposure), vec3(1.0 / 2.2));
    fragColor = vec4(color, 1.0);
}
"""

    // =========================================================================
    // 3. Soft Camera-Facing 3D Particle & Rain Streak Shader
    // =========================================================================
    const val PARTICLE_VERT = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aUv;
layout(location = 2) in vec4 aColor;

uniform mat4 uVp;

out vec2 vUv;
out vec4 vColor;

void main() {
    vUv = aUv;
    vColor = aColor;
    gl_Position = uVp * vec4(aPos, 1.0);
}
"""

    const val PARTICLE_FRAG = """#version 300 es
precision mediump float;
in vec2 vUv;
in vec4 vColor;
out vec4 fragColor;

void main() {
    vec2 d = vUv * 2.0 - 1.0;
    float r2 = dot(d, d);
    if (r2 > 1.0) discard;
    float fall = (1.0 - r2);
    float a = fall * fall * vColor.a;
    fragColor = vec4(vColor.rgb, a);
}
"""
}
