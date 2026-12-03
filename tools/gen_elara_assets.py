#!/usr/bin/env python3
"""
Generates all original pixel-art assets for the standalone Minecraft Companion mod 'Elara':
  1. Form 1 Skin (elara.png) — based on uploaded template (img2) styled faithfully after ref art (img1):
     cloud-white & ice-blue wavy hair, golden star hairpin, daisy side-bun + sky-blue ribbons,
     off-shoulder white/sky-blue ruffled dress with gold star bows, left-leg garter, frilled socks & shoes.
  2. Form 2 Skin (elara_astral.png) — Celestial Starlight Awakening form (midnight sapphire & gold constellations).
  3. Original 32x32 pixel-art items: starbell_staff.png, astral_locket.png, star_beacon.png.
  4. Original 16x16 block textures: starlight_block.png & starlight_block_core.png.
  5. 64x64 mod icon (icon.png) + Blockbench .bbmodel project files + visual verification sheet.
"""
import base64
import io
import json
import math
import os
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TEMPLATE_PATH = r"C:/Users/Administrator/.gemini/antigravity/brain/0c8323b3-eb5d-4bd0-952f-a39c722e850d/.user_uploaded/media_1796290449927_c7226261.png"

ASSETS = os.path.join(ROOT, "src/main/resources/assets/elara")
ENTITY_DIR = os.path.join(ASSETS, "textures/entity")
ITEM_DIR = os.path.join(ASSETS, "textures/item")
BLOCK_DIR = os.path.join(ASSETS, "textures/block")
OUT_DIR = os.path.join(ROOT, "tools/out")
BB_DIR = os.path.join(ROOT, "tools/models")
for d in (ENTITY_DIR, ITEM_DIR, BLOCK_DIR, OUT_DIR, BB_DIR):
    os.makedirs(d, exist_ok=True)


def clamp(v, lo=0, hi=255):
    return max(lo, min(hi, int(round(v))))


def lerp(a, b, t):
    return a + (b - a) * t


def lerp_rgb(c1, c2, t):
    t = max(0.0, min(1.0, t))
    return (clamp(lerp(c1[0], c2[0], t)),
            clamp(lerp(c1[1], c2[1], t)),
            clamp(lerp(c1[2], c2[2], t)))


def sample_ramp(stops, t):
    t = max(0.0, min(1.0, t))
    for i in range(len(stops) - 1):
        t0, c0 = stops[i]
        t1, c1 = stops[i + 1]
        if t <= t1:
            local = 0.0 if t1 == t0 else (t - t0) / (t1 - t0)
            return lerp_rgb(c0, c1, local)
    return stops[-1][1]


def lum(r, g, b):
    return (0.299 * r + 0.587 * g + 0.114 * b) / 255.0


# --- Palette Ramps ---
# Form 1 Hair: cloud-white highlights -> pale silver-ice-blue -> soft periwinkle shadow (matching img1!)
F1_HAIR_RAMP = [
    (0.00, (108, 134, 186)),
    (0.32, (148, 178, 228)),
    (0.58, (188, 212, 248)),
    (0.80, (220, 234, 255)),
    (1.00, (246, 250, 255)),
]

# Form 2 Hair: luminous astral pearl-white -> celestial sapphire -> deep twilight indigo
F2_HAIR_RAMP = [
    (0.00, (32, 48, 108)),
    (0.30, (66, 98, 178)),
    (0.58, (118, 158, 232)),
    (0.82, (186, 214, 252)),
    (1.00, (244, 248, 255)),
]

SKIN_LIGHT  = (255, 243, 240, 255)
SKIN_MID    = (252, 231, 226, 255)
SKIN_SHADE  = (242, 212, 210, 255)
SKIN_BLUSH  = (255, 212, 220, 255)

WHITE_PURE  = (255, 255, 255, 255)
WHITE_SOFT  = (238, 245, 254, 255)
WHITE_SHADE = (206, 222, 244, 255)

SKY_LIGHT   = (176, 214, 255, 255)
SKY_MID     = (124, 178, 246, 255)
SKY_DEEP    = (84, 134, 214, 255)

GOLD_BRIGHT = (255, 236, 152, 255)
GOLD_MID    = (244, 202, 98, 255)
GOLD_SHADE  = (204, 154, 62, 255)

# Form 2 Celestial Midnight Sapphire Dress Colors (refined sleek champagne-gold & sapphire filigree)
ASTRAL_DARK   = (18, 26, 62, 255)
ASTRAL_MID    = (34, 52, 110, 255)
ASTRAL_LIGHT  = (62, 92, 164, 255)
ASTRAL_GLOW   = (146, 212, 255, 255)
ASTRAL_GOLD   = (244, 220, 152, 255)
ASTRAL_GOLD_S = (186, 158, 96, 255)


def remap_template_hair(r, g, b, ramp, brighten=0.0):
    l = lum(r, g, b)
    # Template hair lum sits roughly in [0.42 .. 0.90]
    t = max(0.0, min(1.0, (l - 0.36) / 0.54 + brighten))
    return sample_ramp(ramp, t)


def fill_rect(px, x0, y0, w, h, col):
    for y in range(y0, y0 + h):
        for x in range(x0, x0 + w):
            px[x, y] = col


