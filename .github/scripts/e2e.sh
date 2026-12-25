#!/usr/bin/env bash
# Installs a release APK on the emulator and walks through every feature, saving screenshots.
# usage: e2e.sh <apk> <basic|strict>
set -uo pipefail
APK="$1"
FLAVOR="$2"
PKG=org.alahsan.timerlock
OUT=e2e-shots-$FLAVOR
mkdir -p "$OUT"
FAILS=0
ui()   { python3 .github/scripts/ui.py "$@"; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "screenshot $1"; }
ok()   { echo "PASS: $1"; }
bad()  { echo "FAIL: $1"; FAILS=$((FAILS+1)); }
state(){ ui lock-state; }
expect_state() { # $1 = text that must appear in the lock state, $2 = label
  local s; s="$(state)"; echo "$s"
  if grep -q -- "$1" <<<"$s"; then ok "$2"; else bad "$2"; fi
}
expect_gone() {
  local s; s="$(state)"; echo "$s"
  if grep -q -- "shown=true" <<<"$s"; then bad "$1"; else ok "$1"; fi
}
shade_count() { state | sed -n 's/.*shadeClosed=\([0-9]*\).*/\1/p' | head -1; }
digits() { for d in $(echo "$1" | grep -o .); do ui lock-tap "key$d"; sleep 0.3; done; ui lock-tap keyok; }
start_lock() { ui tap-text "লক চালু করুন"; sleep 2; ui tap-text "চালু করুন"; sleep 4; }
expect_front() { # the full-screen lock page must be back in front within a few seconds
  local i
  for i in $(seq 1 16); do
    if adb shell dumpsys activity activities | grep -E "topResumedActivity|mResumedActivity|ResumedActivity:" | grep -q "LockActivity"; then
      ok "$1"; return; fi
    sleep 0.5
  done
  adb shell dumpsys activity activities | grep -E "topResumedActivity|ResumedActivity" | head -3
  bad "$1"
}
# Every way out a gesture-navigation phone offers. Run on every lock, not just the first.
gestures() { # $1 = round label
  local r="$1"
  adb shell input keyevent KEYCODE_HOME; sleep 1;         expect_front "[$r] home button: lock comes back"
  adb shell input keyevent KEYCODE_APP_SWITCH; sleep 1;   expect_front "[$r] recents button: lock comes back"
  adb shell input keyevent KEYCODE_BACK; sleep 1;         expect_front "[$r] back button: lock stays"
  adb shell input swipe 1 1200 600 1200 200; sleep 1;     expect_front "[$r] back swipe from the left edge: lock stays"
  adb shell input swipe 1079 1200 480 1200 200; sleep 1;  expect_front "[$r] back swipe from the right edge: lock stays"
  adb shell input swipe 150 2395 950 2395 250; sleep 1;   expect_front "[$r] bottom bar swipe right (switch app): lock comes back"
  adb shell input swipe 950 2395 150 2395 250; sleep 1;   expect_front "[$r] bottom bar swipe left (switch app): lock comes back"
  adb shell input swipe 540 2399 540 1300 150; sleep 1;   expect_front "[$r] swipe up (home gesture): lock comes back"
  adb shell input swipe 540 2399 540 1500 1500; sleep 1;  expect_front "[$r] swipe up and hold (recents gesture): lock comes back"
  local before; before="$(shade_count)"
  adb shell input swipe 540 2 540 1600 250; sleep 1
  adb shell input swipe 540 2 540 1600 250; sleep 0.4
  adb shell input swipe 540 2 540 1600 250; sleep 2;      expect_front "[$r] swipes from the top: lock stays"
  if [ "$FLAVOR" = strict ]; then
    shade_closed_now "[$r] panel after 3 swipes from the top"
    # many fast pulls in a row, one slow pull, and a two-finger pull (quick settings)
    local k; for k in $(seq 1 12); do adb shell input swipe $((200 + k * 50)) 2 540 1800 120; sleep 0.15; done
    sleep 1.5; shade_closed_now "[$r] panel after 12 fast pulls in a row"
    adb shell input swipe 540 2 540 2000 2500; sleep 1.5; shade_closed_now "[$r] panel after one slow pull"
    adb shell cmd statusbar expand-settings; sleep 1.5;   shade_closed_now "[$r] quick settings opened by the system"
    adb shell cmd statusbar expand-notifications; sleep 1.5; shade_closed_now "[$r] notification panel opened by the system"
    local after; after="$(shade_count)"; echo "[$r] panel closed $before -> $after"
    [ "${after:-0}" -gt "${before:-0}" ] && ok "[$r] guard closed the panel on this lock too" || bad "[$r] guard closed the panel on this lock too"
  else
    # basic: Android lets only the strict guard close the panel; close it so the next steps can tap the lock
    adb shell cmd statusbar collapse; sleep 1
  fi
  expect_front "[$r] lock page back in front after the pulls"
  expect_state "shown=true" "[$r] black screen still on after every gesture"
}
shade_open() { adb shell dumpsys window | grep -qE "mCurrentFocus=.*NotificationShade|mFocusedWindow=.*NotificationShade"; }
shade_closed_now() { # $1 = label; the panel must not be left open
  if shade_open; then bad "$1: panel closed"; else ok "$1: panel closed"; fi
}
wake() {
  adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; adb shell input keyevent 82
}

