#!/bin/sh
# Installs OmniDot for this user only: the program, an app menu entry and an icon. Goals are not touched.
set -e
cd "$(dirname "$0")/.."
data="${XDG_DATA_HOME:-$HOME/.local/share}"
cargo build --release
install -Dm755 target/release/omnidot-desktop "$HOME/.local/bin/omnidot-desktop"
install -Dm644 packaging/omnidot.svg "$data/icons/hicolor/scalable/apps/omnidot-desktop.svg"
mkdir -p "$data/applications"
cat > "$data/applications/omnidot-desktop.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=OmniDot
Comment=Today's goals on your desktop
Exec="$HOME/.local/bin/omnidot-desktop"
Icon=omnidot-desktop
Categories=Utility;
Actions=goals;

[Desktop Action goals]
Name=Open goals
Exec="$HOME/.local/bin/omnidot-desktop" --goals
EOF
