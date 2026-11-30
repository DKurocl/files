# Shizuku starts this class by name in a process of its own, as the shell user.
-keep class ua.olex.files.fs.shizuku.FileUserService { public <init>(...); }
-keep class ua.olex.files.fs.shizuku.IFileService { *; }
-keep class ua.olex.files.fs.shizuku.IFileService$Stub { *; }

# SMB, SFTP and WebDAV: these libraries look classes up by name and by annotation (event handlers, crypto providers), which shrinking would break at run time.
-keep class com.hierynomus.** { *; }
-keep class net.schmizz.** { *; }
-keep class net.engio.mbassy.** { *; }
-keep class org.bouncycastle.** { *; }
-keep class com.rmtheis.** { *; }
-dontwarn javax.el.**
-dontwarn org.ietf.jgss.**
-dontwarn org.slf4j.**
-dontwarn org.apache.sshd.**
-dontwarn javax.security.auth.login.**
