#version 330 core

in vec2 tmdUv;
flat in float tmdControlA;
flat in float tmdControlB;
in vec4 tmdColour;
in vec2 tmdDepth;

#define controlA int(tmdControlA)
#define controlB int(tmdControlB)
#define vertUv tmdUv
#define vertTpage vec2(float(controlA >> 12 & 0xf) * 64.0, float(controlA >> 16 & 0x1) * 256.0)
#define vertClut vec2(float(controlB & 0x3f) * 16.0, float(controlB >> 6 & 0x1ff))
#define vertBpp (controlA >> 8 & 3)
#define vertColour tmdColour
#define vertFlags (controlA & 0xff)
#define translucency (controlA >> 10 & 3)
#define widthMultiplier (1.0 / float(1 << (2 - vertBpp)))
#define widthMask ((1 << (2 - vertBpp)) - 1)
#define indexShift (vertBpp + 2)
#define indexMask ((1 << ((vertBpp + 1) * 4)) - 1)
#define depth tmdDepth.x
#define depthOffset tmdDepth.y

layout(std140) uniform projectionInfo {
  float znear;
  float zfar;
  float zdiffInv;
  float projectionMode;
};

layout(std140) uniform scissor {
  float scissorX;
  float scissorY;
  float scissorW;
  float scissorH;
};

uniform vec3 recolour;
uniform vec2 uvOffset;
uniform float discardTranslucency;
uniform int tmdTranslucency;
uniform int ctmdFlags;
uniform sampler2D tex24;
uniform usampler2D tex15;

// HD stand-ins for scenery textures (HdVram): units 2-5, on only for draws that read the game's own VRAM
uniform int hdOn;
uniform usampler2D hdCells;
uniform usampler2D hdTable;
uniform sampler2D hdAtlas;
uniform usampler2D hdClut;

uint hdCell(int x, int y) {
  return texelFetch(hdTable, ivec2(x, y), 0).r;
}

vec3 hdTexel(vec2 tpage, vec2 clut, int bpp, vec2 uvf, uint pixel, int p, vec3 original) {
  int perWord = 1 << (2 - bpp);
  ivec2 vt = ivec2(tpage.x + uvf.x / float(perWord), tpage.y + uvf.y);
  if(vt.x < 0 || vt.y < 0 || vt.x >= 1024 || vt.y >= 512) {
    return original;
  }
  uint owner = texelFetch(hdCells, vt / 16, 0).r;
  if(owner == 0u) {
    return original;
  }
  int img = int(owner) - 1;
  int vx = int(hdCell(0, img));
  int vy = int(hdCell(1, img));
  if(int(hdCell(4, img)) != bpp || vt.x < vx || vt.y < vy || vt.x >= vx + int(hdCell(2, img)) || vt.y >= vy + int(hdCell(3, img))) {
    return original;
  }
  int first = int(hdCell(5, img));
  int count = int(hdCell(6, img));
  for(int k = 0; k < 32; k++) {
    if(k >= count) {
      break;
    }
    int e = first + k;
    if(bpp != 2 && (int(hdCell(0, e)) != int(clut.x) || int(hdCell(1, e)) != int(clut.y))) {
      continue;
    }
    vec2 origin = vec2(float(hdCell(2, e)), float(hdCell(3, e)));
    vec2 size = vec2(float(hdCell(4, e)), float(hdCell(5, e)));
    vec2 pixels = vec2(float(hdCell(6, e)), float(hdCell(7, e)));
    vec2 pix = vec2((tpage.x - float(vx)) * float(perWord) + uvf.x, tpage.y + uvf.y - float(vy));
    vec2 at = clamp(origin + pix / pixels * size, origin + 0.5, origin + size - 0.5);
    // Pack colours are 8-bit copies of 5-bit ones (x8): bring them to the shader's /31 scale
    vec3 hd = textureLod(hdAtlas, at / vec2(textureSize(hdAtlas, 0)), 0.0).rgb * (255.0 / 248.0);
    if(bpp != 2) {
      // The game changes palettes (darkening, flashes): follow the change on the HD colour
      uint orig = texelFetch(hdClut, ivec2(p, e - 64), 0).r;
      if((orig & 0x7fffu) != (pixel & 0x7fffu)) {
        vec3 o = vec3(float(orig & 31u), float(orig >> 5 & 31u), float(orig >> 10 & 31u)) / 31.0;
        vec3 n = vec3(float(pixel & 31u), float(pixel >> 5 & 31u), float(pixel >> 10 & 31u)) / 31.0;
        hd *= (n + 0.03) / (o + 0.03);
      }
    }
    return clamp(hd, 0.0, 1.0);
  }
  return original;
}

layout(location = 0) out vec4 outColour;

// Smooth battle stage scrolling between ticks (from Limitless Dragoon). Only the last vectors of the CLUT animations are used here: the first
// of those is the number of textures being scrolled in VRAM, the rest are their position, size (packed into one number) and how many rows
// they still have to go before they get to where they are now.
layout(std140) uniform clutAnimation {
  vec4[1024] clutAnimations;
};

const int TEXTURE_SCROLLS = 1013;

