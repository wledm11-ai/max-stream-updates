# هيكل MAX STREAM

```text
MAX-STREAM/
├── settings.gradle.kts               المستودعات والوحدات
├── build.gradle.kts                  إصدارات إضافات البناء
├── gradle.properties
├── gradlew / gradlew.bat
├── gradle/wrapper/                   Gradle Wrapper الكامل
├── README_AR.md                      المراحل والبناء والتثبيت والاستخدام
├── BUILD_STATUS.md                   نتيجة التحقق وحدود الاختبار
├── REFERENCES.md                     المراجع الرسمية
└── app/
    ├── build.gradle.kts              API 21 / target 36 والاعتماديات
    ├── proguard-rules.pro
    ├── schemas/                     مخطط Room المصدّر
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml  Leanback launcher وصلاحيات الشبكة
        │   ├── res/
        │   │   ├── drawable/        الشعار وSplash وBanner
        │   │   └── values/          الاسم والثيم
        │   └── java/com/maxstream/tv/
        │       ├── MainActivity.kt
        │       ├── MaxStreamApp.kt
        │       ├── core/
        │       │   ├── Models.kt
        │       │   ├── AppSettings.kt
        │       │   ├── Prefs.kt
        │       │   └── SecretStore.kt
        │       ├── data/
        │       │   ├── Database.kt
        │       │   ├── CatalogRepository.kt
        │       │   ├── M3uParser.kt
        │       │   └── MetadataMatcher.kt
        │       ├── network/
        │       │   └── CatalogTransport.kt
        │       ├── di/
        │       │   └── AppModule.kt
        │       ├── ui/
        │       │   ├── MainViewModel.kt
        │       │   ├── Components.kt
        │       │   ├── LoginScreen.kt
        │       │   ├── HomeScreen.kt
        │       │   ├── DetailsScreen.kt
        │       │   ├── ExitConfirmationDialog.kt
        │       │   └── SettingsScreen.kt
        │       ├── player/
        │       │   └── PlayerActivity.kt
        │       ├── subtitle/
        │       │   ├── SubtitleRepository.kt
        │       │   └── SrtParser.kt
        │       ├── qr/
        │       │   ├── PairingServer.kt
        │       │   ├── PairingViewModel.kt
        │       │   └── QrScreen.kt
        │       └── workers/
        │           └── RefreshWorker.kt
        └── test/java/com/maxstream/tv/
            ├── data/M3uParserTest.kt
            ├── data/MetadataMatcherTest.kt
            ├── network/SafeJsonTest.kt
            └── subtitle/SrtParserTimingTest.kt
```

شاشات Compose لا تتحدث إلى الشبكة مباشرة. تتلقى حالة من MainViewModel أو PairingViewModel، وتتحدث ViewModels إلى CatalogRepository. المستودع يقرأ ويكتب Room ويجلب بيانات Xtream وTMDB وM3U عبر طبقة Retrofit/OkHttp. المشغل نشاط مستقل، وخدمة الترجمات تعزل حساب OpenSubtitles وتنزيل الملفات عن الواجهة.

ابدأ بملفات Gradle وManifest وApplication وHilt، ثم Models وDatabase وPrefs وSecretStore. بعد ذلك طبقة النقل والمستودع وViewModel، ثم Components وLoginScreen وHomeScreen. المرحلة التالية DetailsScreen وTMDB، ثم PlayerActivity والترجمات، ثم QR وSettingsScreen وRefreshWorker. جميع المراحل موجودة في الحزمة نفسها؛ لا تحتاج ملفات مصدر من رسائل لاحقة.
