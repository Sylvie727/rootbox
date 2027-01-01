# Keep annotations and line numbers for readable stack traces if needed.
-keepattributes *Annotation*,SourceFile,LineNumberTable

# Keep RootBox data models and core/feature enums intact under R8.
-keep class dev.rootbox.app.core.** { *; }
-keep class dev.rootbox.app.features.** { *; }

# Keep org.json usage safe.
-keep class org.json.** { *; }