vec2 textureScroll(const vec2 texel) {
  int count = int(clutAnimations[TEXTURE_SCROLLS].x);

  if(vertBpp <= 1) {
    vec2 pos = vec2(vertTpage.x + texel.x * widthMultiplier, vertTpage.y + texel.y);

    for(int i = 1; i <= count; i++) {
      vec4 scroll = clutAnimations[TEXTURE_SCROLLS + i];
      vec2 size = vec2(floor(scroll.z / 1024.0), mod(scroll.z, 1024.0));

      if(all(greaterThanEqual(pos, scroll.xy)) && all(lessThan(pos, scroll.xy + size))) {
        // The region wraps around
        return vec2(0.0, scroll.y + mod(pos.y - scroll.y + scroll.w, size.y) - pos.y);
      }
    }
  }

  return vec2(0.0);
}

// Applies to everything that's offset below, including the HD lookups
#define uvOffset (uvOffset + textureScroll(vertUv))

void main() {
  // Older Intel iGPUs are buggy and don't implement scissoring properly, causing the Shirley fight to lock up when
  // she transforms into another character. This is a workaround and reimplements scissoring at the shader level.
  if(gl_FragCoord.x < scissorX || gl_FragCoord.x >= scissorX + scissorW || gl_FragCoord.y < scissorY || gl_FragCoord.y >= scissorY + scissorH) {
    discard;
  }

  // Linearize depth for perspective transforms so that we can render ortho models at specific depths
  if(projectionMode == 2) {
    gl_FragDepth = (depth - znear) * zdiffInv + depthOffset;
  } else {
    gl_FragDepth = gl_FragCoord.z;
  }

  bool ctmd = (ctmdFlags & 0x20) != 0;
  bool uniformLit = (ctmdFlags & 0x10) != 0;
  bool translucent = (vertFlags & 0x8) != 0 || (ctmdFlags & 0x2) != 0;
  bool textured = (vertFlags & 0x2) != 0;
  outColour = vertColour;

  int translucencyMode = translucency + 1;
  if(translucent && (!textured || uniformLit)) {
    translucencyMode = tmdTranslucency + 1;
  }

  // Textured
  if(textured) {
    vec4 texColour;
    if(vertBpp == 0 || vertBpp == 1) {
      // Calculate CLUT index
      ivec2 uv = ivec2(vertTpage.x + (vertUv.x + uvOffset.x) * widthMultiplier, vertTpage.y + vertUv.y + uvOffset.y);
      ivec4 indexVec = ivec4(texelFetch(tex15, uv, 0));
      int p = (indexVec.r >> ((int(vertTpage.x + vertUv.x) & widthMask) << indexShift)) & indexMask;

      // Pull actual pixel colour from CLUT
      uint pixel = texelFetch(tex15, ivec2(vertClut.x + p, vertClut.y), 0).r;
      texColour.a = float(pixel >> 15 & 0x1fu) / 31.0;
      texColour.b = float(pixel >> 10 & 0x1fu) / 31.0;
      texColour.g = float(pixel >>  5 & 0x1fu) / 31.0;
      texColour.r = float(pixel       & 0x1fu) / 31.0;
      if(hdOn != 0 && texColour.a + texColour.r + texColour.g + texColour.b != 0.0) {
        texColour.rgb = hdTexel(vertTpage, vertClut, vertBpp, vertUv + uvOffset, pixel, p, texColour.rgb);
      }
    } else if(vertBpp == 2) {
      ivec2 uv = ivec2(vertTpage.x + (vertUv.x + uvOffset.x), vertTpage.y + vertUv.y + uvOffset.y);
      uint pixel = texelFetch(tex15, uv, 0).r;
      texColour.a = float(pixel >> 15 & 0x1fu) / 31.0;
      texColour.b = float(pixel >> 10 & 0x1fu) / 31.0;
      texColour.g = float(pixel >>  5 & 0x1fu) / 31.0;
      texColour.r = float(pixel       & 0x1fu) / 31.0;
      if(hdOn != 0 && texColour.a + texColour.r + texColour.g + texColour.b != 0.0) {
        texColour.rgb = hdTexel(vertTpage, vertClut, 2, vertUv + uvOffset, pixel, 0, texColour.rgb);
      }
    } else {
      texColour = texture(tex24, vertUv + uvOffset);
    }

    // Discard if (0, 0, 0)
    if(texColour.a == 0 && texColour.r == 0 && texColour.g == 0 && texColour.b == 0) {
      discard;
    }

    // If translucent primitive and texture pixel translucency bit is set, pixel is translucent so we defer rendering
    if(discardTranslucency == 1 && translucent && texColour.a != 0 || discardTranslucency == 2 && (!translucent || texColour.a == 0)) {
      discard;
    }

    outColour = clamp(outColour * texColour, 0.0, 1.0);
  } else {
    // Untextured translucent primitives don't have a translucency bit so we always discard during the appropriate discard modes
    if(discardTranslucency == 1 && translucent || discardTranslucency == 2 && !translucent) {
      discard;
    }
  }

  outColour.rgb *= recolour;

  if(translucent && translucencyMode == 1) { // (B+F)/2 translucency
    outColour.a = 0.5;
  } else {
    outColour.a = 1.0;
  }
}
