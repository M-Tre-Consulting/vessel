// Compile-only signatures of the hidden AVF API. The real classes come from the phone's com.android.virt APEX.
plugins { `java-library` }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
dependencies { compileOnly(files("${System.getenv("ANDROID_HOME") ?: (System.getProperty("user.home") + "/Android/Sdk")}/platforms/android-36/android.jar")) }
