# OmniDot has no reflection-based application model to retain.

# Glance creates widget action callbacks by reflection from their class name.
-keep class com.omnidot.widget.ToggleGoalAction { <init>(); }


# Rhino refers to java.beans (absent on Android) only from code paths OmniDot never runs.
-dontwarn java.beans.**
# Rhino loads parts of itself by class name (RegExp, JSON, the interpreter's lazy built-ins), so
# renaming or removing its classes would break workflow scripts at run time. Its shell, debugger
# and javax.script engine are unused and need desktop Java, so they are left out.
-keep class !org.mozilla.javascript.tools.**, !org.mozilla.javascript.engine.**, org.mozilla.javascript.** { *; }

# Glance tells widgets apart by their GlanceAppWidget class (updateAll, getGlanceIds); R8 must not merge them.
-keep class com.omnidot.widget.** extends androidx.glance.appwidget.GlanceAppWidget
