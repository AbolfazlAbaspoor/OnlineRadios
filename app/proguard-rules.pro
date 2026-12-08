# The app's own code is small; keeping it avoids surprises with names used from the manifest and XML.
-keep class com.abolfazl.onlineradios.** { *; }

# Annotation-only libraries that Guava mentions but the app does not need at run time.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**
-dontwarn com.google.j2objc.annotations.**
