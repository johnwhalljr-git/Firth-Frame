# Keep DreamService, Activities, and FileProvider intact under R8
-keep public class * extends android.service.dreams.DreamService
-keep public class * extends android.app.Activity
-keep public class * extends androidx.core.content.FileProvider
