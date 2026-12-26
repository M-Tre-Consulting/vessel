# Shizuku starts this class by name in another process.
-keep class it.mtreconsulting.vessel.shizuku.GrantService { *; }
-keep class it.mtreconsulting.vessel.shizuku.IGrantService** { *; }
# Provided by the phone's virtualization module, not by us.
-dontwarn android.system.virtualmachine.**