def build_elara_form1(tmpl: Image.Image) -> Image.Image:
    """Build Elara Form 1 (Dawnstar / 晨星形态) 64x64 Slim skin from img2 template + img1 design."""
    out = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    tp = tmpl.load()
    op = out.load()

    # 1) HEAD BASE (0..31, 0..15) & HAT OVERLAY (32..63, 0..15) — preserve img2's crisp hair flow!
    for y in range(16):
        for x in range(64):
            r, g, b, a = tp[x, y]
            if a == 0:
                continue
            # Face skin check in head front (8..15, 8..15)
            in_face = (8 <= x <= 15 and 8 <= y <= 15)
            if in_face and y >= 13 and r > 225 and g > 195:
                op[x, y] = SKIN_LIGHT if l_val(r, g, b) > 0.88 else SKIN_MID
            else:
                # Subtle sky-blue tint toward lower tips for img1's ice-blue wavy gradient
                tip_shift = -0.10 if (y >= 13) else (0.08 if y <= 9 else 0.0)
                nr, ng, nb = remap_template_hair(r, g, b, F1_HAIR_RAMP, tip_shift)
                op[x, y] = (nr, ng, nb, a)

    # Refine Face (x=8..15, y=8..15): Image 1's luminous sky-blue anime eyes + warm smile/blush!
    # Clean forehead/cheek skin under bangs
    for y in (13, 14, 15):
        for x in range(9, 15):
            op[x, y] = SKIN_LIGHT if y == 15 else SKIN_MID
    # Soft rosy cheek blush
    op[9, 15] = SKIN_BLUSH
    op[14, 15] = SKIN_BLUSH
    # Cute upper eyelashes (soft slate-sapphire, gentle and bright like img1!)
    for ex in (9, 10, 13, 14):
        op[ex, 12] = (92, 114, 156, 255)
    # Eyes (y=13..14): clear sky-blue sapphire gradient with crisp white starlight catchlight
    op[8, 13]  = (146, 174, 224, 255)   # hair framing face left
    op[15, 13] = (146, 174, 224, 255)   # hair framing face right
    op[9, 13]  = (124, 174, 242, 255)   # outer sky-blue iris
    op[10, 13] = (72, 116, 206, 255)    # sapphire pupil
    op[9, 14]  = (244, 250, 255, 255)   # crisp white sclera/catchlight
    op[10, 14] = (158, 208, 255, 255)   # luminous ice-blue lower iris
    op[13, 13] = (72, 116, 206, 255)    # sapphire pupil
    op[14, 13] = (124, 174, 242, 255)   # outer sky-blue iris
    op[13, 14] = (158, 208, 255, 255)   # luminous ice-blue lower iris
    op[14, 14] = (244, 250, 255, 255)   # crisp white sclera/catchlight

    # Image 1 iconic hair accessories on HAT OVERLAY:
    # Golden star hairpin on right bangs (viewer's left: x=41, y=10..11)
    op[41, 10] = GOLD_BRIGHT
    op[41, 11] = GOLD_MID
    # Left-side white daisy flower + sky-blue ribbon bow (viewer's right: x=46..47 front & x=48..52 left side of hat)
    op[46, 8]  = WHITE_PURE
    op[47, 8]  = GOLD_BRIGHT  # daisy center
    op[47, 9]  = WHITE_PURE
    op[46, 9]  = SKY_MID      # ribbon knot
    op[47, 10] = SKY_LIGHT    # trailing ribbon
    # Left side of hat (x=48..55, y=8..15): side bun + daisy + sky-blue ribbon tails
    op[49, 9]  = WHITE_PURE
    op[50, 9]  = GOLD_BRIGHT
    op[51, 9]  = WHITE_PURE
    op[50, 8]  = WHITE_PURE
    op[50, 10] = SKY_MID
    op[49, 11] = SKY_LIGHT
    op[51, 11] = SKY_MID
    op[49, 12] = SKY_MID
    op[51, 12] = SKY_LIGHT

    # 2) BODY BASE (16..39, 16..31) — Off-shoulder White & Sky-Blue Idol Dress + Back Long Wavy Hair!
    # Start with template's back hair preserved on back (x=32..39, y=20..31)
    for y in range(16, 32):
        for x in range(16, 40):
            r, g, b, a = tp[x, y]
            if a == 0:
                continue
            if 32 <= x < 40 and 20 <= y <= 31:
                # Long wavy ice-blue hair flowing down back (deeper sky-blue near bottom tips!)
                tip_shift = -0.14 * ((y - 20) / 11.0)
                nr, ng, nb = remap_template_hair(r, g, b, F1_HAIR_RAMP, tip_shift)
                op[x, y] = (nr, ng, nb, a)
            else:
                op[x, y] = WHITE_SOFT

    # Body top (x=20..27, y=16..19): neck skin & shoulder tops
    fill_rect(op, 20, 16, 8, 4, SKIN_MID)
    # Body bottom (x=28..35, y=16..19): white skirt underside
    fill_rect(op, 28, 16, 8, 4, WHITE_SHADE)

    # Body Front (x=20..27, y=20..31):
    # y=20..21: collarbone skin + cute sky-blue lace choker + sapphire pendant
    for x in range(20, 28):
        op[x, 20] = SKIN_LIGHT if 22 <= x <= 25 else SKIN_MID
        op[x, 21] = SKIN_MID
    op[22, 20] = SKY_LIGHT; op[23, 20] = SKY_MID; op[24, 20] = SKY_MID; op[25, 20] = SKY_LIGHT
    op[23, 21] = SKY_DEEP;  op[24, 21] = GOLD_BRIGHT  # tiny pendant gem
    # Thin white shoulder straps
    op[21, 20] = WHITE_PURE; op[26, 20] = WHITE_PURE
    op[21, 21] = WHITE_PURE; op[26, 21] = WHITE_PURE
    # y=22..26: White sweetheart corset bodice with sky-blue top ruffle + chest bow + gold star
    for y in range(22, 27):
        for x in range(20, 28):
            edge = (x == 20 or x == 27)
            op[x, y] = WHITE_SHADE if edge else (WHITE_PURE if 22 <= x <= 25 else WHITE_SOFT)
    # Top sky-blue ruffle trim
    for x in range(20, 28):
        op[x, 22] = SKY_LIGHT if (x % 2 == 0) else WHITE_PURE
    # Chest sky-blue bow with golden star center
    op[22, 23] = SKY_MID; op[23, 23] = GOLD_BRIGHT; op[24, 23] = GOLD_MID; op[25, 23] = SKY_MID
    op[22, 24] = SKY_LIGHT; op[23, 24] = WHITE_SHADE; op[24, 24] = WHITE_SHADE; op[25, 24] = SKY_LIGHT
    # Corset lacing down center (y=25..26)
    op[23, 25] = SKY_LIGHT; op[24, 25] = WHITE_SHADE
    op[23, 26] = WHITE_SHADE; op[24, 26] = SKY_LIGHT
    # y=27..31: Flared layered white & sky-blue ruffled skirt + gold trim!
    for x in range(20, 28):
        op[x, 27] = GOLD_MID if (x in (22, 25)) else (SKY_MID if x in (23, 24) else WHITE_PURE)
        op[x, 28] = SKY_LIGHT if x in (23, 24) else (WHITE_PURE if x in (21, 26) else WHITE_SOFT)
        op[x, 29] = WHITE_PURE if (x % 2 == 0) else WHITE_SOFT
        op[x, 30] = SKY_LIGHT if (x in (20, 23, 24, 27)) else WHITE_PURE
        op[x, 31] = WHITE_SHADE if (x % 2 == 1) else SKY_LIGHT
    # Two iconic sky-blue hip bows with gold star pins on front skirt (y=28..29)
    op[20, 28] = SKY_MID; op[21, 28] = GOLD_BRIGHT; op[26, 28] = GOLD_BRIGHT; op[27, 28] = SKY_MID
    op[20, 29] = SKY_LIGHT; op[27, 29] = SKY_LIGHT

    # Body Left & Right sides (x=16..19 and x=28..31, y=20..31): clean dress wrap + sky-blue ribbon tails
    for sx_base in (16, 28):
        for y in range(20, 32):
            for dx in range(4):
                x = sx_base + dx
                if y <= 21:
                    op[x, y] = SKIN_MID
                elif y == 22:
                    op[x, y] = SKY_LIGHT
                elif y <= 27:
                    op[x, y] = WHITE_SOFT if dx in (1, 2) else WHITE_SHADE
                elif y <= 29:
                    op[x, y] = SKY_MID if dx in (1, 2) else WHITE_PURE
                else:
                    op[x, y] = SKY_LIGHT if dx in (1, 2) else WHITE_SOFT

    # Jacket Overlay (16..39, 32..47): soft 3D depth for front hair locks, chest ribbon, skirt ruffles & back hair tips!
    # Front jacket (x=20..27, y=36..47): wispy front hair locks on outer edges + skirt bow depth
    for y in range(36, 42):
        op[20, y] = (196, 218, 250, 255)
        op[27, y] = (196, 218, 250, 255)
    op[20, 42] = (164, 194, 242, 255); op[27, 42] = (164, 194, 242, 255)
    # 3D chest bow highlight & skirt ruffle trim on jacket layer
    op[23, 39] = GOLD_BRIGHT; op[24, 39] = GOLD_MID
    op[21, 44] = SKY_MID; op[26, 44] = SKY_MID
    for x in range(20, 28):
        op[x, 47] = WHITE_PURE if (x % 2 == 0) else SKY_LIGHT
    # Back jacket (x=32..39, y=44..47): floating sky-blue back ribbon tails with golden star tips!
    op[33, 45] = SKY_MID; op[38, 45] = SKY_MID
    op[33, 46] = SKY_LIGHT; op[38, 46] = SKY_LIGHT
    op[33, 47] = GOLD_BRIGHT; op[38, 47] = GOLD_BRIGHT

    # 3) SLIM ARMS (3px wide!): Right Arm (40..53, 16..31) & Left Arm (32..45, 48..63)
    def paint_slim_arm(ax0, ay0):
        # Top cap (ax0+4..ax0+6, ay0..ay0+3): bare shoulder skin
        fill_rect(op, ax0 + 4, ay0, 3, 4, SKIN_LIGHT)
        # Bottom cap (ax0+7..ax0+9, ay0..ay0+3): hand
        fill_rect(op, ax0 + 7, ay0, 3, 4, SKIN_MID)
        # 4 faces around arm (x=ax0..ax0+13, y=ay0+4..ay0+15)
        for dy in range(12):
            y = ay0 + 4 + dy
            for dx in range(14):
                x = ax0 + dx
                if dy <= 1:
                    # Bare off-shoulder skin
                    op[x, y] = SKIN_LIGHT if dy == 0 else SKIN_MID
                elif dy == 2:
                    # Off-shoulder sky-blue lace ruffle band
                    op[x, y] = SKY_LIGHT if (dx % 2 == 0) else WHITE_PURE
                elif dy == 3:
                    # White puffed upper sleeve
                    op[x, y] = WHITE_PURE
                elif dy == 4:
                    # Sky-blue ribbon gather on sleeve
                    op[x, y] = SKY_MID if (dx % 2 == 1) else SKY_LIGHT
                elif dy <= 8:
                    # Flowing pure white bell sleeve
                    op[x, y] = WHITE_PURE if (dx % 3 != 0) else WHITE_SOFT
                elif dy == 9:
                    # Wrist sky-blue ribbon bow & gold star accent
                    op[x, y] = GOLD_BRIGHT if dx in (5, 11) else SKY_MID
                elif dy == 10:
                    # White lace cuff edge
                    op[x, y] = WHITE_SOFT if (dx % 2 == 0) else SKY_LIGHT
                else:
                    # Fair hand
                    op[x, y] = SKIN_LIGHT if (dx % 2 == 0) else SKIN_MID

    paint_slim_arm(40, 16)  # Right arm
    paint_slim_arm(32, 48)  # Left arm

    # Sleeve overlays: soft bell-sleeve cuff flare on Right Sleeve (40..53, 32..47) & Left Sleeve (48..61, 48..63)
    for (sx0, sy0) in ((40, 32), (48, 48)):
        for dx in range(14):
            op[sx0 + dx, sy0 + 6]  = WHITE_PURE if (dx % 2 == 0) else SKY_LIGHT
            op[sx0 + dx, sy0 + 13] = SKY_LIGHT if (dx % 2 == 0) else WHITE_PURE

    # 4) LEGS: Right Leg (0..15, 16..31) & Left Leg (16..31, 48..63)
    def paint_leg(lx0, ly0, has_garter=False):
        fill_rect(op, lx0 + 4, ly0, 4, 4, WHITE_SOFT)    # hip top
        fill_rect(op, lx0 + 8, ly0, 4, 4, SKY_MID)       # shoe sole bottom
        for dy in range(12):
            y = ly0 + 4 + dy
            for dx in range(16):
                x = lx0 + dx
                if dy == 0:
                    # Tiered white skirt hem
                    op[x, y] = WHITE_PURE if (dx % 2 == 0) else WHITE_SOFT
                elif dy == 1:
                    # Sky-blue lace under-ruffle
                    op[x, y] = SKY_LIGHT if (dx % 2 == 0) else WHITE_SHADE
                elif dy <= 6:
                    # Fair bare legs (subtle side shading at edges of each 4px face)
                    face_x = dx % 4
                    op[x, y] = SKIN_LIGHT if face_x in (1, 2) else SKIN_MID
                    # Iconic asymmetric sky-blue frilled thigh garter on left leg (dy=3..4)!
                    if has_garter and dy == 3:
                        op[x, y] = GOLD_BRIGHT if dx in (5, 6) else SKY_MID
                    elif has_garter and dy == 4:
                        op[x, y] = SKY_LIGHT if (dx % 2 == 0) else WHITE_PURE
                elif dy == 7:
                    # White frilled ankle sock cuff + blue ribbon
                    op[x, y] = SKY_MID if dx in (5, 6, 13, 14) else WHITE_PURE
                elif dy == 8:
                    # White ankle sock
                    op[x, y] = WHITE_SOFT if (dx % 4 in (0, 3)) else WHITE_PURE
                elif dy == 9:
                    # Platform Mary Jane strap + sky-blue bow & gold star on front (dx=4..7)!
                    if dx in (5, 6):
                        op[x, y] = GOLD_BRIGHT
                    elif dx in (4, 7):
                        op[x, y] = SKY_MID
                    else:
                        op[x, y] = SKY_LIGHT
                elif dy == 10:
                    # Pure white Mary Jane shoe body
                    op[x, y] = WHITE_PURE if (dx % 4 in (1, 2)) else WHITE_SOFT
                else:
                    # Sky-blue platform sole!
                    op[x, y] = SKY_MID if (dx % 4 in (1, 2)) else SKY_DEEP

    paint_leg(0, 16, has_garter=False)   # Right leg
    paint_leg(16, 48, has_garter=True)   # Left leg (matches img1's left-thigh garter!)

    # Pants overlays (Right Pants 0..15, 32..47; Left Pants 0..15, 48..63): ankle sock frills + left garter 3D ribbon!
    for dx in range(16):
        op[dx, 32 + 11] = WHITE_PURE if (dx % 2 == 0) else SKY_LIGHT   # right sock frill
        op[dx, 48 + 11] = WHITE_PURE if (dx % 2 == 0) else SKY_LIGHT   # left sock frill
        op[dx, 48 + 7]  = GOLD_BRIGHT if dx == 5 else (SKY_LIGHT if dx % 2 == 0 else WHITE_PURE)  # left garter 3D

    return out


