#!/bin/bash
# детали → сетки OFF с цветами: ./build.sh [имена…]; до 9 процессов OpenSCAD сразу, с низким приоритетом
cd "$(dirname "$0")"; M=${MESH:-mesh}; mkdir -p "$M"; J=()
one() { local f=$1 n=$2 o=$3; shift 3; $BG nice -n 15 openscad --backend=manifold "$@" -o "$M/$o.off" "$f" >"$M/$o.log" 2>&1 || echo "ОШИБКА $o: $(tail -3 "$M/$o.log" | tr '\n' ' ')"; grep -hE 'WARNING' "$M/$o.log" | head -2 | sed "s/^/$o: /"; }
BG=$(command -v taskpolicy >/dev/null && echo 'taskpolicy -b'); export BG; export -f one; export M
REAL="motor splice ziptie nano tmc mp1584 nrf24 oled perfboard r47k r10k r1k ecap ptc ss34 gx12_socket gx12_nut gx12_plug dc_jack dc_nut dc_plug tape m3x6_btn m3x8_csk m3x6_cap m3x8_cap m3x16_csk m3x25_csk m4x10_csk m4x20_cap m5x45_cap q20_low q20_cap nut_m4 nut_m5 nut_q washer_m6 washer_m4 washer_rub insert_m3 strip legtie legtie_p posttie_r posttie_l c1206 c0805"
CAM="camera cage handle nikon lumix olympus head stand"
P1="base lid frame dial knob button mbody pinion cbase cjaw shoe mslice paint"; P2="rail rail_test arm_r arm_l rail_j arm_j rail_p rail_jp arm_r_p arm_l_p uni_band uni_spacer astud anut acomb akey anut_j acomb_j pscr pnut pbolt37 pbolt44 pbolt52 pcnut uj_band uj_tongue tm_plate tm_gear tm_pin"
want() { [ -z "$ONLY" ] || [[ " $ONLY " == *" $1 "* ]]; }; ONLY="$*"
{ for p in $REAL; do want $p && printf '%s\0' "one real_parts.scad $p $p -D 'part=\"$p\"'"; done
  for p in $CAM; do want $p && printf '%s\0' "one real_cam.scad $p $p -D 'part=\"$p\"'"; done
  for p in $P1; do want $p && printf '%s\0' "one printed.scad $p $p -D 'part=\"$p\"'"; done
  for l in F Z; do n=$(echo $l | tr FZ fz); want mcap_$n && printf '%s\0' "one printed.scad x mcap_$n -D 'part=\"mcap\"' -D 'label=\"$l\"'"; want mcapb_$n && printf '%s\0' "one printed.scad x mcapb_$n -D 'part=\"mcapb\"' -D 'label=\"$l\"'"; want mins_$n && printf '%s\0' "one printed.scad x mins_$n -D 'part=\"mins\"' -D 'label=\"$l\"'"; done
  want knob_n && printf '%s\0' "one printed.scad x knob_n -D 'part=\"knob\"' -D 'knob_hole=\"knurl\"'"
  while read n p c a; do want $n && printf '%s\0' "one printed.scad x $n -D 'part=\"$p\"' -D cut=$c -D cc=$a"; done <<< "base_s base 1 15.6
lid_s lid 1 15.6
frame_s frame 1 15.6
base_h base 1 22
lid_h lid 1 22
frame_h frame 1 22
base_l base 1 -6
lid_l lid 1 -6
frame_l frame 1 -6"                                                       # разрезы: _s — по винту M3 × 25, _h — по зацепам у бортов, _l — по зацепу слева
  for q in "1 base" "1 lid" "1 frame" "1 dial" "1 knob" "3 mbody" "3 mcap" "3 pinion"; do set -- $q; n=$2_c; want $n && printf '%s\0' "one printed.scad x $n -D 'part=\"$2\"' -D cut=$1 -D 'knob_hole=\"knurl\"'"; done
  while read n p d a; do want $n && printf '%s\0' "one printed2.scad x $n -D 'part=\"$p\"' -D D=$d -D th=$a"; done <<< "ub_z uni_use 82 -45
us_z uni_sp_use 74 -45
ub_f uni_use 74 -135
ub_t uni_use 74 90
ub_k uni_use 82 90
us_k uni_sp_use 74 90"
  for p in $P2; do want $p && printf '%s\0' "one printed2.scad $p $p -D 'part=\"$p\"'"; done
  for p in o_rail o_arm_r o_arm_l; do want $p && printf '%s\0' "one printed_old.scad $p $p -D 'part=\"$p\"'"; done
  while IFS='|' read n i r l; do [ -n "$n" ] && want $n && printf '%s\0' "one printed2.scad x $n -D 'part=\"ring\"' -D 'id=$i' -D 'rim=$r' -D 'lab=\"$l\"'"; done <<< "$(cat rings.txt)"
} | xargs -0 -P ${JOBS:-9} -I{} bash -c '{}'
