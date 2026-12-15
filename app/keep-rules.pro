# Lares – extra R8 keep rules for the optimized (release) builds.

# Glance finds the widgets to update by their GlanceAppWidget class name (updateAll). R8 merged the
# three similar widget classes into one, so every refresh drew "Time left" on all widgets (1.3.0).
# Keep each widget class on its own, under its own name.
-keep class * extends androidx.glance.appwidget.GlanceAppWidget { <init>(); }
