adb root; adb wait-for-device
adb shell settings put global hide_error_dialogs 1
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w de.ricodessau.musicvideostudio.test/androidx.test.runner.AndroidJUnitRunner | tee erg.txt
echo ==LOG; adb logcat -d -s RICOTEST:I AndroidRuntime:E Transformer:W TransformerInternal:W ExoPlayerImplInternal:W DefaultAssetLoaderFact:W | awk "!s[\$7\$8\$9\$10\$11\$12\$13]++" | tail -150
adb pull /data/media/0/Android/data/de.ricodessau.musicvideostudio/files/shots shots || true
for f in shots/*; do ffmpeg -v error -y -i $f -vf 'scale=min(400\,iw):-2' -q:v 9 x.jpg && echo "BILD $(basename $f) $(base64 -w0 x.jpg)"; done
grep -q '^OK (' erg.txt