adb wait-for-device
adb shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 1; done'
wake
adb shell settings put system screen_off_timeout 1800000
adb shell settings put global hide_error_dialogs 1
adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural || true
sleep 3
adb shell input keyevent KEYCODE_HOME; sleep 10
ui dismiss-popups
adb install -r "$APK" && ok "release APK installs" || bad "release APK installs"

adb shell am start -n $PKG/.MainActivity; sleep 4
shot 01-first-open

HAS_A11Y=0
adb shell dumpsys package $PKG | grep -q "BIND_ACCESSIBILITY_SERVICE" && HAS_A11Y=1
if [ "$FLAVOR" = basic ]; then
  [ $HAS_A11Y = 0 ] && ok "basic APK has no accessibility service" || bad "basic APK has no accessibility service"
else
  [ $HAS_A11Y = 1 ] && ok "strict APK has the guard service" || bad "strict APK has the guard service"
fi
ui has-text "বন্ধ। নিচের বাটনে" && ok "permission shows as off before it is given" || bad "permission shows as off before it is given"

# ---- Permissions ----
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
if [ "$FLAVOR" = strict ]; then
  adb shell settings put secure enabled_accessibility_services $PKG/$PKG.GuardService
  adb shell settings put secure accessibility_enabled 1
fi
sleep 3
adb shell am start -n $PKG/.MainActivity; sleep 3
ui has-text "✓ চালু আছে — লক চলার সময় পুরো" && ok "overlay permission shows as on" || bad "overlay permission shows as on"
if [ "$FLAVOR" = strict ]; then
  ui has-text "✓ চালু আছে — লক চলার সময় উপর" && ok "strict guard shows as on" || bad "strict guard shows as on"
  # One-time permanent permission WITHOUT a computer: the Shizuku app on the phone, then one tap here.
  ui find-text "এটি না দিলে ফোন মাঝে মাঝে" && ok "permanent permission shows as not given yet" || bad "permanent permission shows as not given yet"
  curl -sSLo /tmp/shizuku.apk "$SHIZUKU_APK_URL" && adb install -r /tmp/shizuku.apk && ok "Shizuku installs" || bad "Shizuku installs"
  # On a phone this is Shizuku's "Start" over Wireless debugging; in the emulator adb starts the same helper.
  adb shell monkey -p moe.shizuku.privileged.api -c android.intent.category.LAUNCHER 1 >/dev/null; sleep 6
  ui dismiss-popups
  adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh 2>&1 | tail -3
  sleep 3
  if ! adb shell ps -A | grep -q shizuku_server; then
    LIB="$(adb shell pm path moe.shizuku.privileged.api | head -1 | sed 's/package://; s/base.apk//' | tr -d '\r')"
    adb shell "${LIB}lib/x86_64/libshizuku.so" 2>&1 | tail -3; sleep 3
  fi
  adb shell ps -A | grep -q shizuku_server && ok "Shizuku helper runs" || bad "Shizuku helper runs"
  adb shell input keyevent KEYCODE_HOME; sleep 1
  adb shell am start -n $PKG/.MainActivity; sleep 3
  ui tap-text "স্থায়ী অনুমতি দিন"; sleep 3
  shot 02a-shizuku-asks
  ui tap-any "Allow all the time" "ALLOW ALL THE TIME" "Allow" "ALLOW"; sleep 6
  shot 02b-permanent-granted
  ui has-text "স্থায়ী অনুমতি দেওয়া হয়েছে" && ok "one tap gives the permanent permission" || bad "one tap gives the permanent permission"
  ui tap-any "ঠিক আছে"; sleep 1
  if adb shell dumpsys package $PKG | grep -q "android.permission.WRITE_SECURE_SETTINGS: granted=true"; then
    ok "permanent permission is granted on the phone"
  else
    bad "permanent permission is granted on the phone"
    adb shell pm grant $PKG android.permission.WRITE_SECURE_SETTINGS # keep testing the rest
  fi
  # Shizuku is not needed any more: stop it and remove it
  adb shell pkill -f shizuku_server || true
  adb uninstall moe.shizuku.privileged.api >/dev/null && ok "Shizuku can be removed afterwards" || bad "Shizuku can be removed afterwards"
  adb shell am start -n $PKG/.MainActivity; sleep 3
  ui find-text "✓ স্থায়ী অনুমতি দেওয়া আছে" && ok "permanent permission shows as given" || bad "permanent permission shows as given"
  adb shell input keyevent KEYCODE_HOME; sleep 1
  adb shell settings put secure enabled_accessibility_services '""'; sleep 3
  adb shell am start -n $PKG/.MainActivity; sleep 5
  adb shell am start -n $PKG/.MainActivity; sleep 2
  ui has-text "স্বয়ংক্রিয় মেরামত চালু" && ok "guard switched itself back on after it was stopped" || bad "guard switched itself back on after it was stopped"
  adb shell settings get secure enabled_accessibility_services
