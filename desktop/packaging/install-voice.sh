#!/bin/sh
# Adds natural voices to OmniDot for this user: about 360 MB. They work without internet afterwards.
# Kokoro, https://github.com/thewh1teagle/kokoro-onnx. Remove the "voice" folder to undo.
set -e
dir="${XDG_DATA_HOME:-$HOME/.local/share}/omnidot/voice"
from=https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.0
mkdir -p "$dir"
cd "$dir"
get() {
    [ -f "$1" ] || { curl -fL -o "$1.part" "$from/$2" && echo "$3  $1.part" | sha256sum -c --quiet && mv "$1.part" "$1"; }
}
get model.onnx kokoro-v1.0.fp16.onnx c1610a859f3bdea01107e73e50100685af38fff88f5cd8e5c56df109ec880204
get voices.bin voices-v1.0.bin bca610b8308e8d99f32e6fe4197e7ec01679264efed0cac9140fe9c29f1fbf7d
if command -v uv >/dev/null; then
    [ -d env ] || uv venv --python 3.12 env
    uv pip install --python env/bin/python kokoro-onnx==0.7.0
else
    [ -d env ] || python3 -m venv env
    env/bin/pip install kokoro-onnx==0.7.0
fi
echo "Done. Choose a voice in OmniDot, Settings."
