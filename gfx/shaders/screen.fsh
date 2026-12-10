#version 330 core

// shader inputs
smooth in vec2 vertUv;

// shader outputs
layout(location = 0) out vec4 frag;

// screen image
uniform sampler2D screen;

uniform bool enableCrt;

uniform float time;

uniform float scanlines_opacity;
uniform float scanlines_width;
uniform float grille_opacity;
uniform vec2 resolution; // Set the number of rows and columns the texture will be divided in. Scanlines and grille will make a square based on these values

uniform bool pixelate; // Fill each square ("pixel") with a sampled color, creating a pixel look and a more accurate representation of how a CRT monitor would work.

uniform bool roll;
uniform float roll_speed; // Positive values are down, negative are up
uniform float roll_size;
uniform float roll_variation; // This value is not an exact science. You have to play around with the value to find a look you like. How this works is explained in the code below.
uniform float distort_intensity; // The distortion created by the rolling effect.

uniform float noise_opacity;
uniform float noise_speed; // There is a movement in the noise pattern that can be hard to see first. This sets the speed of that movement.

uniform float static_noise_intensity;

uniform float aberration; // Chromatic aberration, a distortion on each color channel.
uniform float brightness; // When adding scanline gaps and grille the image can get very dark. Brightness tries to compensate for that.
uniform bool discolor; // Add a discolor effect simulating a VHS

uniform float warp_amount; // Warp the texture edges simulating the curved glass of a CRT monitor or old TV.
bool clip_warp = false;

uniform float vignette_intensity; // Size of the vignette, how far towards the middle it should go.
uniform float vignette_opacity;
uniform float bloom_intensity;
uniform float bloom_threshold;
uniform float bloom_radius;
uniform vec4 turn_order_bounds;
uniform int sceneLook; // 0 original, 1 soft, 2 crisp (SceneLook)
uniform int sceneMips; // 1: the screen texture has mipmaps this frame (light spill)

// Performs bilinear filtering manually on a texture
vec4 textureBilinear(sampler2D tex, vec2 uv) {
  vec2 size = vec2(textureSize(tex, 0));
  vec2 texel = uv * size - 0.5;
  vec2 f = fract(texel);
  vec2 ip = (floor(texel) + 0.5) / size;
  vec2 one = 1.0 / size;

  vec4 t00 = texture(tex, ip);
  vec4 t10 = texture(tex, ip + vec2(one.x, 0.0));
  vec4 t01 = texture(tex, ip + vec2(0.0, one.y));
  vec4 t11 = texture(tex, ip + one);

  return mix(mix(t00, t10, f.x), mix(t01, t11, f.x), f.y);
}

// The Turn Order UI is too small to be legible below 480P,
// so cheat the pixelation for that section of the screen
vec2 getActiveResolution(vec2 uv) {
  vec2 res = resolution;
  if(pixelate && res.y <= 480.0) {
    if(uv.x >= turn_order_bounds.x && uv.x <= turn_order_bounds.z &&
       uv.y >= turn_order_bounds.y && uv.y <= turn_order_bounds.w) {
      float aspect = res.x / res.y;
      res = vec2(480.0 * aspect * 1.5, 480.0);
    }
  }
  return res;
}

// High-pass filter used to select bright pixels for Bloom effect
vec3 sampleHighPass(sampler2D tex, vec2 uv, vec2 offset, float threshold) {
  vec2 sample_uv = uv + offset;
  if(pixelate) {
    vec2 res = getActiveResolution(sample_uv);
    sample_uv = (floor(sample_uv * res) + 0.5) / res;
  }
  vec3 color = textureBilinear(tex, sample_uv).rgb;
  return max(color - vec3(threshold), vec3(0.0));
}

// Used by the noise function to generate a pseudo random value between 0.0 and 1.0
vec2 random(vec2 uv) {
  uv = vec2(dot(uv, vec2(127.1,311.7)), dot(uv, vec2(269.5,183.3)));
  return -1.0 + 2.0 * fract(sin(uv) * 43758.5453123);
}

// Generate a Perlin noise used by the distortion effects
float noise(vec2 uv) {
  vec2 uv_index = floor(uv);
  vec2 uv_fract = fract(uv);

  vec2 blur = smoothstep(0.0, 1.0, uv_fract);

  return mix(mix(dot(random(uv_index + vec2(0.0,0.0)), uv_fract - vec2(0.0,0.0)),
                 dot(random(uv_index + vec2(1.0,0.0)), uv_fract - vec2(1.0,0.0)), blur.x),
             mix(dot(random(uv_index + vec2(0.0,1.0)), uv_fract - vec2(0.0,1.0)),
                 dot(random(uv_index + vec2(1.0,1.0)), uv_fract - vec2(1.0,1.0)), blur.x), blur.y) * 0.5 + 0.5;
}

