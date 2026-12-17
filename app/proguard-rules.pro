# Gson models are read by reflection
-keep class com.cinematv.app.data.model.** { *; }
-keepattributes Signature, *Annotation*, InnerClasses, EnclosingMethod
# Retrofit
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep interface com.cinematv.app.data.api.** { *; }
-dontwarn okhttp3.**
-dontwarn org.conscrypt.**
-keep class com.cinematv.app.data.repo.ProgressEntry { *; }
-keep,allowobfuscation,allowshrinking class com.google.gson.reflect.TypeToken
-keep,allowobfuscation,allowshrinking class * extends com.google.gson.reflect.TypeToken
# Stored JSON (settings, per-show prefs, watch log, new-episode tracking)
-keep class com.cinematv.app.data.repo.** { *; }
-keep class com.cinematv.app.data.model.** { *; }
# The text reader (ML Kit, bundled): its own rules come with it; a class it only mentions never stops the build
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn com.google.android.datatransport.**
-dontwarn com.google.firebase.**
# Crash reports name the real place: class and method names are kept (the build is still shrunk and
# optimised), with file names and line numbers
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
