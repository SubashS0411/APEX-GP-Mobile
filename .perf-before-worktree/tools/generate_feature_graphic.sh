#!/usr/bin/env bash
set -euo pipefail

mkdir -p docs/assets

# Procedural Play Store Feature Graphic (1024x500 PNG) for Apex GP
# Pure code-generated golden-hour motorsport broadcast artwork (zero external assets).
convert -size 1024x500 gradient:"#090F1E-#3B2644" \
  \( -size 1024x220 gradient:"#3B2644-#E8920C" -alpha set -channel A -evaluate multiply 0.68 +channel \) \
    -gravity northwest -geometry +0+110 -compose over -composite \
  \( -size 300x300 radial-gradient:"#FEF08ACC-#00000000" \) \
    -gravity northwest -geometry +650+65 -compose screen -composite \
  -compose over -gravity northwest \
  -stroke none \
  -fill "#FEF08A" -draw "circle 800,215 852,215" \
  -fill "#0E1522" -draw "polygon 0,315 170,262 340,296 520,248 700,286 890,242 1024,282 1024,500 0,500" \
  -fill "#141923" -draw "polygon 0,500 415,305 620,305 1024,500" \
  -stroke "#E11D2E" -strokewidth 12 -draw "line 0,500 415,305" -draw "line 1024,500 620,305" \
  -stroke "#FFFFFF" -strokewidth 3 -draw "line 38,500 426,308" -draw "line 986,500 609,308" \
  -stroke "#00E5FF" -strokewidth 3 -draw "line 518,314 518,492" \
  -stroke none \
  -fill "#00E5FF" -draw "polygon 620,382 950,382 930,394 605,394" \
  -fill "#E11D2E" -draw "polygon 575,412 990,412 970,426 558,426" \
  -fill "#0F172A" -stroke "#00E5FF" -strokewidth 2 -draw "roundrectangle 64,46 232,86 10,10" \
  -stroke none \
  -fill "#E11D2E" -draw "roundrectangle 354,104 514,194 12,12" \
  -fill "#00E5FF" -font DejaVu-Sans-Bold -pointsize 19 -gravity northwest -annotate +82+57 "LIVE GP SIM" \
  -fill "#FFFFFF" -font DejaVu-Sans-Bold -pointsize 96 -gravity northwest -annotate +62+102 "APEX" \
  -fill "#FFFFFF" -font DejaVu-Sans-Bold -pointsize 74 -gravity northwest -annotate +378+113 "GP" \
  -fill "#E2E8F0" -font DejaVu-Sans -pointsize 23 -gravity northwest -annotate +66+214 "6 CIRCUITS · DYNAMIC RAIN · 2.5s PIT STOPS" \
  -fill "#00E5FF" -font DejaVu-Sans-Bold -pointsize 17 -gravity northwest -annotate +66+250 "CAREER MODE  ·  CUSTOM LIVERY  ·  TV REPLAY" \
  docs/assets/feature_graphic.png

echo "Generated docs/assets/feature_graphic.png"