def l_val(r, g, b):
    return (0.299 * r + 0.587 * g + 0.114 * b) / 255.0


def build_elara_form2(tmpl: Image.Image, form1: Image.Image) -> Image.Image:
    """
    Build Elara Form 2 (星穹觉醒 · Astral Sovereign Form):
    Radiant starlight-white to celestial-sapphire hair, glowing sapphire-gold starlight eyes,
    midnight-sapphire & brilliant white-gold constellation gown, starry cyan-gold ribbon trim,
    and astral sapphire stockings/boots. 100% original Elara Starlight theme!
    """
    out = form1.copy()
    tp = tmpl.load()
    op = out.load()

    # 1) Hair (Head + Hat + Back Hair): luminous white-silver crown -> radiant celestial sapphire tips
    for y in range(16):
        for x in range(64):
            r, g, b, a = tp[x, y]
            if a == 0:
                continue
            in_face = (8 <= x <= 15 and 8 <= y <= 15)
            if in_face and y >= 12:
                continue  # keep face & refine eyes below
            tip_shift = -0.22 if y >= 12 else (0.14 if y <= 9 else 0.0)
            nr, ng, nb = remap_template_hair(r, g, b, F2_HAIR_RAMP, tip_shift)
            op[x, y] = (nr, ng, nb, a)

    # Radiant celestial hairpins & golden crown glints on hat
    op[41, 10] = ASTRAL_GOLD; op[41, 11] = ASTRAL_GLOW
    op[46, 8]  = ASTRAL_GOLD; op[47, 8]  = WHITE_PURE; op[47, 9] = ASTRAL_GLOW
    op[46, 9]  = ASTRAL_MID;  op[47, 10] = ASTRAL_GOLD
    op[50, 8]  = ASTRAL_GOLD; op[49, 9]  = WHITE_PURE; op[50, 9] = ASTRAL_GOLD; op[51, 9] = WHITE_PURE
    op[50, 10] = ASTRAL_GLOW; op[49, 11] = ASTRAL_MID; op[51, 11] = ASTRAL_GOLD

    # Glowing Celestial Sapphire-Gold Starlight Eyes!
    for ex in (9, 10, 13, 14):
        op[ex, 12] = (34, 48, 102, 255)
    op[8, 13]  = (66, 98, 178, 255)
    op[15, 13] = (66, 98, 178, 255)
    op[9, 13]  = (78, 152, 248, 255)
    op[10, 13] = (28, 46, 128, 255)
    op[9, 14]  = (255, 248, 224, 255)   # star-white catchlight
    op[10, 14] = (255, 218, 118, 255)   # glowing golden starlight lower iris!
    op[13, 13] = (28, 46, 128, 255)
    op[14, 13] = (78, 152, 248, 255)
    op[13, 14] = (255, 218, 118, 255)   # glowing golden starlight lower iris!
    op[14, 14] = (255, 248, 224, 255)

    # Back hair (x=32..39, y=20..31): radiant celestial sapphire flowing down back with gold starlight specks
    for y in range(20, 32):
        for x in range(32, 40):
            r, g, b, a = tp[x, y]
            if a == 0:
                continue
            tip_shift = -0.26 * ((y - 20) / 11.0)
            nr, ng, nb = remap_template_hair(r, g, b, F2_HAIR_RAMP, tip_shift)
            op[x, y] = (nr, ng, nb, a)
    op[34, 28] = ASTRAL_GOLD; op[37, 30] = ASTRAL_GLOW

    # 2) Midnight-Sapphire & Gold Celestial Gown (Body base + Jacket)
    # Choker turns gold & glowing cyan star gem
    op[22, 20] = ASTRAL_GOLD; op[23, 20] = ASTRAL_MID; op[24, 20] = ASTRAL_MID; op[25, 20] = ASTRAL_GOLD
    op[23, 21] = ASTRAL_GLOW; op[24, 21] = ASTRAL_GOLD
    op[21, 20] = ASTRAL_GOLD; op[26, 20] = ASTRAL_GOLD
    op[21, 21] = ASTRAL_GOLD; op[26, 21] = ASTRAL_GOLD

    for y in range(22, 32):
        for x in range(20, 28):
            if y == 22:
                op[x, y] = ASTRAL_GOLD if (x % 2 == 0) else ASTRAL_GLOW
            elif y <= 26:
                edge = (x in (20, 27))
                op[x, y] = ASTRAL_DARK if edge else (ASTRAL_MID if x in (21, 26) else ASTRAL_LIGHT)
            elif y <= 29:
                op[x, y] = ASTRAL_DARK if x in (20, 27) else (ASTRAL_MID if x in (21, 22, 25, 26) else ASTRAL_LIGHT)
            else:
                op[x, y] = ASTRAL_GOLD if x in (21, 26) else (ASTRAL_GLOW if x in (23, 24) else ASTRAL_DARK)
    # Radiant Star Crest & Gold Ribbons on bodice front
    op[22, 23] = ASTRAL_GLOW; op[23, 23] = ASTRAL_GOLD; op[24, 23] = WHITE_PURE; op[25, 23] = ASTRAL_GLOW
    op[23, 24] = ASTRAL_GLOW; op[24, 24] = ASTRAL_GOLD
    op[23, 25] = ASTRAL_GOLD; op[24, 26] = ASTRAL_GLOW
    op[20, 28] = ASTRAL_GLOW; op[21, 28] = ASTRAL_GOLD; op[26, 28] = ASTRAL_GOLD; op[27, 28] = ASTRAL_GLOW
    op[23, 28] = WHITE_PURE;  op[24, 28] = ASTRAL_GOLD

    # Body sides
    for sx_base in (16, 28):
        for y in range(22, 32):
            for dx in range(4):
                op[sx_base + dx, y] = ASTRAL_GOLD if y in (22, 31) and dx in (1, 2) else (ASTRAL_MID if dx in (1, 2) else ASTRAL_DARK)

    # Jacket Overlay (3D gold star trim & cyan-sapphire trailing ribbons)
    for y in range(36, 43):
        op[20, y] = (108, 152, 232, 255)
        op[27, y] = (108, 152, 232, 255)
    op[23, 39] = ASTRAL_GOLD; op[24, 39] = WHITE_PURE
    op[21, 44] = ASTRAL_GOLD; op[26, 44] = ASTRAL_GOLD
    for x in range(20, 28):
        op[x, 47] = ASTRAL_GOLD if (x % 2 == 0) else ASTRAL_GLOW
    op[33, 45] = ASTRAL_GLOW; op[38, 45] = ASTRAL_GLOW
    op[33, 46] = ASTRAL_GOLD; op[38, 46] = ASTRAL_GOLD
    op[33, 47] = WHITE_PURE;  op[38, 47] = WHITE_PURE

    # 3) Astral Sleeves (deep sapphire sleeves with luminous cyan-gold cuffs & fingerless starlight gloves!)
    for (ax0, ay0) in ((40, 16), (32, 48)):
        for dy in range(2, 12):
            y = ay0 + 4 + dy
            for dx in range(14):
                x = ax0 + dx
                if dy == 2:
                    op[x, y] = ASTRAL_GOLD if (dx % 2 == 0) else ASTRAL_GLOW
                elif dy <= 8:
                    op[x, y] = ASTRAL_MID if (dx % 3 != 0) else ASTRAL_DARK
                elif dy == 9:
                    op[x, y] = WHITE_PURE if dx in (5, 11) else ASTRAL_GOLD
                elif dy == 10:
                    op[x, y] = ASTRAL_GLOW if (dx % 2 == 0) else ASTRAL_MID
                else:
                    op[x, y] = ASTRAL_DARK if (dx % 2 == 0) else ASTRAL_MID
        fill_rect(op, ax0 + 7, ay0, 3, 4, ASTRAL_DARK)
    for (sx0, sy0) in ((40, 32), (48, 48)):
        for dx in range(14):
            op[sx0 + dx, sy0 + 6]  = ASTRAL_GOLD if (dx % 2 == 0) else ASTRAL_GLOW
            op[sx0 + dx, sy0 + 13] = ASTRAL_GLOW if (dx % 2 == 0) else ASTRAL_GOLD

    # 4) Astral Starry Stockings & Celestial Sapphire-Gold Boots!
    for (lx0, ly0, is_left) in ((0, 16, False), (16, 48, True)):
        fill_rect(op, lx0 + 8, ly0, 4, 4, ASTRAL_DARK)
        for dy in range(12):
            y = ly0 + 4 + dy
            for dx in range(16):
                x = lx0 + dx
                if dy == 0:
                    op[x, y] = ASTRAL_MID if (dx % 2 == 0) else ASTRAL_DARK
                elif dy == 1:
                    op[x, y] = ASTRAL_GOLD_S if (dx % 2 == 0) else ASTRAL_MID
                elif dy <= 3:
                    # Clean porcelain upper thigh contrast!
                    op[x, y] = SKIN_LIGHT if (dx % 4 in (1, 2)) else SKIN_MID
                elif dy == 4:
                    # Sleek sapphire & fine gold lace stocking top
                    op[x, y] = ASTRAL_GOLD_S if (dx % 4 in (1, 2)) else ASTRAL_DARK
                elif dy <= 8:
                    # Midnight starry-sapphire thigh-high stockings
                    op[x, y] = ASTRAL_MID if (dx % 4 in (1, 2)) else ASTRAL_DARK
                elif dy == 9:
                    op[x, y] = ASTRAL_GOLD if dx in (5, 6, 13, 14) else ASTRAL_MID
                elif dy == 10:
                    op[x, y] = ASTRAL_MID if (dx % 4 in (1, 2)) else ASTRAL_DARK
                else:
                    op[x, y] = ASTRAL_DARK
        # Delicate starlight pinpoints on stockings
        op[lx0 + 5, ly0 + 10] = ASTRAL_GOLD
        op[lx0 + 6, ly0 + 11] = ASTRAL_GLOW
        op[lx0 + 13, ly0 + 10] = ASTRAL_GLOW

    for dx in range(16):
        op[dx, 32 + 11] = ASTRAL_GOLD_S if (dx % 2 == 0) else (0, 0, 0, 0)
        op[dx, 48 + 11] = ASTRAL_GOLD_S if (dx % 2 == 0) else (0, 0, 0, 0)
        op[dx, 48 + 7]  = (0, 0, 0, 0)

    return out


