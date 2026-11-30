# Shizuku starts this class by name in a process of its own, as the shell user.
-keep class ua.olex.files.fs.shizuku.FileUserService { public <init>(...); }
-keep class ua.olex.files.fs.shizuku.IFileService { *; }
-keep class ua.olex.files.fs.shizuku.IFileService$Stub { *; }
