# Add project specific ProGuard rules here.
# For more details, see:
#   http://developer.android.com/guide/developing/tools/proguard.html

# Preserve enums used with Room TypeConverters and Navigation SafeArgs / Serializable Bundles
-keep enum com.example.bookdiarymobile.data.SortOrder { *; }
-keep enum com.example.bookdiarymobile.data.ScreenType { *; }
-keep enum com.example.bookdiarymobile.data.BookStatus { *; }

# uCrop
-dontwarn com.yalantis.ucrop**
-keep class com.yalantis.ucrop** { *; }
-keep interface com.yalantis.ucrop** { *; }
-dontwarn okio.**
-dontwarn okhttp3.**
