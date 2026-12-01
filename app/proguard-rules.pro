# OmniDot has no reflection-based application model to retain.

# Glance creates widget action callbacks by reflection from their class name.
-keep class com.omnidot.widget.ToggleGoalAction { <init>(); }