// Takes in the UV and warps the edges, creating the spherized effect
vec2 warp(vec2 uv) {
	vec2 delta = uv - 0.5;
	float delta2 = dot(delta.xy, delta.xy);
	float delta4 = delta2 * delta2;
	float delta_offset = delta4 * warp_amount;

	return uv + delta * delta_offset;
}

// Adds a black border to hide stretched pixel created by the warp effect
float border(vec2 uv) {
	float radius = min(warp_amount, 0.08);
	radius = max(min(min(abs(radius * 2.0), abs(1.0)), abs(1.0)), 1e-5);
	vec2 abs_uv = abs(uv * 2.0 - 1.0) - vec2(1.0, 1.0) + radius;
	float dist = length(max(vec2(0.0), abs_uv)) / radius;
	float square = smoothstep(0.96, 1.0, dist);
	return clamp(1.0 - square, 0.0, 1.0);
}

// Adds a vignette shadow to the edges of the image
float vignette(vec2 uv) {
	uv *= 1.0 - uv.xy;
	float vignette = uv.x * uv.y * 15.0;
	return pow(vignette, vignette_intensity * vignette_opacity);
}

float luma(vec3 c) {
  return dot(c, vec3(0.299, 0.587, 0.114));
}

// Soft: light from bright, saturated, warm pixels (fires, lamps, sunsets) spills onto their surroundings. White text,
// pale skies and grey stone stay out of it. Then a gentle colour grade and darker corners.
vec3 lookSoft(vec2 uv, vec3 c) {
  vec2 px = 1.0 / vec2(textureSize(screen, 0));
  float scale = float(textureSize(screen, 0).y) / 1080.0;
  vec3 glow = vec3(0.0);
  float total = 0.0;
  for(int ring = 1; ring <= 3; ring++) {
    float r = float(ring) * 7.0 * scale;
    float fall = 1.0 / float(ring);
    for(int k = 0; k < 8; k++) {
      float a = float(k) * 0.785398 + float(ring) * 0.39;
      vec3 s = texture(screen, uv + vec2(cos(a), sin(a)) * r * px).rgb;
      float mx = max(s.r, max(s.g, s.b));
      float mn = min(s.r, min(s.g, s.b));
      float sat = mx > 0.0 ? (mx - mn) / mx : 0.0;
      float warm = clamp((s.r - s.b) * 2.0, 0.0, 1.0);
      glow += s * smoothstep(0.55, 0.9, mx) * smoothstep(0.25, 0.6, sat) * warm * fall;
      total += fall;
    }
  }
  c += glow / total * 0.9;

  // Light spill: wide, soft light from fires and lamps falls on the dark surfaces around them. Read from small copies
  // of the picture (1/16 and 1/32 of its height), so only larger bright, warm and saturated areas count.
  if(sceneMips == 1) {
    float base = log2(float(textureSize(screen, 0).y) / 75.0);
    vec3 wide = vec3(0.0);
    for(int level = 0; level < 2; level++) {
      float lod = base + float(level);
      vec2 stride = exp2(lod) * px;
      vec3 sum = vec3(0.0);
      for(int y = -1; y <= 1; y++) {
        for(int x = -1; x <= 1; x++) {
          sum += textureLod(screen, uv + vec2(float(x), float(y)) * stride, lod).rgb * (x == 0 && y == 0 ? 0.2 : 0.1);
        }
      }
      wide += sum * (level == 0 ? 0.6 : 0.4);
    }
    float mx = max(wide.r, max(wide.g, wide.b));
    float mn = min(wide.r, min(wide.g, wide.b));
    float sat = mx > 0.0 ? (mx - mn) / mx : 0.0;
    float warm = clamp((wide.r - wide.b) * 3.0, 0.0, 1.0);
    vec3 spill = wide * smoothstep(0.35, 0.7, mx) * smoothstep(0.35, 0.7, sat) * warm;
    c += spill * 0.5 * (1.0 - smoothstep(0.1, 0.6, luma(c)));
  }

  float l = luma(c);
  c = mix(c, c * c * (3.0 - 2.0 * c), 0.2);
  c += vec3(0.025, 0.01, -0.02) * smoothstep(0.45, 1.0, l) + vec3(-0.01, 0.0, 0.02) * (1.0 - smoothstep(0.0, 0.35, l));
  c = mix(vec3(luma(c)), c, 1.06);

  vec2 d = uv - 0.5;
  c *= 1.0 - smoothstep(0.12, 0.5, dot(d, d)) * 0.26;
  return clamp(c, 0.0, 1.0);
}