# --- Original 32x32 Pixel-Art Weapons, Items, & 16x16 Blocks ---

def draw_starbell_staff() -> Image.Image:
    """32x32 pixel-art Starbell Scepter (星铃法杖): white-gold crescent, glowing ice-blue star gem, trailing sky-blue ribbon."""
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    px = img.load()

    def put(x, y, c):
        if 0 <= x < 32 and 0 <= y < 32:
            px[x, y] = c

    outline = (58, 78, 128, 255)
    # Diagonal shaft from bottom-left (4,27) to upper-right (20,11)
    for i in range(18):
        x = 4 + i
        y = 27 - i
        put(x, y, WHITE_PURE if i % 3 != 0 else WHITE_SOFT)
        put(x + 1, y, WHITE_SHADE)
        put(x, y + 1, SKY_LIGHT)
        if i in (0, 1, 15, 16):
            put(x, y, GOLD_BRIGHT)
            put(x + 1, y, GOLD_MID)

    # Bottom golden star pommel
    for dx, dy, c in [(-1, 1, GOLD_MID), (0, 2, GOLD_BRIGHT), (1, 1, GOLD_SHADE), (0, 0, WHITE_PURE)]:
        put(3 + dx, 27 + dy, c)

    # Golden Crescent Crown around top-right (center ~ 23, 8)
    cx, cy = 23.0, 8.0
    for y in range(1, 17):
        for x in range(15, 31):
            dist = math.hypot(x - cx, y - cy)
            ang = math.atan2(y - cy, x - cx)
            # Open crescent facing upper-left/right
            if 4.6 <= dist <= 6.8 and not (-2.6 < ang < -1.2):
                col = GOLD_BRIGHT if (dist < 5.7) else GOLD_MID
                if dist > 6.3:
                    col = GOLD_SHADE
                put(x, y, col)

    # Glowing 4-Point Ice-Blue Sapphire Star Gem inside crescent (center 23, 8)
    for dx in range(-3, 4):
        for dy in range(-3, 4):
            d = abs(dx) + abs(dy)
            if d == 0:
                put(23 + dx, 8 + dy, WHITE_PURE)
            elif d == 1:
                put(23 + dx, 8 + dy, (192, 236, 255, 255))
            elif d == 2:
                put(23 + dx, 8 + dy, SKY_MID)
            elif d == 3 and (dx == 0 or dy == 0):
                put(23 + dx, 8 + dy, SKY_LIGHT)

    # Cute fluttering Sky-Blue Ribbon & Little Gold Bell hanging from collar (19, 13 -> 25, 25)
    ribbon_pts = [(19,14),(20,15),(21,16),(21,17),(22,18),(22,19),(23,20),(24,21),(24,22),(25,23)]
    for idx, (rx, ry) in enumerate(ribbon_pts):
        put(rx, ry, SKY_LIGHT if idx % 2 == 0 else SKY_MID)
        put(rx + 1, ry, SKY_DEEP if idx % 3 == 0 else SKY_MID)
        if idx == len(ribbon_pts) - 1:
            put(rx, ry + 1, GOLD_BRIGHT)
            put(rx + 1, ry + 1, GOLD_MID)
    # Little gold star bell at collar (17, 15)
    for dx, dy, c in [(0,0,GOLD_BRIGHT),(1,0,GOLD_MID),(0,1,GOLD_MID),(1,1,GOLD_SHADE)]:
        put(17 + dx, 15 + dy, c)

    # Subtle outer pixel-art crisp dark-indigo silhouette on bright areas
    snap = img.copy().load()
    for y in range(1, 31):
        for x in range(1, 31):
            if snap[x, y][3] == 0:
                if any(snap[x + ox, y + oy][3] > 0 for ox, oy in ((1,0),(-1,0),(0,1),(0,-1))):
                    if sum(1 for ox, oy in ((1,0),(-1,0),(0,1),(0,-1)) if snap[x + ox, y + oy][3] > 0) >= 2:
                        px[x, y] = (68, 92, 148, 220)
    return img


