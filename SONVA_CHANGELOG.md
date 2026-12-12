# SONVA — سجل التغييرات (Changelog)

**المرجع:** القسم 12 من `SONVA_DEVELOPMENT_MASTER_PLAN.md`  
**الصيغة:** توثيق كل تغيير فعلي في الملفات أو التوثيق مع الأدلة ونتائج التحقق.

---

## [2026-12-09] — تأسيس مرجعية التطوير والوثائق الحاكمة (Baseline Governance Setup)

### التغييرات المنفذة
- إنشاء الملفات المرجعية الخمسة في المجلد الجذري للمشروع دون أي تعديل على ملفات الكود المصدري أو البناء:
  - `SONVA_DEVELOPMENT_MASTER_PLAN.md` (الوثيقة الرئيسية + مصفوفة حالة M01–M13 المحدّثة)
  - `SONVA_DECISIONS.md` (سجل القرارات المعتمدة والمفتوحة)
  - `SONVA_TECHNICAL_DEBT.md` (سجل الديون التقنية المصنفة P1–P3)
  - `SONVA_TEST_REPORT.md` (تقرير نتائج الفحص والبناء والاختبار الفعلي)
  - `SONVA_CHANGELOG.md` (هذا الملف)

### الأساس المرجعي
- فحص شامل لملفات المصدر تحت `app/src/main/java/com/example/`، وملفات الموارد والأصول، وإعدادات `gradle/libs.versions.toml` و`app/build.gradle.kts` و`AndroidManifest.xml` و`metadata.json`.
- **حالة البناء المسجلة:** `compile_applet` نجح سابقاً (دون أي تعديل لاحق على الكود المصدري).
- **حالة الاختبارات المسجلة:** حزمة `:app:testDebugUnitTest` لم تكتمل (تجاوزت المهلة الزمنية `DEADLINE_EXCEEDED`) وتبقى `UNVERIFIED`.

---

## [2026-12-09] — إعداد خارطة التطوير القادمة (Planning Phase — No Code Edits)

### التغييرات المنفذة
- إنشاء الوثيقة التخطيطية `SONVA_NEXT_DEVELOPMENT_ROADMAP.md` في المجلد الجذري للمشروع بناءً على الوثائق المرجعية الخمس وفحص أحدث ملفات الكود (`MediaEngineHolder.kt`, `NewAudioMonitorWorker.kt`, `PegelBackup.kt`, `UserPreferencesRepository.kt`, `SonvaApp.kt`, `LyricsScreens.kt`).
- تصنيف جميع المهام القادمة إلى (إصلاح خلل، استكمال وظيفة ناقصة، تحسين وظيفة موجودة، إضافة وظيفة جديدة، إنشاء نظام جديد) وتنظيمها في 5 مراحل متسلسلة مع الاعتماديات ومعايير القبول والمخاطر.
- **نطاق التعديل:** وثائق التخطيط والسجل فقط؛ **لم يُعدَّل أي ملف كود مصدري أو إعداد بناء**.

---

## [2026-12-09] — تنفيذ وإغلاق `RM-01`: إصلاح واستقرار حزمة اختبارات `:app:testDebugUnitTest` (`TD-004`)

### التغييرات المنفذة (ضمن النطاق المعتمد فقط)
- `app/build.gradle.kts`:
  - ضبط `maxHeapSize = "2048m"` ضمن `testOptions.unitTests.all`.
  - إضافة حل متوافق مع البيئات لـ `maven.repo.local` (التحقق من `-Dmaven.repo.local` ثم `${user.home}/.m2/repository` ثم `MAVEN_REPO_LOCAL` ثم `/home/appuser/.m2/repository` عند احتوائه على حزم Robolectric) لتلافي طلبات الشبكة الفاشلة (`HTTP 429`).
- `app/src/test/java/com/example/SplashScreenRobolectricTest.kt`:
  - استبدال `performScrollTo()` داخل `assertShortOrLandscapeLayoutClean()` (التي كانت تدخل في حلقة لا نهائية عند `mainClock.autoAdvance = false` بسبب رسوميات التمرير المتحركة في `ScrollableKt.semanticsScrollBy`) بالتحقق من `VerticalScrollAxisRange` والترتيب غير المتداخل، ثم التمرير عبر `SemanticsActions.ScrollBy` مع تقدم ساعة الإطارات (`advanceTimeByFrame()` و`advanceTimeBy(1000L, ignoreFrameDuration = true)`).
- `app/src/test/java/com/example/OrientationLockRobolectricTest.kt` و`app/src/test/java/com/example/StartupActivityRecreationRobolectricTest.kt` و`app/src/test/java/com/example/StartupFlowRobolectricTest.kt`:
  - توحيد آلية إنهاء `DataStore` في `closeStoreJob()` عبر: إعادة ضبط `UserPreferencesRepository` و`MediaEngineHolder`، تفريغ `Shadows.shadowOf(app.mainLooper).idle()`، إلغاء `storeJob` مع تفريغ متدرج للـ `MainLooper`، ثم انتظار `withTimeoutOrNull(3_000L) { job.cancelAndJoin() }` مع رمي `AssertionError` صريح وتسجيل خطأ إذا بقيت أي Coroutine معلقة.

### التحقق والنتائج
- `compile_applet`: نجح (`Build succeeded`).
- `./gradlew :app:testDebugUnitTest --console=plain` (دون متغيرات بيئة إضافية):
  - **4 تشغيلات كاملة متتالية:** نجحت جميعها بالكامل خلال **`49s`، `45s`، `46s`، `43s`**.
  - **الإجمالي المؤكد من تقارير XML:** `36` ملف اختبار، `205` اختبارات ناجحة، `0` فشل، `0` أخطاء، `0` تجاوز.
- تم الحفاظ على جميع ملفات التطبيق الإنتاجية ومحرك Pegel دون أي تعديل، وعلى جميع الاختبارات الـ 205 دون تعطيل أو تقليص تغطية.

---

## [2026-12-09] — تنفيذ وإغلاق `RM-02`: الحفظ الدائم لمواضع تشغيل الفيديو عبر DataStore (`TD-001`)

### التغييرات المنفذة (ضمن النطاق المعتمد فقط)
- `app/src/main/java/com/example/data/preferences/LegacyFlutterPrefsMigrator.kt`:
  - إضافة مفتاح DataStore `UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON` (`video_playback_positions_v1`).
- `app/src/main/java/com/example/data/model/MediaModels.kt`:
  - إضافة نموذج `VideoPlaybackPositionEntry(positionMs, durationMs, updatedAtMs)`.
- `app/src/main/java/com/example/data/preferences/UserPreferencesRepository.kt`:
  - إضافة `VideoResumeBootstrapSnapshot` و`videoPlaybackPositionsFlow` ودوال القراءة والحفظ والمسح والتهذيب بحد أقصى `MAX_VIDEO_PLAYBACK_POSITIONS = 250` (LRU حسب `updatedAtMs`).
  - تطبيق المسح الذري لمواضع الفيديو عند تعطيل `rememberPlaybackPosition` في `savePlaybackBehavior(...)`، واستبعاد معرفات الفيديوهات المخفية من `VIDEO_IDENTITY_RECORDS_JSON`.
  - الإبقاء على `exportFullAppBackupJson()` و`importFullAppBackupJson()` دون تضمين مواضع الفيديو.
- `app/src/main/java/com/example/playback/VideoPlaybackEngine.kt`:
  - الإبقاء على `lastPositionsMs` كذاكرة سريعة مسندة بكتابة متسلسلة غير متصادمة (`persistenceScope` + `persistenceMutex` + `NonCancellable`).
  - منع الكتابة كل `250ms` واستبدالها بنقاط تحقق كل `5000ms` وإرجاء `350ms` لـ `seekTo`/`seekBy` وحفظ فوري عند الإيقاف المؤقت و`STATE_ENDED` وتبديل القائمة و`stopAndReleaseSession` و`flushPlaybackPosition`.
  - إضافة تحميل أولي غير حاجب للخيط الرئيسي (`ensureHydrated` دون `runBlocking`) مع معالجة التشغيل البارد قبل استئناف الموضع القديم والحفاظ على توافق `MediaSession`.
  - تطبيق عزل الخزنة (Option A: مواضع `Hidden Vault` في الذاكرة فقط ولا تُحفظ في DataStore ولا تدخل النسخ الاحتياطي) والتطبيع عند النهاية/المقاطع القصيرة وإلغاء الكتابات المعلقة عند إيقاف `rememberPlaybackPosition`.
- `app/src/main/java/com/example/playback/VideoPlaybackService.kt`:
  - استدعاء `VideoPlaybackEngine.flushPlaybackPosition(this)` في `onTaskRemoved` و`onDestroy`.
- `app/src/main/java/com/example/ui/SonvaApp.kt`:
  - استدعاء `flushPlaybackPosition(appContext)` في `ON_STOP`، ومزامنة `rememberPlaybackPosition` و`markKnownHiddenVideos` وتمرير `isHiddenVault`.
- `app/src/test/java/com/example/VideoPositionPersistenceRobolectricTest.kt` *(جديد)*:
  - إضافة `8` اختبارات Robolectric تغطي الاستمرارية عبر إعادة التشغيل البارد غير الحاجب، حفظ الفيديو الصادر عند التنقل في القائمة مع بدء التالي من `0L`، تفريغ `VideoPlaybackService`، تعطيل التذكّر، التطبيع، عزل `Hidden Vault`، حد `250` سجلاً واستبعاده من النسخ الاحتياطي، والحفظ المؤجل وإلغاؤه.

### حدود النطاق الموثّقة
- **مواضع `Hidden Vault`:** مستثناة من التخزين الدائم في DataStore ومن النسخ الاحتياطي وتبقى بالذاكرة فقط أثناء الجلسة.
- **هوية الملفات بعد النقل أو إعادة التسمية:** لم تُعدّل `VideoIdentityEngine`، وبقيت معالجة تغيّر `MediaStore ID` بعد النقل أو إعادة التسمية خارج نطاق `RM-02` وغير محلولة ضمنها.