fi
shot 02-permissions-on

# ---- Emergency key generated by the app ----
ui tap-text "অ্যাপ দিয়ে কী তৈরি করুন"; sleep 2
KEY="$(ui key)"
echo "generated key length: ${#KEY}"
[[ "$KEY" =~ ^[0-9]{8}$ ]] && ok "app generates an 8-digit emergency key" || bad "app generates an 8-digit emergency key"
shot 03-key-dialog
ui tap-text "লিখে রেখেছি"; sleep 2
ui find-text "✓ ইমার্জেন্সি কী সেট করা আছে" && ok "key saved" || bad "key saved"
shot 04-key-saved

# ---- The user's own PIN replaces the generated key ----
PIN=2468
ui tap-text "নিজের পিন বদলান"; sleep 1
ui tap-text "হ্যাঁ, বদলান"; sleep 2
ui scroll-to-edit "নতুন পিন"; adb shell input text 1357
ui scroll-to-edit "আবার একই পিন"; adb shell input text 9999
ui tap-text "সেভ করুন"; sleep 1
ui has-text "দুটি পিন মেলেনি" && ok "mismatched PINs are refused" || bad "mismatched PINs are refused"
shot 04b-pin-mismatch
ui tap-edit 0; for i in 1 2 3 4; do adb shell input keyevent KEYCODE_DEL; done; adb shell input text $PIN
ui tap-edit 1; for i in 1 2 3 4; do adb shell input keyevent KEYCODE_DEL; done; adb shell input text $PIN
ui tap-text "সেভ করুন"; sleep 2
ui find-text "✓ ইমার্জেন্সি কী সেট করা আছে" && ok "own PIN saved" || bad "own PIN saved"
shot 04c-own-pin-saved
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell am start -n $PKG/.MainActivity; sleep 2

# ---- 2-minute custom lock with the default message ----
ui scroll-to-edit "কত মিনিট"; ui dismiss-popups; adb shell input text 2
adb shell input keyevent KEYCODE_BACK; sleep 1
shot 05-one-minute-chosen
if [ "$FLAVOR" = strict ]; then
  # The phone stops the guard right before the lock: with the permanent permission the app switches
  # it back on by itself and starts the lock, without sending anyone to Accessibility settings.
  adb shell settings put secure enabled_accessibility_services '""'; sleep 2
  ui tap-text "লক চালু করুন"; sleep 6; ui tap-text "চালু করুন"; sleep 4
else
  start_lock
