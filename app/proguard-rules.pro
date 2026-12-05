-keep class app.viewonce.wifi.hotspot.shizuku.PrivilegedService { *; }
-keep class rikka.shizuku.** { *; }
# Built-in engine: started by name from app_process, and its provider is called by the system.
-keep class app.viewonce.wifi.engine.** { *; }
