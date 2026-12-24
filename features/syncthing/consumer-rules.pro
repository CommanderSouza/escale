# Gson fills Syncthing's REST models by reflection.
-keep class com.nutomic.syncthingandroid.model.** { *; }

# Generic types read back through Guava's and Gson's TypeToken.
-keepattributes Signature,InnerClasses,EnclosingMethod
-keep class com.google.common.reflect.TypeToken { *; }
-keep class * extends com.google.common.reflect.TypeToken { *; }
