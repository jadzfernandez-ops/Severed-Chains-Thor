in vec3 oceanPosition;
flat in vec3 oceanEye;
uniform sampler2D oceanCoast;
uniform sampler2D oceanSlopes;
uniform float oceanPhase;

const float oceanTau = 6.28318530718;
const vec3 oceanSun = vec3(-0.44, 0.74, -0.51);

vec2 oceanSlopeFrame(vec2 uv, float frame) {
    vec2 atlasSize = vec2(textureSize(oceanSlopes, 0));
    vec2 tileSize = atlasSize / vec2(8.0, 4.0);
    vec2 tile = vec2(mod(frame, 8.0), floor(frame / 8.0));
    vec2 atlasPixel = tileSize * tile + 1.0 + (tileSize - 2.0) * uv;
    return texture(oceanSlopes, atlasPixel / atlasSize).rg - 0.5;
}

vec2 oceanSpectrum(vec2 uv, float phase) {
    float frame = fract(phase) * 32.0;
    float before = floor(frame);
    return mix(oceanSlopeFrame(uv, before), oceanSlopeFrame(uv, mod(before + 1.0, 32.0)), fract(frame));
}

vec2 oceanDetail(vec2 p, float time) {
    // Slowly varying bends break up identifiable patches without introducing
    // borders. The rotated field crosses the first at a different wavelength.
    float bendX = sin(dot(p, vec2(0.014, 0.017)) + time);
    float bendZ = sin(dot(p, vec2(-0.013, 0.021)) - 2.0 * time + 1.9);
    vec2 warped = p + vec2(13.0 * bendX + 4.0 * bendZ, 11.0 * bendZ - 3.0 * bendX);
    const mat2 turn = mat2(0.848048, 0.529919, -0.529919, 0.848048);
    vec2 primary = oceanSpectrum(fract(warped / 352.0), 3.0 * oceanPhase);
    vec2 crossingUv = fract(turn * (warped + vec2(89.0, -123.0)) / 281.0);
    vec2 crossing = transpose(turn) * oceanSpectrum(crossingUv, 4.0 * oceanPhase + 0.37);
    float blend = 0.5 + 0.16 * sin(dot(p, vec2(0.016, -0.010)) + bendX - time);
    // Keep the normal strength stable as the relative contributions change.
    vec2 weights = vec2(1.0 - blend, blend);
    return mix(primary, crossing, blend) * inversesqrt(dot(weights, weights));
}

// Blend overlapping swell groups with a different heading, wavelength and
// phase in each group. Ease the envelopes smoothly across cell boundaries.
vec3 oceanSwell(vec2 p, float time, float pixelWidth) {
    vec2 grid = (p + vec2(13.0 * sin(dot(p, vec2(0.010, 0.021))),
                           17.0 * cos(dot(p, vec2(-0.015, 0.011))))) / 102.0;
    vec2 base = floor(grid);
    vec2 f = fract(grid);
    vec2 blend = f * f * (3.0 - 2.0 * f);
    vec3 swell = vec3(0.0);
    for(int z = 0; z < 2; ++z) {
        for(int x = 0; x < 2; ++x) {
            vec2 offset = vec2(x, z);
            vec2 cell = base + offset;
            vec4 seed = fract(sin(vec4(dot(cell, vec2(127.1, 311.7)),
                                       dot(cell, vec2(269.5, 183.3)),
                                       dot(cell, vec2(73.7, 231.9)),
                                       dot(cell, vec2(163.1, 37.3))) + 2.13) * 43758.5453);
            float angle = mix(-0.96, 1.73, seed.x);
            vec2 direction = vec2(sin(angle), cos(angle));
            float waveNumber = mix(0.10, 0.24, seed.y);
            float phase = 102.0 * waveNumber * dot(grid - cell, direction)
                        - (4.0 + floor(4.0 * seed.z)) * time + oceanTau * seed.w;
            vec2 weight = mix(1.0 - blend, blend, offset);
            float energy = 0.77 + 0.23 * cos(2.0 * time + oceanTau * seed.y);
            float amplitude = mix(0.036, 0.090, seed.w) * energy * weight.x * weight.y;
            amplitude *= 1.0 - smoothstep(0.6, 2.3, waveNumber * pixelWidth);
            swell += amplitude * vec3(direction * cos(phase), sin(phase) / waveNumber);
        }
    }
    return swell;
}

vec2 oceanShelf(vec2 p) {
    vec2 uv = p / 2460.0 + 0.5;
    vec2 field = texture(oceanCoast, uv).rg;
    float inside = step(max(abs(uv.x - 0.5), abs(uv.y - 0.5)), 0.5);
    return mix(vec2(88.0, 64.0), field * vec2(104.0, 64.0) - vec2(16.0, 0.0), inside);
}

vec3 oceanSky(vec3 ray) {
    float elevation = smoothstep(-0.14, 0.92, ray.y);
    vec3 sky = mix(vec3(0.63, 0.75, 0.88), vec3(0.12, 0.31, 0.62), elevation);
    vec2 azimuth = ray.xz / (0.38 + max(ray.y, 0.0));
    float cloud = sin(dot(azimuth, vec2(4.7, 2.1))) * sin(dot(azimuth, vec2(-1.8, 6.6)))
                + 0.31 * sin(dot(azimuth, vec2(9.9, -3.7)) + 1.8);
    return mix(sky, vec3(0.77, 0.81, 0.86), 0.46 * elevation * smoothstep(0.16, 1.0, cloud));
}

