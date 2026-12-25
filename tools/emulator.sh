#!/bin/sh
# Starts a phone of the given Android version on GitHub's runner and waits until it is ready: tools/emulator.sh <api> <kind>
set -e
export ANDROID_AVD_HOME="$HOME/avd"; mkdir -p "$ANDROID_AVD_HOME"
export PATH="$ANDROID_HOME/platform-tools:$PATH"; echo "$ANDROID_HOME/platform-tools" >> "$GITHUB_PATH"
echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm.rules >/dev/null
sudo udevadm control --reload-rules; sudo udevadm trigger --name-match=kvm
S="$ANDROID_HOME/cmdline-tools/latest/bin"
IMAGE="system-images;android-$1;$2;x86_64"
yes | "$S/sdkmanager" --install emulator platform-tools "$IMAGE" >/dev/null 2>&1 || yes | "$S/sdkmanager" --install emulator platform-tools "$IMAGE"
echo no | "$S/avdmanager" create avd -n phone -k "$IMAGE" -d pixel_6 --force >/dev/null
printf 'hw.keyboard=no\nhw.ramSize=4096\nhw.cpu.ncore=4\ndisk.dataPartition.size=6G\n' >> "$ANDROID_AVD_HOME/phone.avd/config.ini"
# A phone that has not started after two and a half minutes never does: it is started anew.
for try in 1 2 3; do
  nohup "$ANDROID_HOME/emulator/emulator" -avd phone -no-window -no-audio -no-boot-anim -no-snapshot -wipe-data -gpu swiftshader_indirect -camera-back emulated -camera-front emulated >emulator.log 2>&1 &
  timeout 150 sh -c 'until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = 1 ]; do sleep 2; done' && break
  tail -5 emulator.log; pkill -9 -f qemu-system || true; adb kill-server || true; sleep 3
done
# The phone's own "System UI isn't responding" would lie over the app; a crash of the app still fails its test.
adb shell 'settings put global hide_error_dialogs 1; settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; settings put secure show_ime_with_hard_keyboard 1; wm dismiss-keyguard'
adb shell getprop ro.build.version.release