### التحقق والنتائج
- `compile_applet`: نجح (`Build succeeded`).
- `./gradlew :app:testDebugUnitTest --console=plain`: نجحت **`37/37` حزمة — `213/213` اختباراً (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال **`57s`** (منها `8/8` اختبارات في `VideoPositionPersistenceRobolectricTest` خلال `1.37s`).
- اختبارات الأجهزة الفعلية: تبقى **`UNVERIFIED`** (الاختبارات المنفذة كلها اختبارات JVM / Robolectric).

---

## [2026-12-10] — تنفيذ وإغلاق `RM-03`: التفعيل التلقائي لمحرك الصوت عند اختيار غرفة Reverb (الجزء 1 من `TD-003`)

### التغييرات المنفذة
- `app/src/main/java/com/example/ui/sonva/SonvaAudioScreen.kt`:
  - استدعاء `ensurePegelEnabled()` داخل `onSelectReverb` في `SonvaAudioScreenContent` عندما يكون `room != ReverbRoom.NONE`.
  - تمرير `soundVm::mutate` مباشرة إلى `onMutateSound` في `SonvaAudioScreen` بحيث يفعّل اختيار أي غرفة Reverb (أو تشغيل المفتاح) محرك الصوت ومعالج `SonvaReverbAudioProcessor` تلقائياً، بينما لا يعيد إطفاء مفتاح Reverb (`ReverbRoom.NONE`) تشغيل المحرك إذا كان معطّلاً مسبقاً.
- `app/src/test/java/com/example/SonvaAudioIntegrationTest.kt`:
  - إضافة الاختبار 7 (`7 - Selecting a Reverb room or enabling Reverb switch while engine is disabled auto-activates engine and reverbProcessor`) للتحقق من تفعيل المحرك و`MediaEngineHolder.reverbProcessor` عند اختيار غرفة والمحرك مطفأ، وعدم إعادة التفعيل عند إطفاء المفتاح، ثم استعادة الغرفة وتفعيل المعالج عند إعادة تشغيل المفتاح.

### التحقق والنتائج
- `./gradlew :app:testDebugUnitTest --tests "com.example.SonvaAudioIntegrationTest" --tests "com.example.SonvaReverbAudioProcessorTest" --console=plain`:
  - **`SonvaAudioIntegrationTest`:** `7/7` ناجحة (`21.295s`).
  - **`SonvaReverbAudioProcessorTest`:** `3/3` ناجحة (`0.269s`).
- تم الحفاظ على `SonvaReverbAudioProcessor` وسلسلة معالجة PCM الحالية دون أي تغيير.

---

## [2026-12-10] — تنفيذ وإغلاق `RM-04` و`RM-06`: توحيد `visualizerStyle` وظل `MiniPlayer` الخارجي (إغلاق المرحلة 1)

### التغييرات المنفذة (`RM-04` — يغلق الجزء 2 من `TD-003`)
- `app/src/main/java/com/example/data/preferences/LegacyFlutterPrefsMigrator.kt`:
  - إضافة مفتاح DataStore المخصص `UserPrefKeys.CANVAS_VISUALIZER_STYLE` (`canvas_visualizer_style_v1`).
- `app/src/main/java/com/example/data/preferences/UserPreferencesRepository.kt`:
  - ترحيل `EQ_VISUALIZER_STYLE` غير تدميرياً إلى `CANVAS_VISUALIZER_STYLE` داخل `ensureMigrated()`.
  - إضافة `visualizerStyleFlow` بقراءة `CANVAS_VISUALIZER_STYLE` مع سقوط احتياطي إلى `EQ_VISUALIZER_STYLE`، وتحديث `equalizerStateFlow` لقراءة نفس الأولوية، وتحديث `saveVisualizerStyle(...)` للكتابة في `CANVAS_VISUALIZER_STYLE` فقط بعيداً عن مفاتيح `eq_*` القديمة.
- `app/src/main/java/com/example/ui/viewmodel/SonvaPlayerViewModel.kt` و`app/src/main/java/com/example/ui/sonva/SonvaAudioScreen.kt`:
  - إضافة `SonvaPlayerViewModel.visualizerStyle` وربط `SonvaAudioScreen` به مباشرة بدلاً من `playerVm.equalizerState`.
- `app/src/test/java/com/example/Phase1PreferencesPersistenceTest.kt` و`app/src/test/java/com/example/SonvaAudioIntegrationTest.kt`:
  - إضافة اختبار ترحيل `EQ_VISUALIZER_STYLE` -> `CANVAS_VISUALIZER_STYLE` والتحقق من تحديث `playerVm.visualizerStyle`.

### التغييرات المنفذة (`RM-06` — يغلق `TD-010`)
- `app/src/main/java/com/example/ui/components/MiniPlayer.kt`:
  - رفع `shadowElevation` إلى `8.dp * morphAlpha` لمطابقة البطاقات البارزة في SONVA مع تلاشي سلس أثناء التحول للمشغل الكامل.

### التحقق والنتائج
- `./gradlew :app:testDebugUnitTest --tests "com.example.Phase1PreferencesPersistenceTest" --tests "com.example.PegelPhase1StorageAndAssetsTest" --tests "com.example.SonvaAudioIntegrationTest" --tests "com.example.MiniPlayerMorphRobolectricTest" --tests "com.example.SonvaUiRobolectricTest" --console=plain`:
  - **نجاح `33/33` اختباراً عبر 5 حزم** (`Phase1PreferencesPersistenceTest` `8/8`، `PegelPhase1StorageAndAssetsTest` `7/7`، `SonvaAudioIntegrationTest` `7/7`، `MiniPlayerMorphRobolectricTest` `3/3`، `SonvaUiRobolectricTest` `8/8`).

---

## [2026-12-10] — تنفيذ وإغلاق دورة الأنظمة الذكية: `RM-16` (`Canvas`) + `RM-14` (`SonvaEventBus`) + `RM-17` (`Aura Foundation`) + `RM-18` (`Aura Intelligence`)

### التغييرات المنفذة (`RM-16` — تطوير `Canvas`)
- `MediaModels.kt`: إضافة `CanvasSmoothingPreset` (`SNAPPY`, `BALANCED`, `SILKY`), `CanvasFrequencyTilt` (`NEUTRAL`, `BASS_FOCUS`, `VOCAL_CLEAR`, `AIRY_TREBLE`), `CanvasRefreshRateMode` (`STANDARD_60HZ`, `ECO_30HZ`), `CanvasSettings`, و`CanvasPerformanceSnapshot`.
- `LegacyFlutterPrefsMigrator.kt` و`UserPreferencesRepository.kt`: تخزين `CANVAS_SETTINGS_JSON` الدائم في DataStore وتدفق `canvasSettingsFlow` ودالة `resetCanvasSettings()`.
- `AndroidVisualizerEngine.kt` و`SonvaPlayerViewModel.kt`: تطبيق إعدادات السلاسة وميل التردد والحساسية وتقييد معدل التحديث (`60Hz/30Hz`) عبر `updateConfig(CanvasSettings)` وتصدير قياس الأداء الحي `telemetry: StateFlow<CanvasPerformanceSnapshot>`.
- `SonvaAudioComponents.kt`, `ProAudioVisualizer.kt`, `SonvaMetallicSheets.kt`, `SonvaAudioScreen.kt`, `SonvaAudioStrings.kt`: تعليق حلقات الرسم عبر `snapshotFlow` + `Channel.CONFLATED` عند السكون أو الخلفية أو تبديل التبويبات دون استهلاك إطار مستمر، وإضافة `SonvaCanvasTuningSheet` المعدنية مع زر ضبط مباشر في بطاقة الطيف.

### التغييرات المنفذة (`RM-14` — `SonvaEventBus`)
- `playback/events/SonvaEventBus.kt` *(جديد)*: ناقل `MutableSharedFlow(replay = 0, extraBufferCapacity = 64, onBufferOverflow = DROP_OLDEST)` مع `SonvaDomainEvent`, `TransitionReason`, و`PauseOrigin`.
- `MediaEngineHolder.kt`: بث أحداث بدء/إكمال/تخطي المقاطع الصوتية مع تتبع نافذة الاستماع والتفريق بين التخطي اليدوي والتوقف القسري الخارجي (`pause(isForcedExternal = true)` مع `@JvmOverloads`)، وبث `FavoriteToggled` و`AudioProfileApplied` و`OutputDeviceChanged`.
- `VideoPlaybackEngine.kt`, `SonvaLibraryViewModel.kt`, `SonvaApp.kt`: إيقاف الصوت عند بدء الفيديو بـ `isForcedExternal = true`، وبث `VideoSessionRecorded` و`ScreenVisited` (مع **استثناء صريح وكامل** لمحتوى وجلسات `Hidden Vault`)، و`MediaLibrarySynced`.

### التغييرات المنفذة (`RM-17` & `RM-18` — `SONVA Aura` المحلي 100%)
- `data/aura/AuraModels.kt`, `AuraDatabase.kt`, `AuraTimeAnalyzer.kt`, `AuraRepository.kt` *(جديد)*: قاعدة بيانات `sonva_aura.db` (`Room`: `AuraEventEntity` بحد 500 و`AuraSessionEntity` بحد 150)، التحليل الزمني (فترات اليوم + أيام الأسبوع/نهاية الأسبوع)، تجميع الجلسات خلال نافذة 15 دقيقة، حجب الخزنة المخفية، واحترام `AURA_LEARNING_ENABLED`.
- `data/aura/AuraPreferenceEngine.kt` *(جديد)*: تسجيل التفضيلات المضاد للتلويث (تجاهل `FORCED_EXTERNAL` والتوقفات `< 10s`، عدم رفع أو خفض المسار من حدث واحد، تراجع أولوية غير المفضلات عند `>= 2` تخطٍ متعمد، حماية المفضلات الصريحة، واحترام بروفايلات السماعة المربوطة صراحةً) مع توليد حتى 3 اقتراحات مفسرة (`Apply` / `Dismiss`).
- `ui/viewmodel/SonvaAuraViewModel.kt`, `ui/screens/AuraProfileScreen.kt` *(جديد)*, `SonvaRoutes.kt` (`AuraRoute`), `SonvaStrings.kt` (AR/EN/FR), `SettingsScreens.kt` (`settings_aura_tile`), `MusicLibraryScreen.kt` / `HomeScreen.kt` (`AuraPlaylistSuggestionStrip`): واجهة Aura كاملة وضوابط Pause Learning وReset All Aura Data وتطبيق الاقتراحات بموافقة المستخدم الصريحة فقط.

### التحقق والنتائج
- `compile_applet`: **نجح (`Build succeeded - the applet is compiled`)**.
- `./gradlew :app:testDebugUnitTest --tests "com.example.CanvasVisualizerEnhancementsTest" --tests "com.example.AuraFoundationAndIntelligenceTest" --tests "com.example.SonvaAudioIntegrationTest" --tests "com.example.SonvaUiRobolectricTest" --tests "com.example.Phase1PreferencesPersistenceTest" --tests "com.example.SonvaReverbAudioProcessorTest" --tests "com.example.VideoPositionPersistenceRobolectricTest" --tests "com.example.MiniPlayerMorphRobolectricTest" --console=plain`:
  - **نجاح `47/47` اختباراً عبر 8 حزم (`0` فشل، `0` أخطاء، `0` تجاوز)** (`CanvasVisualizerEnhancementsTest` `5/5`، `AuraFoundationAndIntelligenceTest` `5/5`، `SonvaAudioIntegrationTest` `7/7`، `SonvaUiRobolectricTest` `8/8`، `Phase1PreferencesPersistenceTest` `8/8`، `SonvaReverbAudioProcessorTest` `3/3`، `VideoPositionPersistenceRobolectricTest` `8/8`، `MiniPlayerMorphRobolectricTest` `3/3`).
- اختبارات الأجهزة الفعلية: تبقى **`UNVERIFIED`** (لم يتوفر Emulator/ADB في بيئة الخادم).

---

## [2026-12-10] — تنفيذ وإغلاق `RM-05`: توطين إشعارات الصوت و`Echo` بالكامل (AR / EN / FR)

### التغييرات المنفذة
- `app/src/main/java/com/example/ui/i18n/SonvaStrings.kt`:
  - إضافة مفاتيح توطين إشعارات الصوت و`Echo` في `SonvaProStrings` وتمريرها عبر `SonvaStrings` لجميع اللغات (`ArabicSonvaStrings`، `EnglishSonvaStrings`، `FrenchSonvaStrings`): أسماء وأوصاف قنوات التشغيل (`media_playback_channel_v2`) وقنوات `Echo` الصوتية والصامتة، حالة الاستعداد (`notifAudioStandbyStatus`)، حالات التشغيل (`Paused` / `Buffering` / `Now Playing`)، أسماء أزرار التحكم (`Play` / `Pause` / `Next` / `Previous`)، نصوص تنبيه المسار المفرد والمتعدد (مع الصيغ الجمعية العربية لـ 2 و3–10 و11+)، وبدائل المقطع/الفنان غير المعروف.
- `app/src/main/java/com/example/playback/EchoNotificationLocalizer.kt` *(جديد)*:
  - مركز توطين قنوات ونصوص إشعارات الصوت المتوافق مع `UserPreferencesRepository.languageFlow`، مع ذاكرة سريعة مخبّأة (`sonva_notif_lang_cache_v1`) لحالات البدء المتزامن في الخدمات.
  - تحديث أسماء وأوصاف القنوات القائمة موضعياً عبر `NotificationManager.createNotificationChannel(...)` دون حذف أي قناة أو إعادة ضبط تفضيلات المستخدم (الأهمية، الصوت، الشارة، الاهتزاز، الإضاءة، القفل)، ومنع إنشاء قنوات مكررة أو غير مستخدمة.
- `app/src/main/java/com/example/playback/NewAudioMonitorWorker.kt`:
  - ربط `NewAudioNotificationHelper` بلغة التطبيق المختارة عبر `EchoNotificationLocalizer` وتوطين عنوان الإشعار ومحتواه والـ `subText` وقنوات `sonva_new_audio_aura_0/1/2` و`sonva_new_audio_silent` مع الحفاظ على معرف الإشعار `4100` و`PendingIntent` وسلوك الخط الأساسي.
- `app/src/main/java/com/example/playback/PlaybackService.kt`:
  - مراقبة `UserPreferencesRepository.languageFlow` داخل `serviceScope` (تُلغى بأمان في `onDestroy()`) لتحديث القناة وتفضيلات `MediaSession` (`addToFavorites`/`removeFromFavorites`، `repeatOff`/`repeatOne`/`repeatAll`) وإشعار التشغيل النشط أو إشعار الاستعداد فقط عند وجود إشعار معروض دون إرسال إشعارات زائدة في وضع الخمول.
  - إضافة `SonvaAudioMediaNotificationProvider` المشتق من `DefaultMediaNotificationProvider` لتوطين أزرار النقل القياسية (`Previous`/`Play`/`Pause`/`Next`) وحالة التشغيل (`subText`) والبدائل المجهولة مع الحفاظ على `CHANNEL_ID` و`NOTIFICATION_ID = 1001`.
- `app/src/main/java/com/example/data/preferences/UserPreferencesRepository.kt` و`app/src/main/java/com/example/playback/MediaEngineHolder.kt`:
  - مزامنة `EchoNotificationLocalizer` والقنوات الموجودة عند القراءة والتغيير والاستيراد (`setLanguage`، `setWelcomeCompleted`، `importFullAppBackupJson`)، وتصفير الذاكرة المخبّأة في `resetForTesting` / `setInstanceForTesting(null)`.
- `app/src/test/java/com/example/EchoNotificationLocalizationTest.kt` *(جديد)*:
  - إضافة 5 اختبارات Robolectric مركّزة تغطي نصوص `Echo` المفردة والمتعددة والمجهولة في AR/EN/FR، حفظ تفضيلات القنوات دون تكرار أو حذف، توطين قناة وإشعار وأزرار `PlaybackService`، التبديل الحي للغة دون إشعارات خاملة زائدة، وحالات `Favorite`/`Repeat`/`Pause` وتعطيل إشعارات `Echo`.

### التحقق والنتائج
- `compile_applet`: **نجح (`Build succeeded - the applet is compiled`)**.
- `./gradlew :app:testDebugUnitTest --tests "com.example.EchoNotificationLocalizationTest" --tests "com.example.PlaybackMediaSessionNotificationTest" --console=plain`:
  - **نجح `9/9` اختبارات عبر الحزمتين (`0` فشل، `0` أخطاء، `0` تجاوز)** (`EchoNotificationLocalizationTest` `5/5` في `10.746s`، `PlaybackMediaSessionNotificationTest` `4/4` في `0.312s`).
- اختبارات الأجهزة الفعلية: تبقى **`UNVERIFIED`** (لم يتوفر Emulator/ADB في بيئة الخادم).

---

## [2026-12-10] — تنفيذ وإغلاق `RM-07`: حفظ تفضيلات `Verse` الدائم وتوضيح الروابط الخارجية (`TD-012`)

### التغييرات المنفذة
- `app/src/main/java/com/example/data/model/MediaModels.kt`:
  - إضافة نموذج `VerseTrackPreferences(syncOffsetMs, fontScaleLevel, updatedAtMs)` مع الحدود المعتمدة (`[-15_000L, +15_000L]` و`0..2` الافتراضي `1`)، ودالة `resolveTrackKey(track: AudioTrack?)` لاشتقاق معرّف مستقر للمقطع (`AudioTrack.id` أولاً ثم احتياطات `__uri__:` / `__path__:` / `__meta__:` الآمنة، أو `null` عند غياب أي هوية موثوقة).
- `app/src/main/java/com/example/data/preferences/LegacyFlutterPrefsMigrator.kt` و`UserPreferencesRepository.kt`:
  - إضافة مفتاح DataStore `UserPrefKeys.VERSE_TRACK_PREFERENCES_JSON` (`verse_track_preferences_v1`) وتدفق `verseTrackPreferencesFlow` ودوال القراءة والحفظ والتحديث (`getVerseTrackPreferences`, `updateVerseSyncOffset`, `updateVerseFontScaleLevel`, `saveVerseTrackPreferences`).
  - تطبيق كتابة ذرية تتجنب الكتابات غير الضرورية عند ثبات القيم، وتزيل السجل عند عودته إلى الافتراضي (`isDefault`)، وتقلّم المخزون عند تجاوز `MAX_VERSE_TRACK_PREFERENCES = 500` بالأحدث استخداماً دون مساس بصيغة النسخ الاحتياطي `v1`.
- `app/src/main/java/com/example/ui/viewmodel/SonvaPlayerViewModel.kt`:
  - توسيع `LyricsUiState` بـ `syncOffsetMs` و`fontScaleLevel` مع قيم افتراضية متوافقة رجعياً، وإضافة `verseTrackPreferences: StateFlow<Map<String, VerseTrackPreferences>>` بدمج متفائل (`PendingVerseOverride` بأرقام تسلسل أحادية الاتجاه و`withContext(NonCancellable)`) وقراءة متزامنة في `versePreferencesForTrack` وإلغاء مهام `lyricsLoadJob` السابقة عند التبديل السريع بين المقاطع.
- `app/src/main/java/com/example/ui/SonvaApp.kt` و`app/src/main/java/com/example/ui/screens/MusicPlayerScreen.kt`:
  - ربط `LyricsRoute` بتفضيلات المقطع من `playerVm.verseTrackPreferences` وردود الفعل الفورية للحفظ؛ وتطبيق `lyricsState.syncOffsetMs` على معاينة الكلمات الحية داخل `MusicPlayerScreen` في الوضعين العمودي والأفقي.
- `app/src/main/java/com/example/ui/i18n/SonvaStrings.kt` و`app/src/main/java/com/example/ui/screens/LyricsScreens.kt`:
  - ربط حالة الإزاحة وحجم الخط في `LyricsScreen` بتفضيلات المقطع المستمرة مع استرجاع كل مقطع بشكل مستقل عند تبديل المقاطع أو إغلاق الشاشة/التطبيق.
  - توضيح تسميات البحث والترجمة الخارجية عبر العربية والإنجليزية والفرنسية (`Search Google (External)` / `بحث Google (رابط خارجي)` / `Google (lien externe)`، و`Genius` و`Translate via Google (External)`) مع أيقونة `OpenInNew` وإدراج خيار الترجمة في قائمة الثلاث نقاط دون تغيير الروابط الخارجية أو إعادة تصميم الشاشة.
- `app/src/test/java/com/example/VersePreferencesPersistenceTest.kt` *(جديد)*:
  - إضافة `5` اختبارات Robolectric تغطي: الحفظ والاستعادة عبر إعادة إنشاء `UserPreferencesRepository` ومنع الكتابات المكررة؛ سلامة هوية المقطع والبيانات الناقصة/الخالية؛ صمود `SonvaPlayerViewModel` عبر محاكاة قتل العملية والتبديل السريع؛ سلوك واجهة `LyricsScreen` وحساب `onSeekTo` مع الإزاحة؛ ووضوح تسميات الروابط الخارجية عبر AR/EN/FR وبقاء عناوين URL نفسها.

### التحقق والنتائج
- `compile_applet`: **نجح (`Build succeeded - the applet is compiled`)**.
- `./gradlew :app:testDebugUnitTest --tests "com.example.VersePreferencesPersistenceTest" --tests "com.example.FourScreensThemeAndProFeaturesRobolectricTest" --tests "com.example.MusicPlayerRobolectricTest" --tests "com.example.SonvaUiRobolectricTest" --tests "com.example.Phase1PreferencesPersistenceTest" --console=plain`:
  - **نجح `33/33` اختباراً عبر 5 حزم (`0` فشل، `0` أخطاء، `0` تجاوز)** (`VersePreferencesPersistenceTest` `5/5` في `18.902s`، `FourScreensThemeAndProFeaturesRobolectricTest` `6/6` في `3.680s`، `MusicPlayerRobolectricTest` `6/6` في `3.227s`، `SonvaUiRobolectricTest` `8/8` في `2.555s`، `Phase1PreferencesPersistenceTest` `8/8` في `0.429s`).
- اختبارات الأجهزة الفعلية: تبقى **`UNVERIFIED`** (لا يتوفر Emulator/ADB في بيئة الخادم).

---

## [2026-12-10] — تنفيذ وإغلاق `RM-09`: تحسينات انتقال المشغّل وتنسيق المقاطعات (`TD-008`)

### التغييرات المنفذة
- `app/src/main/java/com/example/ui/navigation/PlayerTransitionCoordinator.kt` *(جديد)*:
  - توحيد حسم الاتجاه في `resolveAppRequestedOrientation(...)` عبر حالات `VideoPlayerRoute` (مع أولوية `videoLandscapeOverride` على `videoAutoRotateFullscreen`) و`MusicPlayerRoute` / `isExpandedMusicPlayer` وباقي الشاشات المقفلة عمودياً.
  - إضافة `resolveVideoForPlayerRoute(...)` لمنع تمرير `VideoItem` قديم لا يطابق `routeVideoId` أثناء إعادة الإنشاء أو التحديث غير المتزامن.
  - إضافة `evaluateVideoRouteNavigation(...)` و`navigateSingleTopRoute(...)` لمنع الدفع المكرر لمسار الفيديو والانتقال المتكرر للشاشات الفرعية عند النقر المزدوج.
- `app/src/main/java/com/example/MainActivity.kt`:
  - قصر فرض `ActivityInfo.SCREEN_ORIENTATION_PORTRAIT` في `onCreate` على البداية الباردة (`savedInstanceState == null`) مع الحفاظ على استعادة توجيه المسار النشط عند إعادة إنشاء الـ Activity.
- `app/src/main/java/com/example/ui/components/MiniPlayerMorph.kt`:
  - معالجة سباقات التحول ووميض الإطار الفارغ في `MiniPlayerMorphState` عبر متتبّع المهام التسلسلي (`animationJob` / `animationSeq`) و`snappedCollapsedSync` بحيث يصبح `progress = 0f` و`isActive = false` لحظياً فور استدعاء `snapCollapsed()`، وإضافة انهيار تلقائي في `SonvaMorphPlayerOverlay` عندما يصبح `currentTrack == null`.
- `app/src/main/java/com/example/playback/VideoPlaybackEngine.kt` و`MediaEngineHolder.kt` و`SonvaPlayerViewModel.kt`:
  - جعل `VideoPlaybackEngine.openAndPlay(..., forceRestart = false)` متكرراً آمناً دون إعادة تهيئة أو مسح حالة الجلسة للفيديو النشط نفسه، مع إلغاء `pendingPlaybackPrepareJob` وإيقاف `playWhenReady` في `pauseIfPlaying()` ومنع بدء خدمة الخلفية لمقاطع الخزنة.
  - تعديل `MediaEngineHolder.loadQueue` لإيقاف الفيديو فقط عند `autoPlay == true`، وتأكيد `PauseOrigin.USER` عند الإيقاف في `togglePlayPause()`، وتمرير `isHiddenVault` و`forceRestart` في `SonvaPlayerViewModel.openVideo(...)`.
- `app/src/main/java/com/example/ui/screens/VideoPlayerScreen.kt` و`ui/SonvaApp.kt`:
  - إسناد إدارة الاتجاه مركزياً لـ `SonvaApp` عبر `manageOrientationLocally = false` ومنع `DisposableEffect.onDispose` المؤخرة في `VideoPlayerScreen` من طمس اتجاه المسار التالي.
  - تطبيق `EnterTransition.None` لمسار `VideoPlayerRoute` في `NavHost` للقضاء على وميض الخلفية، واستبعاد `MusicPlayerRoute` عن تراكب `SonvaMorphPlayerOverlay` دون حذف أي مسار، وانهيار `morphState` لحظياً قبل أي تنقل، وقراءة أحدث حالة فيديو في `onBack`.
- `app/src/test/java/com/example/PlayerTransitionAndInterruptionTest.kt` *(جديد)*:
  - إضافة `10` اختبارات تغطي الاتجاه، منع البيانات القديمة، منع دفع المسارات المكرر، تصفير `snapCollapsed()` الفوري وانهيار غياب المقطع، عدم إعادة تهيئة الفيديو النشط، عدم مقاطعة الفيديو في `loadQueue(autoPlay = false)`، إلغاء التحضير المعلّق، صون اتجاه المضيف عند `onDispose`، وإيقاف الموسيقى عند بدء الفيديو.

### التحقق والنتائج
- `compile_applet`: **نجح (`Build succeeded - the applet is compiled`)**.
- `./gradlew :app:testDebugUnitTest --tests "com.example.PlayerTransitionAndInterruptionTest" --tests "com.example.OrientationLockRobolectricTest" --tests "com.example.MiniPlayerMorphRobolectricTest" --tests "com.example.PlayitVideoPlayerRobolectricTest" --tests "com.example.StartupActivityRecreationRobolectricTest" --tests "com.example.VideoPositionPersistenceRobolectricTest" --console=plain`:
  - **نجح `29/29` اختباراً عبر 6 حزم (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `35s`.
- اختبارات الأجهزة الفعلية: تبقى **`UNVERIFIED`** (لا يتوفر Emulator/ADB في بيئة الخادم).

---

## [2026-12-10] — المراجعة الهندسية النهائية وتصحيحات `RM-09` (Final Engineering Review & Correction)

### العيوب المكتشفة والتصحيحات المنفذة
- `app/src/main/java/com/example/ui/navigation/PlayerTransitionCoordinator.kt`:
  - **الإصلاح الإلزامي المعتمد:** تصحيح السقوط النهائي في `resolveVideoForPlayerRoute(...)` ليعيد `null` بدلاً من إعادة `libraryVideo` عند عدم تطابق أي من `libraryVideo` أو `stateVideo` أو `engineVideo` مع `routeVideoId`، مع الإبقاء على الأولوية الصارمة (`libraryVideo` ثم `stateVideo` ثم `engineVideo`).
- `app/src/main/java/com/example/playback/VideoPlaybackEngine.kt`:
  - معالجة سباق التحضير المؤجّل عند التشغيل البارد: إضافة `pendingDeferredPositionRestore` بحيث إذا ألغى `pauseIfPlaying()` مهمة التحضير المؤجّل قبل اكتمال `hydration` والقفز لموضع الاستئناف، لا يقوم `openAndPlay(forceRestart = false)` أو `togglePlayPause()` بتجاهل الموضع المحفوظ ولا يسجّل `captureCurrentPositionLocked` موضع `0L` فوق القيمة المحفوظة.
  - عزل خدمة الخلفية وجلسة الوسائط للخزنة المخفية: إضافة `stopBackgroundServiceAndSession(ctx)` وتطبيقها عند فتح أو انتقال فيديو `Hidden Vault` أو تعطيل التشغيل بالخلفية لضمان إيقاف `VideoPlaybackService` وتحرير `mediaSession` فوراً وعدم تسرب بيانات الفيديو المخفي إلى الإشعار أو جلسة الوسائط.
- `app/src/main/java/com/example/playback/VideoPlaybackService.kt`:
  - إصلاح استثناء محتمل (`IllegalArgumentException: session not found`) في `onDestroy()` عبر التحقق من `session in getSessions()` مع `runCatching` قبل `removeSession(session)` و`session.release()` عند تحرير الجلسة مسبقاً من المحرك.
- `app/src/main/java/com/example/ui/components/MiniPlayerMorph.kt`:
  - تتبّع `pendingDragProgress` بشكل متزامن عبر `onDragStart` / `onDragDelta` لتفادي ضياع الإزاحات المتلاحقة قبل تنفيذ الـ coroutine، وحراسة `onDragDelta` و`onDragEnd` و`onDragCancel` ضد الحالة الخاملة أو بعد `snapCollapsed()` حتى لا يعيد إلغاء السحب تفعيل التراكب المنهار.
- `app/src/main/java/com/example/ui/SonvaApp.kt`:
  - تقييد تصفير `videoLandscapeOverride` و`LaunchedEffect` الخاص بتوجيه الشاشة بشرط `currentBackStackEntry != null` لتجنب مسح حالة الدوران أو فرض `PORTRAIT` مبكراً قبل تركيب مسار `NavHost` المستعاد بعد إعادة إنشاء الـ `Activity`.
  - إضافة إيقاف فوري لجلسة الفيديو النشطة داخل `VideoPlayerRoute` عند فقدان تخويل التشغيل في `Hidden Vault` (`route.fromHiddenVault && !authorizedToPlay`).
- `app/src/test/java/com/example/PlayerTransitionAndInterruptionTest.kt`:
  - إضافة `4` اختبارات تراجع جديدة (ليصبح الإجمالي `14` اختباراً في الحزمة): اختبار التراجع الإلزامي لعودة `null` عند وجود `libraryVideo` غير مطابق للمعرف وعدم تطابق `stateVideo` و`engineVideo` (مع الاحتفاظ باختبارات الأولوية الكاملة)، واختبار تجاهل `onDragCancel`/`onDragEnd` بعد `snapCollapsed()` أثناء السحب، واختبار حفظ موضع الاستئناف بعد إلغاء التحضير المؤجّل وإعادة الفتح بـ `forceRestart = false`، واختبار تحرير `VideoPlaybackService`/`MediaSession` عند الانتقال إلى `Hidden Vault`.

### التحقق والنتائج
- `compile_applet`: **نجح (`Build succeeded - the applet is compiled`)**.
- `./gradlew :app:testDebugUnitTest --tests "com.example.PlayerTransitionAndInterruptionTest" --tests "com.example.OrientationLockRobolectricTest" --tests "com.example.MiniPlayerMorphRobolectricTest" --tests "com.example.PlayitVideoPlayerRobolectricTest" --tests "com.example.StartupActivityRecreationRobolectricTest" --tests "com.example.VideoPositionPersistenceRobolectricTest" --tests "com.example.PlaybackMediaSessionNotificationTest" --tests "com.example.VideosAndHiddenVaultRobolectricTest" --rerun --console=plain`:
  - **نجح `43/43` اختباراً عبر 8 حزم (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `46s`:
    - `PlayerTransitionAndInterruptionTest`: `14/14` (`20.297s`)
    - `OrientationLockRobolectricTest`: `3/3` (`2.553s`)
    - `MiniPlayerMorphRobolectricTest`: `3/3` (`1.630s`)
    - `PlayitVideoPlayerRobolectricTest`: `3/3` (`1.811s`)
    - `StartupActivityRecreationRobolectricTest`: `2/2` (`1.671s`)
    - `VideoPositionPersistenceRobolectricTest`: `8/8` (`1.928s`)
    - `PlaybackMediaSessionNotificationTest`: `4/4` (`0.439s`)
    - `VideosAndHiddenVaultRobolectricTest`: `6/6` (`3.049s`)
- اختبارات الأجهزة الفعلية: تبقى **`UNVERIFIED`** (لا يتوفر Emulator/ADB في بيئة الخادم).

---

## [2026-12-10] — إغلاق الفجوات النهائية المستهدفة لـ `RM-09` (Final Targeted Gap Closure)

### الفجوات الثلاث المُغلقة والتعديلات المنفذة
- **الفجوة 1 (حرجة — إيقاف تشغيل `Hidden Vault` فورياً وبلا شرط عند `ON_STOP`):**
  - `app/src/main/java/com/example/ui/SonvaApp.kt`: إيقاف جلسة الفيديو النشطة داخل `LifecycleEventEffect(Lifecycle.Event.ON_STOP)` عندما تكون الجلسة الحالية أو المسار الحالي تابعاً لـ `Hidden Vault` (`navController.currentBackStackEntry` أو `VideoPlaybackEngine.isCurrentSessionHiddenVault()`) مع وجود جلسة/مشغّل نشط (`VideoPlaybackEngine.hasActiveSessionOrPlayer()`), **بلا أي اعتماد على `vaultLockState.isUnlocked` أو `collectAsStateWithLifecycle()`** لمنع أي سباق مع تحديث حالة القفل (`isAuthenticatingPrompt` أو العمليات غير المتزامنة) ودون المساس بتشغيل الخلفية للفيديوهات العادية.
  - `app/src/main/java/com/example/ui/viewmodel/VideoLibraryController.kt`: إضافة `@VisibleForTesting @Volatile internal var defaultSealerForTesting: KeystoreSealer? = null` لتسهيل اختبار `Hidden Vault` تحت Robolectric.
- **الفجوة 2 (منع الاتجاه العمودي المؤقت أثناء إعادة إنشاء العملية قبل تحميل DataStore):**
  - `app/src/main/java/com/example/ui/navigation/PlayerTransitionCoordinator.kt`: إضافة `resolveAppRequestedOrientationOrNull(...)` التي تعيد `null` عندما يكون `isVideoPlayerRoute && videoAutoRotateFullscreen == null && videoLandscapeOverride == null` للتمييز بين حالة التحميل الأولية وقيمة `false` المحفوظة فعلياً، مع الإبقاء على `videoLandscapeOverride` كأولوية عليا وتفويض `resolveAppRequestedOrientation(...)` إليها مع السقوط الافتراضي إلى `SCREEN_ORIENTATION_PORTRAIT`.
  - `app/src/main/java/com/example/ui/viewmodel/SonvaLibraryViewModel.kt`: إضافة `playbackBehaviorLoaded: StateFlow<PlaybackBehaviorSettings?>` بقيمة مبدئية `null` (`SharingStarted.Eagerly`) واشتقاق `playbackBehavior` منه.
  - `app/src/main/java/com/example/ui/SonvaApp.kt`: قراءة `playbackBehaviorLoaded`، والتقاط `entrySnapshot = currentBackStackEntry` و`autoRotateSetting = playbackBehaviorLoaded?.videoAutoRotateFullscreen` كمتغيرين ثابتين قبل تأثيرات التوجيه، وتخطي التحديث عند `entrySnapshot == null` أو عودة `null` من `resolveAppRequestedOrientationOrNull(...)` (مع إضافة `testStartDestination: Any? = null` للاختبار المرجعي فقط).
  - `app/src/main/java/com/example/ui/screens/VideoPlayerScreen.kt`: إضافة `LaunchedEffect(autoRotateFullscreen, isLandscapeOverride)` لمزامنة `localLandscape` عند تغيّر `autoRotateFullscreen` بعد التحميل إذا لم يكن هناك تخطٍ يدوي (`isLandscapeOverride == null`).
- **الفجوة 3 (تأمين الانتقال السريع بين جلسات الخلفية والتمزق المتأخر للخدمة):**
  - `app/src/main/java/com/example/playback/VideoPlaybackEngine.kt`: إضافة `sessionLock` للمزامنة حول `ensureServiceStarted`، `stopBackgroundServiceAndSession`، `attachSession`، `detachSession(session: MediaSession? = null)` (التحقق بالهوية `mediaSession === session` لمنع طمس الجلسة الجديدة بسبب `onDestroy` متأخر)، `stopAndReleaseSession`، و`simulateProcessDeathResetForTesting`؛ وإضافة `isCurrentSessionHiddenVault()` و`hasActiveSessionOrPlayer()`.
  - `app/src/main/java/com/example/playback/VideoPlaybackService.kt`: إضافة معرّف جلسة تسلسلي فريد (`sonva_video_session_<seq>`) عبر `AtomicInteger` لتفادي تعارض Media3 (`Session ID must be unique`) أثناء إعادة البدء السريع، وحراسة `onCreate()` ضد جلسات `Hidden Vault`، وتنظيف/فصل أي `mediaSession` قديم غير مطابق في `onStartCommand()` قبل إنشاء جلسة جديدة، وتمرير `localSession` إلى `VideoPlaybackEngine.detachSession(localSession)` في `onDestroy()`.
- **الاختبارات (`app/src/test/java/com/example/PlayerTransitionAndInterruptionTest.kt`):**
  - إضافة `6` اختبارات تراجع جديدة (ليصبح الإجمالي **`20`** اختباراً في الحزمة) تغطي `resolveAppRequestedOrientationOrNull`، منع الاتجاه العمودي المؤقت أثناء تحميل DataStore لـ `VideoPlayerRoute`، إيقاف `Hidden Vault` فورياً في `ON_STOP` قبل `ON_START` دون استئناف تلقائي، الإيقاف غير المشروط لـ `Hidden Vault` على `ON_STOP` حتى عندما يبقى `vaultLockState.isUnlocked == true`، بقاء التشغيل الخلفي للفيديو العادي عبر `ON_STOP`، وثبات الجلسة الحية عند الانتقال السريع `normal(bg) -> hidden -> normal(bg)` و`onDestroy` المتأخر.

### التحقق والنتائج
- `compile_applet`: **نجح (`Build succeeded - the applet is compiled`)**.
- `./gradlew :app:testDebugUnitTest --tests "com.example.PlayerTransitionAndInterruptionTest" --tests "com.example.OrientationLockRobolectricTest" --tests "com.example.MiniPlayerMorphRobolectricTest" --tests "com.example.PlayitVideoPlayerRobolectricTest" --tests "com.example.StartupActivityRecreationRobolectricTest" --tests "com.example.VideoPositionPersistenceRobolectricTest" --tests "com.example.PlaybackMediaSessionNotificationTest" --tests "com.example.VideosAndHiddenVaultRobolectricTest" --rerun --console=plain`:
  - **نجح `49/49` اختباراً عبر 8 حزم (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `1m 20s`:
    - `PlayerTransitionAndInterruptionTest`: `20/20` (`37.188s`)
    - `OrientationLockRobolectricTest`: `3/3` (`1.817s`)
    - `MiniPlayerMorphRobolectricTest`: `3/3` (`1.336s`)
    - `PlayitVideoPlayerRobolectricTest`: `3/3` (`2.452s`)
    - `StartupActivityRecreationRobolectricTest`: `2/2` (`1.791s`)
    - `VideoPositionPersistenceRobolectricTest`: `8/8` (`1.725s`)
    - `PlaybackMediaSessionNotificationTest`: `4/4` (`0.426s`)
    - `VideosAndHiddenVaultRobolectricTest`: `6/6` (`3.149s`)
- اختبارات الأجهزة الفعلية: تبقى **`UNVERIFIED`** (لا يتوفر Emulator/ADB في بيئة الخادم).

---

## [2026-12-10] — تنفيذ وإغلاق `RM-10`: اتساق التفضيلات والطابور وتوضيح ملكية التخزين (`TD-007`)

### التغييرات المنفذة (ضمن النطاق المعتمد فقط)
- **ملكية واضحة وحيدة للبيانات الدائمة وجلسات التشغيل:**
  - `app/src/main/java/com/example/data/preferences/LegacyFlutterPrefsMigrator.kt`: إضافة مفتاح `UserPrefKeys.LEGACY_MEDIA_FAVS_MIGRATED` (`legacy_media_favs_migrated_v1`) لتوثيق إتمام الترحيل الفردي لمفضلات `media_prefs` القديمة دون حذف البيانات القديمة.
  - `app/src/main/java/com/example/data/preferences/MediaPreferences.kt`: حصر الدور المعتمد لـ `media_prefs` في حالة جلسة التشغيل والنقل السريعة (`last_queue`, `last_queue_source`, `last_index`, `last_position_ms`, `repeat_mode`, `shuffle_mode`)؛ وإضافة `PlaybackSessionSnapshot`، و`loadPlaybackSessionReady(context)`، و`savePlaybackProgress(context, index, positionMs)` (كتابة ذرية مجمّعة لـ `last_index` و`last_position_ms`)، و`loadFavoritesIfPresent(context)`؛ وتعليم `saveFavorites`/`loadFavorites` بـ `@Deprecated` مع مزامنة جميع دوال القراءة والكتابة تحت `queueMigrationLock`.
  - `app/src/main/java/com/example/data/preferences/UserPreferencesRepository.kt`:
    - جعل `sonva_prefs` DataStore المالك المرجعي الوحيد لـ `FAVORITE_IDS` وجميع التفضيلات الدائمة، وإزالة الكتابات المزدوجة إلى `MediaPreferences.saveFavorites` في `syncFavorites()` و`importFullAppBackupJson()`.
    - توحيد `applyInPlaceMigrations(prefs)` (تشمل `LegacyFlutterPrefsMigrator.migrateInto` وترحيل `EQ_VISUALIZER_STYLE` وترحيل `media_prefs.favorites_ids` لمرة واحدة غير تدميرية فقط عند غياب `FAVORITE_IDS` وعدم ضبط `LEGACY_MEDIA_FAVS_MIGRATED`) واستدعاؤها في `ensureMigrated()` و`resolveAndMarkStartupState()` وعمليات المفضلات.
    - تحديث `resolveFavoriteIds(prefs)` في `favoriteIdsFlow` و`exportFullAppBackupJson()` بحيث لا تعود القيم الفارغة الصريحة (`emptySet()`) إلى `media_prefs` القديمة.
    - إضافة دوال ذرية داخل `dataStore.edit`: `setFavorite(trackId, isFavorite)`, `toggleFavorite(trackId)`, `removeTrackFromPlaylist(name, trackId)`.
    - عزل عمليات ملفات الخلفية والأفاتار بأقفال `backgroundWriteMutex` و`avatarWriteMutex` مع حذف الملف القديم فقط بعد نجاح `dataStore.edit`.
    - تحديث `setInstanceForTesting` لإلغاء مراقبي `MediaEngineHolder` عند استبدال أو مسح نسخة الاختبار منعاً لتعليق إغلاق DataStore في اختبارات Robolectric.
  - `app/src/main/java/com/example/playback/MediaEngineHolder.kt`:
    - إزالة جميع استدعاءات `MediaPreferences.loadFavorites`/`saveFavorites` ومراقبة `repo.favoriteIdsFlow` في `favoritesObserverJob` (مع تحديث `playbackState` وإشعارات MediaSession بأمان على خيط المشغّل أو الرئيسي).
    - تسلسل تبديلات المفضلات السريعة عبر `favoriteLock` + `favoritePersistMutex` + `repo.setFavorite` مع إبقاء التحديث التفاعلي الفوري (`toggleFavoriteById`).
    - استخدام `MediaPreferences.savePlaybackProgress` في `persistPlaybackProgress()`، و`MediaPreferences.loadPlaybackSessionReady` في `restoreLastSession()`، ومنع تكرار `restoreSessionJob` أو طمس `loadQueue`/`playAllFromLibrary`/`setRepeatMode`/`setShuffleMode` الأحدث (`restoreSessionGen` و`modeMutationSeq` وفحص `sessionGeneration` قبل حفظ إعادة الترتيب).
  - `app/src/main/java/com/example/ui/viewmodel/SonvaLibraryViewModel.kt`: تحويل `removeTrackFromPlaylist` لاستخدام `prefs.removeTrackFromPlaylist` الذرية بدلاً من قراءة لقطة الذاكرة ثم الكتابة.
  - `app/src/main/java/com/example/playback/NewAudioMonitorWorker.kt`: إبقاء `sonva_audio_baseline_v1` معزولاً لخط أساس تنبيهات المسارات الجديدة مع حماية القراءة والمقارنة والتحديث في `NewAudioNotificationHelper.syncAndNotifyIfNeeded` عبر `baselineMutex` على `Dispatchers.IO` (بوصفه **تصحيح تزامن مجاوراً لا يُعدّ إنجازاً لـ `RM-15`**).
- **التصحيح المستهدف لسباق الاستعادة والالتزام (`Targeted Race Correction`):**
  - `app/src/main/java/com/example/data/preferences/MediaPreferences.kt`: إضافة معامل `shouldCommit: () -> Boolean = { true }` إلى `saveQueueSessionCommitted` و`saveQueueSessionCommittedInternal` بحيث يُقيَّم مباشرة **داخل `synchronized(queueMigrationLock)`** قبل `buildSessionEditor(...).commit()`، فلا تُكتب أي جلسة متقادمة على القرص إذا تغير الجيل أو لم يعد الطابور فارغاً (مع الاحتفاظ بترتيب الأقفال `queueIoMutex -> queueMigrationLock` دون حجب للخيط الرئيسي).
  - `app/src/main/java/com/example/playback/MediaEngineHolder.kt`: تحويل `sessionGeneration` إلى `AtomicLong`، وفصل `modeMutationSeq` إلى `repeatMutationSeq` و`shuffleMutationSeq` (`AtomicLong`) لحفظ تغييرات التكرار والعشوائية بشكل مستقل، ووسم `queueEntries` و`repeatMode` و`shuffleMode` بـ `@Volatile`، وتمرير `shouldCommit = { sessionGeneration.get() == restoreGen && queueEntries.isEmpty() }` إلى `MediaPreferences.saveQueueSessionCommitted(...)` داخل `restoreLastSession()` حتى لا يتمكن استئناف اجتاز فحص الجيل الأولي من كتابة طابور قديم فوق `loadQueue` أو `playAllFromLibrary`.
- **الاختبارات (`app/src/test/java/com/example/Rm10PreferencesAndQueueConsistencyTest.kt` *(جديد)*):**
  - إضافة `8` اختبارات تغطي الترحيل غير التدميري ومنع عودة المفضلات المحذوفة، القيم الافتراضية الثابتة، الملكية الوحيدة عبر DataStore ومزامنة `MediaEngineHolder`/`importFullAppBackupJson`، التحديثات المتزامنة (المفضلات + القوائم + التفضيلات + تقدم الجلسة)، حماية سباقات الاستئناف والأوضاع والطابور عند الإقلاع، استعادة الطابور وتوافق `ALL_SONGS` مع الترتيب اليدوي وحفظ `entryId`/`QueueSource`/`index`/`positionMs`/`repeat`/`shuffle`، والتوافق الرجعي لترقية `entryId` وصون JSON التالف وتزامن خط أساس الإشعارات، بالإضافة إلى **اختبار التراجع الحتمي #8 (`in-flight restore past initial generation check cannot commit stale queue after loadQueue or playAllFromLibrary`)** الذي يحاكي تعليق الاستعادة عند دخول قفل الالتزام بعد اجتياز الفحص الأولي ثم سبقها بـ `loadQueue`+`setRepeatMode`/`setShuffleMode` و`playAllFromLibrary` مع التحقق بعد إعادة فتح التخزين البارد.

### التحقق والنتائج
- `compile_applet`: **نجح (`Build succeeded - the applet is compiled`)**.
- `./gradlew :app:testDebugUnitTest --tests "com.example.Rm10PreferencesAndQueueConsistencyTest" --tests "com.example.Phase1PreferencesPersistenceTest" --tests "com.example.Phase1QueuePersistenceJvmTest" --tests "com.example.Phase2QueueReorderResolverTest" --tests "com.example.LegacyFlutterPrefsMigratorTest" --tests "com.example.SettingsProAndBackupRobolectricTest" --tests "com.example.MusicPlayerRobolectricTest" --tests "com.example.PlaybackMediaSessionNotificationTest" --tests "com.example.EchoNotificationLocalizationTest" --tests "com.example.MediaEnginePlaybackRecoveryTest" --tests "com.example.StartupActivityRecreationRobolectricTest" --tests "com.example.StartupFlowRobolectricTest" --rerun --console=plain`:
  - **نجح `76/76` اختباراً عبر 12 حزمة مركّزة (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `32s`:
    - `Rm10PreferencesAndQueueConsistencyTest`: `8/8` (`9.584s`)
    - `Phase1PreferencesPersistenceTest`: `8/8` (`0.362s`)
    - `Phase1QueuePersistenceJvmTest`: `7/7` (`0.046s`)
    - `Phase2QueueReorderResolverTest`: `13/13` (`0.01s`)
    - `LegacyFlutterPrefsMigratorTest`: `2/2` (`0.104s`)
    - `SettingsProAndBackupRobolectricTest`: `4/4` (`1.617s`)
    - `MusicPlayerRobolectricTest`: `6/6` (`7.303s`)
    - `PlaybackMediaSessionNotificationTest`: `4/4` (`0.225s`)
    - `EchoNotificationLocalizationTest`: `5/5` (`1.416s`)
    - `MediaEnginePlaybackRecoveryTest`: `5/5` (`0.268s`)
    - `StartupActivityRecreationRobolectricTest`: `2/2` (`1.936s`)
    - `StartupFlowRobolectricTest`: `12/12` (`2.381s`)
- اختبارات الأجهزة الفعلية: تبقى **`UNVERIFIED`** (لا يتوفر Emulator/ADB في بيئة الخادم).

---

## [2026-12-10] — تنفيذ وإغلاق `RM-11`: أداء `MediaStore` والمكتبة الكبيرة (معالجة المسح والفرز والمصغرات)

### التغييرات المنفذة (ضمن النطاق المعتمد فقط)
- **`MediaStore` والمسح والتخزين المؤقت (`app/src/main/java/com/example/data/media/MediaStoreRepository.kt`):**
  - إضافة `observeAudioMediaChanges(context)` لعزل مراقب الصوت عن إشعارات `MediaStore.Video.Media.EXTERNAL_CONTENT_URI` مع الإبقاء على `observeMediaChanges` و`observeVideoMediaChanges` دون تغيير.
  - تحسين `scanAudioWithResult` / `scanAudio`: إزالة العمود غير المستعمل `IS_MUSIC` من الـ projection؛ فهرسة `cacheDir/album_art` لمرة واحدة في `HashSet<String>` (`indexNonEmptyFiles`) لتفادي آلاف استدعاءات `exists()/length()`؛ إزالة الازدواجية في `_ID`؛ فحص `coroutineContext.ensureActive()` كل `64` صفاً؛ تخطي القراءة على API 30+ عند ثبات `version + generation + artDirSignature`؛ التحويل إلى `JsonReader`/`JsonWriter` بتدفق مباشر (`BufferedReader`/`BufferedWriter` بسعة 32KB) مع الكتابة الذرية عبر `.tmp` وتخطي إعادة كتابة `audio_tracks_v1.json` عند عدم تغيّر اللقطة.
  - إزالة استخراج المصغرات المتزامن الحاجب من داخل حلقة `queryVideoCollection` وفحص `ensureActive()`، والاقتصار على الفهرسة المسبقة لـ `video_thumbnails`.
  - تزويد `resolveTrackArtworkFile` و`resolveVideoThumbnailFile` بمنع تكرار العمل المتزامن (`runDeduplicatedMediaWork`) باستخدام `CoroutineStart.LAZY` و`synchronized(work)` للعدّاد والإلغاء الآمن، وتمرير `CoroutineScope` الخاص بالـ `async` حتى لا يؤثر إلغاء أحد المنتظرين على البقية أو تتسرّب مهام من السكوب المغلق، مع تدوير `Bitmap.recycle()` في `finally` وتوقيعات إبطال `sonva_thumb_sigs_v1` وتفريغ الموقتات الآمن عبر `commitTempFile`.
- **تزامن المسح، الفرز، والقوائم الذكية (`app/src/main/java/com/example/ui/viewmodel/SonvaLibraryViewModel.kt`, `LibraryOrderCoordinator.kt`, `VideoOrderCoordinator.kt`, `VideoLibraryController.kt`, `app/src/main/java/com/example/ui/SonvaApp.kt`):**
  - ربط مراقب الصوت بـ `observeAudioMediaChanges(ctx)` وتسلسل المسح الصوتي عبر `audioScanSeq` وإلغاء `activeAudioScanJob` / `activeAllMediaScanJob` المتقادم وتخطي تحديث الحالة أو `computeCacheStats()` عند عدم التغيّر، وحماية `NewAudioMonitorScheduler.syncSchedule` بـ `runCatching` عند بدء الاختبار قبل تهيئة `WorkManager`.
  - نقل تصفية/فرز `audioTracks` و`filteredSortedTracks` و`artistsGrouped` و`customPlaylists` والقوائم الذكية (`favoriteTracksState`, `mostPlayedTracksState`, `recentlyPlayedTracksState`) إلى `Dispatchers.Default` مع `TrackDisplayRequest` + `VideoDisplayRequest` و`distinctUntilChanged` (تجاهل تغييرات الترتيب اليدوي أثناء الترتيب الأبجدي أو البحث، وحفاظ تام على الترتيب اليدوي أثناء `DEFAULT`).
  - تسريع `filterAndSortTracks` و`filterAndSortVideos` بمفاتيح `.lowercase()` مسبقة و`java.util.Arrays.sort` ومسار سريع `O(N)` للترتيب الرتيب المتطابق يدوياً دون إعادة فرز، وتأمين `stateLock` داخل `LibraryOrderCoordinator` و`VideoOrderCoordinator`، وتسلسل `videoSyncSeq` داخل `VideoLibraryController`.
  - ربط `SonvaApp.kt` بتدفقات `favoriteTracksState` و`mostPlayedTracksState` و`recentlyPlayedTracksState` عبر `collectAsStateWithLifecycle()`.
- **تحميل الصور والمصغرات وخيط المشغّل (`app/src/main/java/com/example/playback/SonvaMediaBitmapLoader.kt`, `MediaEngineHolder.kt`, `GlassComponents.kt`, `VideosScreenComponents.kt`, `VideoPlayerSheets.kt`):**
  - إضافة `LruCache<String, Bitmap>` مقيّدة (`2–8 MiB`) في `SonvaMediaBitmapLoader` مع منع تكرار التحميل المتزامن ومفاتيح موقعة بالوسائط (`track:id:size:dateAdded`, `video:id:size:dateMod`, `file:path:len:lastMod`) وتفكيك `ByteArray`/`file://` مقيّد الحجم بـ `inJustDecodeBounds` + `inSampleSize <= 512px`.
  - إصلاح `MediaEngineHolder.findTrackById` و`SonvaMediaBitmapLoader` لقراءة `_playbackState.value` الآمنة خيطياً بدلاً من لمس `player?.currentMediaItemIndex` من خيط الخلفية.
  - إضافة تقييد الحجم (`Size`, `Precision.INEXACT`) ومفاتيح ذاكرة Coil في `AlbumArtImage` و`VideoListItemCard` و`VideoGridItemCard` و`VideoQueueBottomSheet`، وتحميل مصغرات الفيديو كسولياً للعناصر الظاهرة فقط عبر `produceState`.
- **الاختبارات (`app/src/test/java/com/example/Rm11LibraryPerformanceAndIndexingTest.kt` *(جديد)*):**
  - إضافة `7` اختبارات Robolectric مركّزة تغطي فهرسة `1,600` مقطعاً صوتياً (مع تكرار `50` ومقاطع قصيرة وتخطي إعادة كتابة الكاش غير المتغير)، وعزل مراقب الصوت عن إشعارات الفيديو، وإلغاء المسح الأقدم وأسبقية المسح الأحدث وحفظ الترتيب اليدوي عبر التحديث، وصحة كل أنماط الفرز والبحث وتوافق `MediaEngineHolder.loadQueue` + `syncLibraryTrackMove`، ومنع تكرار استخراج المصغرات وأمان الإلغاء وإبطال التوقيع و`LruCache` في `SonvaMediaBitmapLoader`، وتخطي استخراج مصغرات الفيديو داخل المسح قبل API 29 مع الحل الكسول، وقياس الأداء الحتمي لـ `1,600` مسار صوتي و`500` فيديو.

### التحقق والنتائج (JVM / Robolectric فقط — ليس جهازاً فعلياً)
- `compile_applet` والحزمة المركّزة (`./gradlew :app:testDebugUnitTest --tests "com.example.Phase3LibraryOrderCoordinatorTest" --tests "com.example.Phase4DragDropAndPlaybackWiringTest" --tests "com.example.Rm10PreferencesAndQueueConsistencyTest" --tests "com.example.VideoOrderAndControllerTest" --tests "com.example.VideosAndHiddenVaultRobolectricTest" --tests "com.example.PlaybackMediaSessionNotificationTest" --tests "com.example.VideoIdentityEngineAndSyncTest" --tests "com.example.Rm11LibraryPerformanceAndIndexingTest" --rerun --console=plain`):
  - **نجح `62/62` اختباراً عبر 8 حزم (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `36s`:
    - `Rm11LibraryPerformanceAndIndexingTest`: `7/7` (`4.049s`)
    - `Phase3LibraryOrderCoordinatorTest`: `10/10` (`0.157s`)
    - `Phase4DragDropAndPlaybackWiringTest`: `19/19` (`9.194s`)
    - `Rm10PreferencesAndQueueConsistencyTest`: `8/8` (`0.546s`)
    - `VideoOrderAndControllerTest`: `3/3` (`4.852s`)
    - `VideosAndHiddenVaultRobolectricTest`: `6/6` (`2.175s`)
    - `PlaybackMediaSessionNotificationTest`: `4/4` (`1.524s`)
    - `VideoIdentityEngineAndSyncTest`: `5/5` (`6.764s`)
- **قياسات Robolectric الحتمية (`1,600` مقطع صوتي + `800` غلاف، و`500` فيديو):**
  - مسح `scanAudio` (`3` دورات): قبل `98.58 ms` متوسط `[128.85, 93.41, 73.50]` -> بعد `100.43 ms` متوسط `[182.80, 67.83, 50.66]` (تتضمن الدورة الأولى تهيئة JIT/Gson/JsonWriter الأولى بينما هبطت الدورتان الدافئتان إلى `67.83` و`50.66 ms`، بالإضافة لتخطي إعادة كتابة JSON على التحديث غير المتغير وتخطي الـ Cursor على API 30+ عند ثبات الجيل).
  - تحميل الكاش `loadCachedAudio`: قبل `51.12 ms` -> بعد `45.86 ms` (دافئ) / `120.34 ms` (بارد).
  - فرز الصوت (`1,600`): المسار السريع للترتيب اليدوي المرتب من `3.83 ms` إلى **`0.43 ms` (-88.8%)**؛ اليدوي المبعثر `1.34 ms`؛ الفنان من `3.97 ms` إلى **`2.38 ms`**؛ القوائم الذكية `20` قراءة من `29.08 ms` على الخيط الرئيسي إلى **`0.04 ms` (-99.9%)**.
  - فرز الفيديو (`500`): اليدوي من `2.92 ms` إلى **`0.76 ms`**، العنوان من `3.93 ms` إلى **`0.83 ms`**، التاريخ من `1.44 ms` إلى **`0.61 ms`**.
- **تنبيه التحقق:** اختبارات الأجهزة الفعلية وقياس `MediaStore`/القرص الفعلي والمحاكي التفاعلي ما زالت **`UNVERIFIED`**.

---

## [2026-12-12] — التصحيحات المستهدفة للتزامن وI/O في الخيط الرئيسي ضمن `RM-11`

### التغييرات المنفذة (ضمن النطاق المعتمد فقط)
- **حماية مسح الفيديو من نتائج متقادمة (`app/src/main/java/com/example/ui/viewmodel/VideoLibraryController.kt`):**
  - إرجاء تحديثات `_videoAccessState` و`_scannedVideos` و`lastConnectedVolumes` و`lastFullReconciledVolumes` وحفظ حالات الأحجام إلى `onBeforeCommit` داخل `applyReconciliation(...)` في `syncVideos(...)` و`loadCachedAndReconcile()` بدلاً من تطبيقها قبل المطابقة، وإعادة التحقق من `videoSyncSeq` داخل `stateMutex` عند الدخول ومباشرةً بعد `VideoIdentityEngine.reconcileLibrary(...)` وقبل أي كتابة إلى `prefs` أو تدفقات الحالة (`_visibleVideosRaw` / `_hiddenVideosRaw` / `_ambiguousMatches`) مع إيقاف إرسال `hashPipeline` عند تعارض الرمز.
- **إزالة فحص ملفات المصغرات المتزامن من Compose (`app/src/main/java/com/example/ui/screens/VideosScreenComponents.kt`, `VideoPlayerSheets.kt`):**
  - إضافة `rememberVideoThumbnailData(video)` وإزالة استدعاءات `File.exists()` / `File.length()` المتزامنة من `VideoListItemCard` و`VideoGridItemCard` و`VideoQueueBottomSheet`، مع تصفير فوري عند تغيّر `id`/`uri`/`thumbnailUri`/`isAccessible`، وتفويض مسارات `file://` أو المصغرات غير المحلولة إلى `MediaStoreRepository.resolveVideoThumbnailFile(...)` على `Dispatchers.IO` مع الإلغاء الآمن لـ `LaunchedEffect` وتجنب الفحوصات المكررة.
- **إصلاح سباق الإلغاء والتشارك في `SonvaMediaBitmapLoader` (`app/src/main/java/com/example/playback/SonvaMediaBitmapLoader.kt`):**
  - مزامنة `waiters` و`cancelled` و`removed` و`workerFuture` داخل `synchronized(entry)` في `acquireOrJoinInFlightLoad()` و`releaseWaiter()` و`executeInFlightLoad()` بحيث لا ينضم أي منتظر جديد لمستقبل مُلغى أو جارٍ إزالته، ومقاطعة `workerFuture.cancel(true)` وتفريغ `Thread.interrupted()` في `finally` عند إلغاء جميع المنتظرين، ومنع نشر أو تخزين النتيجة بعد الإلغاء، مع الحفاظ على ملكية الـ `Bitmap` دون استدعاء `recycle()` على صور قد يحملها مستهلكون أو اختبارات.
- **إبطال مفتاح ذاكرة الغلاف في `AlbumArtImage` (`app/src/main/java/com/example/ui/components/GlassComponents.kt`):**
  - إضافة ذاكرة توقيع مساعدة خفيفة (`albumArtFileSignatureCache`) مع تحديث غير حاجب للخيط الرئيسي عبر `withContext(Dispatchers.IO)` لتضمين حجم الملف ووقت التعديل (`size:lastModified` أو `missing`) داخل `memoryCacheKey` و`diskCacheKey` لـ `Coil` عند استخدام ملفات أغلفة محلية بنفس الـ URI.
- **الاختبارات (`app/src/test/java/com/example/Rm11TargetedCorrectionsTest.kt` *(جديد)*):**
  - إضافة `5` اختبارات تراجع حتمية تغطي سباق `VideoLibraryController.syncVideos()`/`applyReconciliation()` داخل `stateMutex`، وحل مصغرات الفيديو خارج الخيط الرئيسي في البطاقات والورقة السفلية مع الإعادة الفورية والإلغاء، وسباق إلغاء المنتظر الأخير مقابل منتظر جديد، وإلغاء جميع المنتظرين (عمل قابل للمقاطعة وغير قابل للمقاطعة مع صون `Bitmap`)، وإبطال مفتاح `AlbumArtImage` في `Coil` عند تبديل ملف الغلاف بنفس الـ URI.

### التحقق والنتائج (فحص مركّز — JVM / Robolectric)
- `compile_applet`: **نجح** (`Build succeeded - the applet is compiled`).
- `./gradlew :app:testDebugUnitTest --tests "com.example.Rm11TargetedCorrectionsTest" --tests "com.example.Rm11LibraryPerformanceAndIndexingTest" --tests "com.example.VideoOrderAndControllerTest" --tests "com.example.VideosAndHiddenVaultRobolectricTest" --tests "com.example.PlaybackMediaSessionNotificationTest" --rerun --console=plain`:
  - **نجح `25/25` عبر 5 حزم (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `31s`:
    - `Rm11TargetedCorrectionsTest`: `5/5` (`4.379s`)
    - `Rm11LibraryPerformanceAndIndexingTest`: `7/7` (`4.488s`)
    - `VideoOrderAndControllerTest`: `3/3` (`6.190s`)
    - `VideosAndHiddenVaultRobolectricTest`: `6/6` (`3.662s`)
    - `PlaybackMediaSessionNotificationTest`: `4/4` (`9.413s`)
- **قيود لم تتحقق بعد:** تشغيل العتاد الفعلي (`MediaStore`/أقراص التخزين الحقيقية/التمرير الحقيقي لـ `Coil`) ما زال `UNVERIFIED` لعدم توفر Emulator/ADB في البيئة.

---

## [2026-12-12] — الدمج الشامل للذكاء السلوكي `Aura` عبر تطبيق SONVA بالكامل

### التغييرات المنفذة (توسيع البنية القائمة دون أنظمة موازية)
- **توسيع طبقة الأحداث والتخزين والتحليل السلوكي (`SonvaEventBus`, `AuraDatabase` v2, `AuraTimeAnalyzer`, `AuraPreferenceEngine`, `AuraRepository`):**
  - `playback/events/SonvaEventBus.kt`: توسيع `SonvaDomainEvent` بأحداث `SoundEffectAdjusted` و`CanvasPreferenceUpdated` و`VerseActionRecorded` و`EchoNotificationInteraction` و`PlaylistInteraction` و`AuraSuggestionFeedback`، وحقل `isRewatch` على `VideoSessionRecorded`.
  - `data/aura/AuraModels.kt` & `AuraDatabase.kt`: الترقية إلى الإصدار `2` عبر `MIGRATION_1_2` بإضافة جدولي `aura_feedback` (`AuraFeedbackEntity`) و`aura_habit_states` (`AuraHabitStateEntity`) بحدود تقليم (`150` / `200`) وبقائها مشمولة بالكامل في `clearAllAuraData()`.
  - `data/aura/AuraTimeAnalyzer.kt`: موازنة التفضيل بين المدى الطويل والأحدث (`RECENT_WINDOW_MS = 7d`) لفصل ركائز الذوق الطويلة الأمد (`longTermArtists`) عن الاهتمامات الناشئة (`emergingArtists`) وكشف التحولات السلوكية (`TIME_WINDOW_SHIFT`, `ARTIST_SHIFT`, `MEDIA_BALANCE_SHIFT`)، مع تحليل تفضيلات الصوت (`AuraSoundPreferenceInsight`) و`Canvas` (`AuraCanvasPreferenceInsight`) و`Verse` (`AuraVersePreferenceInsight`) واستجابة إشعارات `Echo` (`AuraEchoAdaptivity`).
  - `data/aura/AuraPreferenceEngine.kt`: توليد اقتراح `EMERGING_TASTE_MIX`، وتكييف الثقة وفق سجل القبول/التجاهل الفعلي (`AuraFeedbackEntity`)، وتوليد التوصيات العابرة للتطبيق `AuraUnifiedInsights` (`homeInsight`، و`videoRecommendations`، و`soundRecommendation`، و`canvasRecommendation`، و`verseRecommendation`، و`echoAdaptivity`) مع رفض أي تأثير لـ `Hidden Vault`.
  - `data/aura/AuraRepository.kt`: دمج الأحداث الجديدة مع حجب تكرار المنزلقات، وكشف إعادة التشغيل (`REPLAY_WINDOW_MS = 15m`) وإعادة المشاهدة (`recentWatchedVideoIds`)، وحراسة التمرير/الفتح المتكرر، وتحديث أرصدة العادات طويلة وقصيرة الأمد.
- **ربط بواعث السلوك عبر أجزاء SONVA (مع الاستثناء الكامل لـ `Hidden Vault`):**
  - `MainActivity.kt` & `playback/VideoPlaybackEngine.kt`: تسجيل جلسات الفيديو العادية والمقاطعة بعتبة `>= 3s` عند الانتهاء أو تبديل المسار أو `ON_STOP` مع استثناء مطلق لفيديوهات `Hidden Vault`، وتمرير تفاعلات المستخدم مع إشعارات `Echo`.
  - `playback/NewAudioMonitorWorker.kt` & `EchoNotificationActionReceiver.kt` & `AndroidManifest.xml`: إضافة `EchoAdaptivePrefs` لتتبّع فتح والإغلاق/السحب الصريح لتنبيهات `Echo` (عبر `setDeleteIntent` / `ACTION_ECHO_DISMISSED`) وتهدئة الإشعارات بالانتقال تلقائياً للقناة الصامتة عند 3 حالات إغلاق صريح متتالية (أو 4 بلا فتح) ضمن الإعدادات المفعّلة مسبقاً من المستخدم، مع التعافي وتصفير التتابع عند فتح الإشعار (ولا تُحتسب الإشعارات المتروكة دون فتح كإغلاق مؤكد).
  - `playback/MediaEngineHolder.kt` & `SonvaPlayerViewModel.kt` & `SonvaLibraryViewModel.kt`: بث أحداث تفاعلات الموسيقى وقوائم التشغيل (فتح/إنشاء/إضافة)، وإعدادات `Pegel` (`Reverb` / `EQ` / `Knobs`)، وتخصيصات `Canvas`، وإجراءات `Verse` (الفتح، المزامنة، حجم الخط، الترجمة، البحث الخارجي).
- **واجهة التفاعل التكيفي والموافقة الصريحة وتوحيد الترجمة (AR / EN / FR):**
  - `ui/viewmodel/SonvaAuraViewModel.kt`: توفير `unifiedInsights` ودوال قبول/تجاهل التوصيات المخصصة لكل نطاق وتحديث سياقات الفيديو/Canvas/Verse/Resonance.
  - `ui/screens/HomeScreen.kt` & `VideosScreen.kt`: بطاقة `home_aura_banner` في الرئيسية وشريط `videos_aura_strip` في تبويب الفيديو العادي مع حجب تام لها عند تفعيل `isHiddenVault` (وعدم وجودها في `HiddenVideosScreen`).
  - `ui/sonva/SonvaAudioScreen.kt` & `SonvaMetallicSheets.kt` & `SonvaAudioStrings.kt`: لافتة توصية الصوت في `Resonance` وتوصية `Canvas` داخل اللوحة وفي `SonvaCanvasTuningSheet` بتطبيق/تجاهل صريح فقط دون تعديل صامت على DSP.
  - `ui/screens/LyricsScreens.kt`: شريط `verse_aura_tip_pill` في `Verse` لاقتراح حجم الخط المناسب مع زر تطبيق/تجاهل صريح.
  - `ui/screens/AuraProfileScreen.kt` & `ui/i18n/SonvaStrings.kt` & `ui/SonvaApp.kt`: بطاقات الفهم المتطور (`aura_evolving_card`) والروابط عبر التطبيق (`aura_cross_app_card`) وتنسيق الاستماع الناشئ (`EMERGING_TASTE_MIX`) وربط كافة مسارات التنقل (`HOME`, `LIBRARY`, `PLAYER`, `EQUALIZER`, `LYRICS`, `CUTTER`, `SETTINGS`, `AURA` وبوابة التبويبات).
- **الاختبارات (`app/src/test/java/com/example/AuraUnifiedIntegrationTest.kt` *(جديد)*):**
  - إضافة `10` اختبارات تكامل وواجهة Robolectric (`@Config(sdk = [36])`) تغطي تخزين الأحداث المتعددة ومنع الضجيج وكشف التكرار، تطور الركائز والتحولات السلوكية وتكييف الثقة من التغذية الراجعة، عزل `Hidden Vault` في المنطق وفي `HiddenVideosScreen`، ترقية `MIGRATION_1_2` والمسح الشامل `clearAllAuraData`، دورة `EchoAdaptivePrefs`، وبوابات الموافقة الصريحة في `HomeScreen`/`VideosScreen` و`SonvaAudioScreenContent` و`LyricsScreen` و`AuraProfileScreen`.

### التحقق والنتائج (فحص مركّز — JVM / Robolectric)
- `compile_applet`: **نجح** (`Build succeeded - the applet is compiled`).
- `./gradlew :app:testDebugUnitTest --tests "com.example.AuraFoundationAndIntelligenceTest" --tests "com.example.AuraUnifiedIntegrationTest" --tests "com.example.EchoNotificationLocalizationTest" --tests "com.example.SonvaAudioIntegrationTest" --tests "com.example.VersePreferencesPersistenceTest" --tests "com.example.CanvasVisualizerEnhancementsTest" --tests "com.example.VideosAndHiddenVaultRobolectricTest"`:
  - **نجح `43/43` عبر 7 حزم مركّزة (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `30s`:
    - `AuraUnifiedIntegrationTest`: `10/10` (`2.187s`)
    - `AuraFoundationAndIntelligenceTest`: `5/5` (`0.911s`)
    - `EchoNotificationLocalizationTest`: `5/5` (`1.144s`)
    - `SonvaAudioIntegrationTest`: `7/7` (`18.903s`)
    - `VersePreferencesPersistenceTest`: `5/5` (`1.529s`)
    - `CanvasVisualizerEnhancementsTest`: `5/5` (`0.800s`)
    - `VideosAndHiddenVaultRobolectricTest`: `6/6` (`1.998s`)
- **قيود لم تتحقق بعد:** لم يُشغَّل كامل الطقم التراجعي الشامل (التزاماً بالفحص المركّز)، كما أن سلوك العمل الفعلي مع `MediaStore` وإشعارات النظام وعتاد الصوت على جهاز Android حقيقي ما زال **`UNVERIFIED`**.

---

## [2026-12-12] — التصحيحات النهائية المستهدفة لـ `Aura` وحماية النسخ الاحتياطي التلقائي

### التغييرات المنفذة
- **احترام مفتاح إيقاف/تشغيل تعلّم `Aura` (`auraLearningEnabled`):**
  - `playback/NewAudioMonitorWorker.kt`, `EchoNotificationActionReceiver.kt`, `MainActivity.kt`, `data/preferences/UserPreferencesRepository.kt`: مزامنة حالة `auraLearningEnabled` داخل `EchoAdaptivePrefs` بحيث يتوقف تسجيل عدادات التفاعل (`shown`, `opened`, `dismissed`, `consecutiveDismiss`) وتتوقف التهدئة التكيفية للإشعارات فوراً عند تعطيل المفتاح، مع الحفاظ على إعدادات الإشعارات الطبيعية للمستخدم وعدم حذف التاريخ السلوكي القائم إلا عند المسح الصريح (`clearAllAuraData()`).
- **توضيح دلالات إشعارات `Echo`:**
  - تحديث توثيق الكود والتقارير لتوضيح أن التتبع يعتمد على **الإغلاق الصريح** عبر `setDeleteIntent` (`ACTION_ECHO_DISMISSED`)، وأن فتح الإشعار يعيد ضبط عداد الإغلاق المتتالي، بينما لا تُعدّ الإشعارات المتروكة دون فتح في ظل الإشعارات إغلاقاً مؤكداً.
- **الخصوصية في النسخ الاحتياطي التلقائي (`Auto Backup` / `D2D`):**
  - `app/src/main/res/xml/backup_rules.xml` & `app/src/main/res/xml/data_extraction_rules.xml`: استبعاد قاعدة البيانات السلوكية الخام (`sonva_aura.db`, `sonva_aura.db-wal`, `sonva_aura.db-shm`, `sonva_aura.db-journal`) وتفضيلات `Echo` السلوكية (`sonva_echo_adaptive_v1.xml`) من النسخ الاحتياطي السحابي ونقل الأجهزة (`cloud-backup` و`device-transfer`) دون تعطيل `allowBackup` أو التأثير على `SONVA Backup v2` مستقبلاً.
- **تعزيز الاختبارات (`AuraUnifiedIntegrationTest.kt`):**
  - تقوية اختبار `MIGRATION_1_2` بإدراج سجل في `aura_events` وسجل في `aura_sessions` والتحقق من سلامتهما وبقاء الجدولين الجديدين عبر `Room.databaseBuilder` مع `MIGRATION_1_2`، وإضافة اختبارات تعطيل مفتاح `Aura` واحترام `settings.soundEnabled = false` وفحص قواعد استبعاد النسخ الاحتياطي التلقائي (`13` اختباراً في `AuraUnifiedIntegrationTest`).

### التحقق والنتائج (فحص مركّز — JVM / Robolectric)
- `compile_applet`: **نجح** (`Build succeeded - the applet is compiled`).
- `./gradlew :app:testDebugUnitTest --tests "com.example.AuraUnifiedIntegrationTest" --tests "com.example.AuraFoundationAndIntelligenceTest" --tests "com.example.EchoNotificationLocalizationTest" --console=plain`:
  - **نجح `23/23` عبر 3 حزم مركّزة (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `33s`:
    - `AuraUnifiedIntegrationTest`: `13/13` (`4.160s`)
    - `AuraFoundationAndIntelligenceTest`: `5/5` (`16.633s`)
    - `EchoNotificationLocalizationTest`: `5/5` (`1.916s`)
- **قيود باقية:** الاختبارات على جهاز Android فعلي (بما في ذلك `Auto Backup` / `adb backup` واستلام النظام الفعلي لـ `setDeleteIntent`) ما زالت `UNVERIFIED` لعدم توفر محاكي أو `adb` في هذه البيئة.