def draw_astral_locket() -> Image.Image:
    """32x32 pixel-art Astral Locket (星契棱晶): sapphire star crystal framed in gold filigree + sky-blue ribbon."""
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    px = img.load()
    cx, cy = 15.5, 16.5

    # Ribbon bow at top (y=4..9)
    for x in range(11, 21):
        for y in range(5, 9):
            d = abs(x - 15.5)
            if (d <= 1.0 and y in (6, 7)) or (1.5 <= d <= 4.5 and abs(y - 6.5) <= 1.2):
                px[x, y] = GOLD_BRIGHT if d <= 1.0 else (SKY_LIGHT if y == 6 else SKY_MID)

    # Outer golden filigree diamond-star frame + luminous sapphire crystal core
    for y in range(8, 28):
        for x in range(6, 26):
            dx = abs(x - cx)
            dy = abs(y - cy)
            # 4-point celestial star distance metric
            star_d = (dx ** 0.78 + dy ** 0.78) ** (1.0 / 0.78)
            diamond_d = dx + dy * 0.88
            if star_d <= 8.2 or diamond_d <= 8.8:
                if star_d <= 2.4:
                    px[x, y] = WHITE_PURE
                elif star_d <= 4.6:
                    px[x, y] = (176, 228, 255, 255)
                elif star_d <= 6.6:
                    px[x, y] = SKY_MID if (x + y) % 2 == 0 else SKY_DEEP
                else:
                    px[x, y] = GOLD_BRIGHT if (y < cy) else GOLD_MID
            elif diamond_d <= 9.8:
                px[x, y] = (62, 82, 136, 255)

    # Sparkle glints around pendant
    for sx, sy, c in [(7, 9, GOLD_BRIGHT), (24, 10, WHITE_PURE), (8, 24, SKY_LIGHT), (23, 25, GOLD_MID)]:
        px[sx, sy] = c
    return img