// Crisp: a light unsharp mask, a little more contrast and colour
vec3 lookCrisp(vec2 uv, vec3 c) {
  vec2 px = 1.0 / vec2(textureSize(screen, 0));
  vec3 blur = (texture(screen, uv + vec2(px.x, 0.0)).rgb + texture(screen, uv - vec2(px.x, 0.0)).rgb +
               texture(screen, uv + vec2(0.0, px.y)).rgb + texture(screen, uv - vec2(0.0, px.y)).rgb) * 0.25;
  c += (c - blur) * 0.45;
  c = (c - 0.5) * 1.06 + 0.5;
  c = mix(vec3(luma(c)), c, 1.12);
  return clamp(c, 0.0, 1.0);
}

void main() {
  frag = vec4(texture(screen, vertUv).rgb, 1.0f);

  if(!enableCrt) {
    if(sceneLook == 1) {
      frag.rgb = lookSoft(vertUv, frag.rgb);
    } else if(sceneLook == 2) {
      frag.rgb = lookCrisp(vertUv, frag.rgb);
    }
    return;
  }

  vec2 UV = vertUv;

  vec2 uv = warp(UV); // Warp the uv. uv will be used in most cases instead of UV to keep the warping
  vec2 text_uv = uv;
  vec2 roll_uv = vec2(0.0);
  float rollTime = roll ? time : 0.0;

  vec2 active_res = getActiveResolution(uv);

  // Pixelate the texture based on the given resolution.
  if(pixelate) {
    text_uv = (floor(uv * active_res) + 0.5) / active_res;
  }

  // Create the rolling effect. We need roll_line a bit later to make the noise effect.
  // That is why this runs if roll is true OR noise_opacity is over 0.
  float roll_line = 0.0;
  if(roll || noise_opacity > 0.0) {
    // Create the areas/lines where the texture will be distorted.
    roll_line = smoothstep(0.3, 0.9, sin(uv.y * roll_size - (rollTime * roll_speed) ) );
    // Create more lines of a different size and apply to the first set of lines. This creates a bit of variation.
    roll_line *= roll_line * smoothstep(0.3, 0.9, sin(uv.y * roll_size * roll_variation - (rollTime * roll_speed * roll_variation) ) );
    // Distort the UV where where the lines are
    roll_uv = vec2(( roll_line * distort_intensity * (1.-UV.x)), 0.0);
  }

  vec4 text;
  if(roll) {
    // If roll is true distort the texture with roll_uv. The texture is split up into RGB to
    // make some chromatic aberration. We apply the aberration to the red and green channels accorging to the aberration parameter
    // and intensify it a bit in the roll distortion.
    text.r = textureBilinear(screen, text_uv + roll_uv * 0.8 + vec2(aberration, 0.0) * .1).r;
    text.g = textureBilinear(screen, text_uv + roll_uv * 1.2 - vec2(aberration, 0.0) * .1 ).g;
    text.b = texture(screen, text_uv + roll_uv).b;
    text.a = 1.0;
  } else {
    // If roll is false only apply the aberration without any distorion. The aberration values are very small so the .1 is only
    // to make the slider in the Inspector less sensitive.
    text.r = textureBilinear(screen, text_uv + vec2(aberration, 0.0) * .1).r;
    text.g = textureBilinear(screen, text_uv - vec2(aberration, 0.0) * .1).g;
    text.b = texture(screen, text_uv).b;
    text.a = 1.0;
  }

  float r = text.r;
  float g = text.g;
  float b = text.b;

  uv = warp(UV);

  // CRT monitors don't have pixels but groups of red, green and blue dots or lines, called grille. We isolate the texture's color channels
  // and divide it up in 3 offsetted lines to show the red, green and blue colors next to each other, with a small black gap between.
  if(grille_opacity > 0.0) {
    float g_r = smoothstep(0.85, 0.95, abs(sin(uv.x * (resolution.x * 3.14159265))));
    float g_g = smoothstep(0.85, 0.95, abs(sin(1.05 + uv.x * (resolution.x * 3.14159265))));
    float g_b = smoothstep(0.85, 0.95, abs(sin(2.1 + uv.x * (resolution.x * 3.14159265))));

    // Apply the grille in linear color space (gamma-correct) to prevent perceptual brightness shifts
    float r_linear = pow(r, 2.2);
    float g_linear = pow(g, 2.2);
    float b_linear = pow(b, 2.2);

    float r_masked = mix(r_linear, r_linear * g_r, grille_opacity);
    float g_masked = mix(g_linear, g_linear * g_g, grille_opacity);
    float b_masked = mix(b_linear, b_linear * g_b, grille_opacity);

    r = pow(clamp(r_masked, 0.0, 1.0), 1.0 / 2.2);
    g = pow(clamp(g_masked, 0.0, 1.0), 1.0 / 2.2);
    b = pow(clamp(b_masked, 0.0, 1.0), 1.0 / 2.2);
  }

  // Apply the grille to the texture's color channels and apply Brightness. Since the grille and the scanlines (below) make the image very dark you
  // can compensate by increasing the brightness.
  text.r = clamp(r * brightness, 0.0, 1.0);
  text.g = clamp(g * brightness, 0.0, 1.0);
  text.b = clamp(b * brightness, 0.0, 1.0);

  // Scanlines are the horizontal lines that make up the image on a CRT monitor.
  // Here we are actual setting the black gap between each line, which I guess is not the right definition of the word, but you get the idea
  float scanlines = 0.5;
  if(scanlines_opacity > 0.0) {
    // Same technique as above, create lines with sine and applying it to the texture. Smoothstep to allow setting the line size.
    scanlines = smoothstep(scanlines_width, scanlines_width + 0.5, abs(sin(uv.y * (resolution.y * 3.14159265))));
    text.rgb = mix(text.rgb, text.rgb * vec3(scanlines), scanlines_opacity);
  }

  // Apply Bloom (glow bleeds through scanlines)
  if(bloom_intensity > 0.0) {
    vec2 native_res = vec2(textureSize(screen, 0));
    vec2 step = bloom_radius / native_res;
    vec3 blurred = vec3(0.0);
    blurred += sampleHighPass(screen, uv, vec2(-step.x, -step.y), bloom_threshold) * 1.0;
    blurred += sampleHighPass(screen, uv, vec2( 0.0,    -step.y), bloom_threshold) * 2.0;
    blurred += sampleHighPass(screen, uv, vec2( step.x,  -step.y), bloom_threshold) * 1.0;
    blurred += sampleHighPass(screen, uv, vec2(-step.x,  0.0),      bloom_threshold) * 2.0;
    blurred += sampleHighPass(screen, uv, vec2( 0.0,     0.0),      bloom_threshold) * 4.0;
    blurred += sampleHighPass(screen, uv, vec2( step.x,  0.0),      bloom_threshold) * 2.0;
    blurred += sampleHighPass(screen, uv, vec2(-step.x,  step.y), bloom_threshold) * 1.0;
    blurred += sampleHighPass(screen, uv, vec2( 0.0,     step.y), bloom_threshold) * 2.0;
    blurred += sampleHighPass(screen, uv, vec2( step.x,  step.y), bloom_threshold) * 1.0;
    blurred /= 16.0;

    vec3 bloom_color = blurred * 2.0 * bloom_intensity;
    text.rgb = text.rgb + bloom_color - text.rgb * bloom_color;
  }

  // Apply the banded noise.
  if(noise_opacity > 0.0) {
    // Generate a noise pattern that is very stretched horizontally, and animate it with noise_speed
    float noise = smoothstep(0.4, 0.5, noise(uv * vec2(2.0, 200.0) + vec2(10.0, (time * (noise_speed))) ) );

    // We use roll_line (set above) to define how big the noise should be vertically (multiplying cuts off all black parts).
    // We also add in some basic noise with random() to break up the noise pattern above. The noise is sized according to
    // the resolution value set in the inspector. If you don't like this look you can
    // change "ceil(uv * resolution) / resolution" to only "uv" to make it less pixelated. Or multiply resolution with som value
    // greater than 1.0 to make them smaller.
    roll_line *= noise * scanlines * clamp(random((ceil(uv * resolution) / resolution) + vec2(time * 0.8, 0.0)).x + 0.8, 0.0, 1.0);
    // Add it to the texture based on noise_opacity
    text.rgb = clamp(mix(text.rgb, text.rgb + roll_line, noise_opacity), vec3(0.0), vec3(1.0));
  }

  // Apply static noise by generating it over the whole screen in the same way as above
  if(static_noise_intensity > 0.0) {
    text.rgb += clamp(random((ceil(uv * resolution) / resolution) + fract(time)).x, 0.0, 1.0) * static_noise_intensity;
  }

  // Apply a black border to hide imperfections caused by the warping.
  // Also apply the vignette
  text.rgb *= border(uv);
  text.rgb *= vignette(uv);
  // Hides the black border and make that area transparent. Good if you want to add the the texture on top an image of a TV or monitor.
  if(clip_warp) {
    text.a = border(uv);
  }

  // Apply discoloration to get a VHS look (lower saturation and higher contrast)
  // You can play with the values below or expose them in the Inspector.
  float saturation = 0.5;
  float contrast = 1.2;
  if(discolor) {
    // Saturation
    vec3 greyscale = vec3(text.r + text.g + text.b) / 3.;
    text.rgb = mix(text.rgb, greyscale, saturation);

    // Contrast
    float midpoint = pow(0.5, 2.2);
    text.rgb = (text.rgb - vec3(midpoint)) * contrast + midpoint;
  }

  frag = text;
}
