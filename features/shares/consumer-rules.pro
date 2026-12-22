# smbj hands packets around with mbassador, which finds the handlers by their annotation.
-keep class net.engio.mbassy.** { *; }
-keepclassmembers class com.hierynomus.** { @net.engio.mbassy.listener.Handler <methods>; }
-keepattributes *Annotation*
# Kerberos logins and message filters, which Android does not have and we do not use.
-dontwarn org.ietf.jgss.**
-dontwarn javax.el.**
-dontwarn javax.security.auth.**
-dontwarn sun.security.**