def draw_star_beacon() -> Image.Image:
    """32x32 pixel-art Star Beacon (星标): glowing celestial compass crystal."""
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    px = img.load()
    cx, cy = 15.5, 15.5
    for y in range(3, 29):
        for x in range(3, 29):
            dx = abs(x - cx)
            dy = abs(y - cy)
            r = math.hypot(dx, dy)
            # Outer golden compass ring
            if 8.5 <= r <= 10.2:
                px[x, y] = GOLD_BRIGHT if (y < cy) else GOLD_MID
            # 4-point bright compass star
            if (dx <= 1.6 and dy <= 12.0) or (dy <= 1.6 and dx <= 12.0) or (dx + dy <= 5.5):
                if r <= 2.5:
                    px[x, y] = WHITE_PURE
                elif r <= 5.5:
                    px[x, y] = (164, 224, 255, 255)
                elif r <= 8.8:
                    px[x, y] = SKY_MID
                else:
                    px[x, y] = GOLD_BRIGHT
    return img


def draw_starlight_blocks():
    """16x16 translucent ice-blue Starlight Crystal shell & warm golden-cyan core."""
    shell = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    sp = shell.load()
    for y in range(16):
        for x in range(16):
            border = (x in (0, 15) or y in (0, 15))
            inner_edge = (x in (1, 14) or y in (1, 14))
            if border:
                sp[x, y] = (176, 220, 255, 215)
            elif inner_edge:
                sp[x, y] = (232, 244, 255, 155)
            elif (x + y) % 5 == 0:
                sp[x, y] = (255, 242, 188, 130)
            else:
                sp[x, y] = (128, 190, 252, 95)

    core = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    cp = core.load()
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            if d <= 3.0:
                cp[x, y] = (255, 252, 234, 255)
            elif d <= 5.5:
                cp[x, y] = (255, 226, 132, 240)
            else:
                cp[x, y] = (140, 206, 255, 210)
    return shell, core