fi
START=$(date +%s)
expect_state "shown=true" "screen goes black"
expect_state "LOCKMSG এখন আপনার ফোন টেপার সময় নয়" "default message shows on the black screen"
if [ "$FLAVOR" = strict ]; then
  expect_state "LOCKMODE strict" "strict guard draws the lock above the system bars"
  ok_guard="$(state | grep LOCKGUARD)"; echo "$ok_guard"
  # While the lock page settles in, the guard may close a covering window a few times; after that,
  # with nobody touching the phone, it must stay quiet.
  sleep 2; C1="$(shade_count)"; sleep 4; C2="$(shade_count)"
  echo "guard closes while idle: $C1 -> $C2"; state | grep -E "LOCKGUARD|LOCKFRONT"
  [ -n "$C1" ] && [ "$C1" = "$C2" ] && ok "guard does nothing until the panel is pulled" || bad "guard does nothing until the panel is pulled"
else
  expect_state "LOCKMODE overlay" "lock runs with the overlay only"
fi
shot 06-locked-default-message

expect_front "lock page is in front"
gestures "lock 1"
shot 10-after-all-gestures
if [ "$FLAVOR" = strict ]; then
  N="$(shade_count)"; echo "panel closed $N time(s)"
  [ "${N:-0}" -gt 0 ] && ok "guard closes the pulled-down notification panel" || bad "guard closes the pulled-down notification panel"
  if adb shell dumpsys window | grep -E "mCurrentFocus=.*NotificationShade|mFocusedWindow=.*NotificationShade"; then
    bad "notification panel is not left open"; else ok "notification panel is not left open"; fi
fi

NOW=$(date +%s); WAIT=$((START + 135 - NOW)); [ $WAIT -gt 0 ] && sleep $WAIT
expect_gone "lock ends by itself when the time is up"
shot 11-auto-unlocked

# ---- 10 minutes, custom message, wrong key then right key ----
adb shell am start -n $PKG/.MainActivity; sleep 3
ui scroll-to-edit "টেপার"
adb shell input keyevent KEYCODE_MOVE_END
for i in $(seq 1 40); do adb shell input keyevent KEYCODE_DEL; done
ui dismiss-popups; adb shell input text "Study%stime%s-%sphone%slocked"
adb shell input keyevent KEYCODE_BACK; sleep 1
ui tap-text "১০ মিনিট"; sleep 1
start_lock
expect_state "LOCKMSG Study time - phone locked" "custom message shows on the black screen"
shot 12-locked-custom-message
gestures "lock 2"
ui lock-tap gear; sleep 1
expect_state "pad=true" "gear opens the emergency key pad"
shot 13-key-pad
digits 00000000; sleep 1
expect_state "LOCKERR ভুল কী" "wrong key is refused"
shot 14-wrong-key
digits "$KEY"; sleep 1
expect_state "shown=true" "the old generated key no longer works"
digits "$PIN"; sleep 2
expect_gone "own PIN unlocks the phone"
shot 15-unlocked-with-key

# ---- Restarting the phone ends the lock ----
adb shell am start -n $PKG/.MainActivity; sleep 3
ui tap-text "১ ঘণ্টা"; sleep 1
start_lock
expect_state "shown=true" "1-hour lock is on before the restart"
gestures "lock 3"
shot 16-locked-before-restart
adb reboot
sleep 5
adb wait-for-device
adb shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 1; done'
wake
sleep 15
ui dismiss-popups
sleep 10
expect_gone "restart ends the lock"
shot 17-after-restart
adb shell am start -n $PKG/.MainActivity; sleep 3
if [ "$FLAVOR" = strict ]; then
  adb shell dumpsys package $PKG | grep -q "android.permission.WRITE_SECURE_SETTINGS: granted=true" \
    && ok "permanent permission survives the restart" || bad "permanent permission survives the restart"
  ui find-text "✓ চালু আছে — লক চলার সময় উপর" && ok "strict guard is on after the restart" || bad "strict guard is on after the restart"
fi
ui find-text "✓ ইমার্জেন্সি কী সেট করা আছে" && ok "key is kept after the restart" || bad "key is kept after the restart"
ui find-text "লক চালু করুন" && ok "app opens normally after the restart" || bad "app opens normally after the restart"
shot 18-app-after-restart

echo "==== $FLAVOR: $FAILS failed check(s) ===="
exit $FAILS
