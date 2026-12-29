#!/bin/bash
# Усі сценарії резидента: boot_all.sh [паралельно] ; підсумок і лише помилки
cd "$(dirname "$0")/.."
J=${1:-10}; L=build/boot_all${TAG:-}.txt; : > "$L"
[ "${ONLY:-}" ] || ONLY="full cut bcut rest usb"
{
  case " $ONLY " in *" full "*)
    for s in $(seq 0 2); do echo full $s 0 1; echo full $s 0 0; done
    for s in $(seq 0 19); do echo full $s 10 1; done
    for s in $(seq 0 19); do echo full $s 30 $((s & 1)); done;; esac
  case " $ONLY " in *" cut "*) for s in $(seq ${FROM:-0} ${TO:-59}); do echo cut $s $((s % 3 * 8)) $(((s & 1) ^ 1)); done;; esac
  case " $ONLY " in *" bcut "*) for s in $(seq 0 23); do echo bcut $s $((s % 3 * 8)) 1; done;; esac
  case " $ONLY " in *" rest "*)
    for s in $(seq 0 3); do echo hang $s 0 $((s & 1)); echo ask $s 0 $((s & 1)); echo hw $s 0 1; echo noradio $s 0 $((s & 1)); echo nooled $s 0 $((s & 1)); done
    for s in $(seq 0 39); do echo bad $s 0 1; done
    echo shots 0 0 1; echo shots 1 0 1;; esac
  case " $ONLY " in *" usb "*)
    for s in 0 1 2 3; do echo +up $s 0 $((s & 2 ? 115200 : 57600)); echo +hang $s 0; echo +port $s 0; echo +rapid $s 0; done
    for s in $(seq 0 11); do echo +radio $s $((s % 4 * 5)); done; for s in 0 1 2 3; do echo +real $s 0 $((s & 1 ? 115200 : 57600)); done; echo +old 0 0;; esac
} | sed -e 's|^+|./build/usb_test |' -e t -e 's|^|./build/boot_test |' | xargs -P "$J" -L 1 nice -n 15 perl -e 'alarm 100; exec @ARGV' >> "$L" 2>&1
grep -v "^✓" "$L" | head -${2:-30}
echo "успішно $(grep -c '^✓' "$L"), з помилками $(grep -c '^✗' "$L")"