def draw_mod_icon(skin1: Image.Image) -> Image.Image:
    """64x64 crisp mod icon featuring Elara's pixel face framed in celestial sapphire & gold."""
    icon = Image.new("RGBA", (64, 64), (24, 34, 72, 255))
    d = ImageDraw.Draw(icon)
    d.rectangle([2, 2, 61, 61], outline=(244, 202, 98, 255), width=2)
    d.rectangle([5, 5, 58, 58], outline=(124, 178, 246, 255), width=1)
    # Compose crisp 8x8 head + hat
    head = Image.new("RGBA", (8, 8), (0, 0, 0, 0))
    head.alpha_composite(skin1.crop((8, 8, 16, 16)), (0, 0))
    head.alpha_composite(skin1.crop((40, 8, 48, 16)), (0, 0))
    head_big = head.resize((44, 44), Image.Resampling.NEAREST)
    icon.alpha_composite(head_big, (10, 10))
    # Corner star glints
    for sx, sy in [(9, 9), (54, 9), (9, 54), (54, 54)]:
        d.rectangle([sx - 1, sy - 1, sx + 1, sy + 1], fill=(255, 236, 152, 255))
    return icon


def render_flat_pose(skin: Image.Image, back=False, scale=10) -> Image.Image:
    c = Image.new("RGBA", (16, 32), (24, 28, 48, 255))
    def p(box, xy): c.alpha_composite(skin.crop(box), xy)
    if not back:
        p((8,8,16,16),(4,0)); p((20,20,28,32),(4,8))
        p((44,20,47,32),(1,8)); p((36,52,39,64),(12,8))
        p((4,20,8,32),(4,20)); p((20,52,24,64),(8,20))
        p((40,8,48,16),(4,0)); p((20,36,28,48),(4,8))
        p((44,36,47,48),(1,8)); p((52,52,55,64),(12,8))
        p((4,36,8,48),(4,20)); p((4,52,8,64),(8,20))
    else:
        p((24,8,32,16),(4,0)); p((32,20,40,32),(4,8))
        p((43,52,46,64),(1,8)); p((51,20,54,32),(12,8))
        p((28,52,32,64),(4,20)); p((12,20,16,32),(8,20))
        p((56,8,64,16),(4,0)); p((32,36,40,48),(4,8))
        p((59,52,62,64),(1,8)); p((51,36,54,48),(12,8))
        p((12,52,16,64),(4,20)); p((12,36,16,48),(8,20))
    return c.resize((16 * scale, 32 * scale), Image.Resampling.NEAREST)