// Approximate convergence of refracted sunlight on the shelf. The local
// curvature of three moving waves compresses or spreads the light footprint.
float oceanCaustics(vec2 floorPoint, float depth, float time) {
    const vec2 k0 = vec2(0.77, 0.42);
    const vec2 k1 = vec2(-0.34, 0.94);
    const vec2 k2 = vec2(0.57, -0.55);
    vec2 p = floorPoint - 0.48 * depth * oceanSun.xz;
    float bend = sin(dot(p, vec2(0.16, -0.11)) + 3.0 * time);
    float a = dot(p, k0) - 13.0 * time + 1.4 * bend;
    float b = dot(p, k1) - 17.0 * time + 1.7 * sin(dot(p, vec2(0.13, 0.15)) - 4.0 * time);
    float c = dot(p, k2) - 11.0 * time + 1.2 * sin(dot(p, vec2(-0.23, 0.07)) + 2.0 * time) + 2.2;
    mat2 curvature = outerProduct(k0, k0) * sin(a)
                   + outerProduct(k1, k1) * sin(b)
                   + outerProduct(k2, k2) * sin(c);
    float footprint = abs(determinant(mat2(1.0) + min(0.22 * depth, 1.15) * curvature));
    return (1.0 - smoothstep(0.04, 0.39, footprint)) * exp(-0.069 * depth);
}

vec4 sampleOcean() {
    vec2 p = oceanPosition.xz;
    float time = oceanPhase * oceanTau;
    vec2 shelf = oceanShelf(p);
    float coast = max(0.0, shelf.x);
    // The PS1 coast stops abruptly. The virtual bed slopes away from the
    // actual terrain footprint and supplies the path length for absorption.
    float waterDepth = shelf.y;
    vec3 eyeDelta = (oceanEye - oceanPosition) * vec3(1.0, -1.0, 1.0);
    vec3 eye = normalize(eyeDelta);
    float pixelWidth = length(fwidth(p));
    float fine = 1.0 - smoothstep(0.9, 4.0, pixelWidth);

    vec3 swell = oceanSwell(p, time, pixelWidth);
    vec2 detail = oceanDetail(p, time);
    vec2 slope = swell.xy + mix(0.41, 0.80, fine) * detail;
    vec3 normal = normalize(vec3(-slope.x, 1.0, -slope.y));

    vec3 refracted = refract(-eye, normal, 1.0 / 1.333);
    float travel = waterDepth / max(-refracted.y, 0.4);
    vec2 floorPoint = p + refracted.xz * travel;
    float stone = sin(dot(floorPoint, vec2(0.57, 0.32))) * sin(dot(floorPoint, vec2(-0.71, 0.92)))
                + 0.33 * cos(dot(floorPoint, vec2(1.7, 1.4)));
    float sand = 0.52 + 0.24 * sin(dot(floorPoint, vec2(-0.11, 0.24))) + 0.15 * stone;
    vec3 ground = mix(vec3(0.093, 0.113, 0.082), vec3(0.34, 0.38, 0.22), clamp(sand, 0.0, 1.0));
    if(waterDepth < 30.0) {
        ground += vec3(0.68, 0.64, 0.46) * oceanCaustics(floorPoint, waterDepth, time) * fine;
    }
    vec3 transmission = exp(-travel * vec3(0.208, 0.092, 0.065));
    vec3 deepWater = vec3(0.012, 0.134, 0.157);
    vec3 shallowScatter = vec3(0.021, 0.15, 0.080) * exp(-0.073 * waterDepth);
    vec3 throughWater = mix(deepWater + shallowScatter, ground, transmission);

    float nDotV = max(dot(normal, eye), 0.0);
    float fresnel = 0.0204 + 0.9796 * pow(1.0 - nDotV, 5.0);
    vec3 reflected = reflect(-eye, normal);
    vec3 scenery = oceanReflection(oceanSky(reflected), slope, coast, fresnel);
    vec3 surface = mix(throughWater, scenery, fresnel);
    vec3 halfVector = normalize(eye + oceanSun);
    float nDotH = max(dot(normal, halfVector), 0.0);
    float sunlight = 0.092 * pow(nDotH, 58.0) + 0.22 * fine * pow(nDotH, 320.0);
    surface += sunlight * vec3(1.0, 0.91, 0.73);

    // Broken wash appears in a narrow band. The scattered inner foam clings
    // to the coastline while the approaching front advances and dissolves.
    float noise = clamp(0.52 + 1.6 * detail.x + 1.28 * detail.y, 0.0, 1.0);
    float wash = coast + 3.0 * swell.z + 3.8 * detail.x;
    float running = sin(0.63 * wash + 10.0 * time);
    float front = smoothstep(0.82, 0.99, running + 0.19 * (noise - 0.5));
    float bubbles = smoothstep(0.51, 0.81, noise) * (1.0 - smoothstep(0.2, 5.5, coast));
    float foam = 0.48 * bubbles + 0.42 * front * smoothstep(0.32, 0.74, noise)
               * (1.0 - smoothstep(3.8, 13.0, coast));
    surface = mix(surface, vec3(0.78, 0.86, 0.86), clamp(foam, 0.0, 0.58));

    return vec4(pow(clamp(surface, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
}
