#!/bin/sh
# The videos the phone tests use, made from the app's own: every kind a person has on a phone.
set -e
cd "$(dirname "$0")/.."; A=app/src/androidTest/assets; S=app/src/main/res/raw/sample.mp4; mkdir -p $A
f() { ffmpeg -v error -y "$@"; }
cp $S $A/plain.mp4
# Filmed upright: stored on its side with a note to turn it.
f -i $S -vf transpose=2 -c:v libx264 -preset veryfast -crf 26 -c:a copy $A/side.mp4; f -display_rotation:v:0 270 -i $A/side.mp4 -c copy $A/turned.mp4; rm $A/side.mp4
f -i $S -vf "scale=-2:1080,pad=1920:1080:(ow-iw)/2:0" -c:v libx264 -preset veryfast -crf 26 -ac 2 -ar 48000 -c:a aac $A/wide.mp4
f -i $S -vf scale=480:-2 -c:v libvpx-vp9 -deadline realtime -cpu-used 8 -b:v 700k -c:a libopus $A/web.webm
f -i $S -vf "scale=540:-2,fps=60" -c:v libx265 -preset ultrafast -crf 30 -tag:v hvc1 -c:a copy $A/fast.mp4
f -t 6 -i $S -vf scale=2160:3840 -c:v libx264 -preset ultrafast -crf 32 -c:a copy $A/large.mp4
# Three quiet seconds first, with a sound track that begins only then.
f -f lavfi -t 3 -i color=black:s=540x960:r=30 -itsoffset 3 -i $S -filter_complex "[1:v]scale=540:960,fps=30[v];[0:v]setpts=PTS-STARTPTS[b];[b][v]overlay=eof_action=pass[o]" -map "[o]" -map 1:a -c:v libx264 -preset veryfast -c:a aac $A/late.mp4 || true
f -t 5 -i $S -an -c:v copy $A/mute.mp4
f -t 5 -i $S -f lavfi -t 5 -i anoisesrc=a=0.001:r=44100 -map 0:v -map 1:a -c:v copy -c:a aac $A/quiet.mp4
for v in $A/*.mp4 $A/*.webm; do echo "$v $(ffprobe -v error -select_streams v -show_entries stream=codec_name,width,height,avg_frame_rate:stream_side_data=rotation -of csv=p=0 $v | tr '\n' ' ') $(stat -c %s $v)"; done