def export_bbmodel(name: str, skin_img: Image.Image, out_path: str):
    buf = io.BytesIO()
    skin_img.save(buf, format="PNG")
    b64 = "data:image/png;base64," + base64.b64encode(buf.getvalue()).decode("ascii")

    def cube(cname, f, t, uv, inflate=0.0):
        return {
            "name": cname, "box_uv": True, "rescale": False, "locked": False,
            "from": f, "to": t, "inflate": inflate, "uv_offset": uv,
            "origin": [0, 0, 0], "uuid": f"cube-{cname}"
        }

    model = {
        "meta": {"format_version": "4.10", "model_format": "modded_entity", "box_uv": True},
        "name": name, "model_identifier": name,
        "resolution": {"width": 64, "height": 64},
        "elements": [
            cube("head", [-4, 24, -4], [4, 32, 4], [0, 0], 0.0),
            cube("hat", [-4, 24, -4], [4, 32, 4], [32, 0], 0.5),
            cube("body", [-4, 12, -2], [4, 24, 2], [16, 16], 0.0),
            cube("jacket", [-4, 12, -2], [4, 24, 2], [16, 32], 0.25),
            cube("right_arm", [-7, 12, -2], [-4, 24, 2], [40, 16], 0.0),
            cube("right_sleeve", [-7, 12, -2], [-4, 24, 2], [40, 32], 0.25),
            cube("left_arm", [4, 12, -2], [7, 24, 2], [32, 48], 0.0),
            cube("left_sleeve", [4, 12, -2], [7, 24, 2], [48, 48], 0.25),
            cube("right_leg", [-4, 0, -2], [0, 12, 2], [0, 16], 0.0),
            cube("right_pants", [-4, 0, -2], [0, 12, 2], [0, 32], 0.25),
            cube("left_leg", [0, 0, -2], [4, 12, 2], [16, 48], 0.0),
            cube("left_pants", [0, 0, -2], [4, 12, 2], [0, 48], 0.25),
        ],
        "outliner": [
            {"name": "head", "origin": [0, 24, 0], "uuid": "grp-head", "children": ["cube-head", "cube-hat"]},
            {"name": "body", "origin": [0, 24, 0], "uuid": "grp-body", "children": ["cube-body", "cube-jacket"]},
            {"name": "right_arm", "origin": [-5, 22, 0], "uuid": "grp-rarm", "children": ["cube-right_arm", "cube-right_sleeve"]},
            {"name": "left_arm", "origin": [5, 22, 0], "uuid": "grp-larm", "children": ["cube-left_arm", "cube-left_sleeve"]},
            {"name": "right_leg", "origin": [-2, 12, 0], "uuid": "grp-rleg", "children": ["cube-right_leg", "cube-right_pants"]},
            {"name": "left_leg", "origin": [2, 12, 0], "uuid": "grp-lleg", "children": ["cube-left_leg", "cube-left_pants"]},
        ],
        "textures": [
            {"name": f"{name}.png", "id": "0", "uuid": "tex-0", "source": b64, "mode": "bitmap", "visible": True}
        ]
    }
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(model, f, indent=2, ensure_ascii=False)


def main():
    tmpl = Image.open(TEMPLATE_PATH).convert("RGBA")
    skin1 = build_elara_form1(tmpl)
    skin2 = build_elara_form2(tmpl, skin1)
    staff = draw_starbell_staff()
    locket = draw_astral_locket()
    beacon = draw_star_beacon()
    blk_shell, blk_core = draw_starlight_blocks()
    icon = draw_mod_icon(skin1)

    skin1.save(os.path.join(ENTITY_DIR, "elara.png"))
    skin2.save(os.path.join(ENTITY_DIR, "elara_astral.png"))
    staff.save(os.path.join(ITEM_DIR, "starbell_staff.png"))
    locket.save(os.path.join(ITEM_DIR, "astral_locket.png"))
    beacon.save(os.path.join(ITEM_DIR, "star_beacon.png"))
    blk_shell.save(os.path.join(BLOCK_DIR, "starlight_block.png"))
    blk_core.save(os.path.join(BLOCK_DIR, "starlight_block_core.png"))
    icon.save(os.path.join(ASSETS, "icon.png"))

    export_bbmodel("elara_form1", skin1, os.path.join(BB_DIR, "elara_form1.bbmodel"))
    export_bbmodel("elara_form2", skin2, os.path.join(BB_DIR, "elara_form2.bbmodel"))

    # Compose comprehensive visual verification sheet!
    scale = 10
    fw, fh = 16 * scale, 32 * scale
    pad = 16
    sheet = Image.new("RGBA", (fw * 4 + pad * 5, fh + 190), (16, 20, 36, 255))
    d = ImageDraw.Draw(sheet)

    panels = [
        ("Elara Form1 Front", render_flat_pose(skin1, False, scale)),
        ("Elara Form1 Back",  render_flat_pose(skin1, True, scale)),
        ("Elara Form2 Front", render_flat_pose(skin2, False, scale)),
        ("Elara Form2 Back",  render_flat_pose(skin2, True, scale)),
    ]
    for i, (lbl, im) in enumerate(panels):
        px = pad + i * (fw + pad)
        sheet.paste(im, (px, 34))
        d.text((px + 6, 10), lbl, fill=(230, 240, 255, 255))

    # Bottom row: enlarged item & block previews
    y_bot = fh + 66
    items = [
        ("Starbell Staff", staff.resize((96, 96), Image.Resampling.NEAREST)),
        ("Astral Locket",  locket.resize((96, 96), Image.Resampling.NEAREST)),
        ("Star Beacon",    beacon.resize((96, 96), Image.Resampling.NEAREST)),
        ("Starlight Block", blk_shell.resize((96, 96), Image.Resampling.NEAREST)),
        ("Mod Icon",       icon.resize((96, 96), Image.Resampling.NEAREST)),
    ]
    for i, (lbl, im) in enumerate(items):
        ix = pad + i * 136
        d.rectangle([ix - 2, y_bot - 2, ix + 98, y_bot + 98], fill=(28, 34, 58, 255), outline=(92, 118, 178, 255))
        sheet.alpha_composite(im, (ix, y_bot))
        d.text((ix, y_bot - 18), lbl, fill=(224, 236, 255, 255))

    preview = os.path.join(OUT_DIR, "elara_assets_preview.png")
    sheet.save(preview)
    print(f"Generated all Elara assets + preview -> {preview}")


if __name__ == "__main__":
    main()
