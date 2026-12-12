# SONVA — تقرير الاختبارات والتحقق (Test & Verification Report)

**المرجع:** القسم 10 و11 و12 من `SONVA_DEVELOPMENT_MASTER_PLAN.md`  
**القاعدة:** لا يُسجّل أي اختبار لم يكتمل على أنه ناجح. التمييز الصارم بين `IMPLEMENTED` و`VERIFIED` و`UNVERIFIED`.

---

## ملخص آخر جلسة تحقق (`2026-12-12` — التصحيحات النهائية المستهدفة لـ `Aura` وحماية النسخ الاحتياطي التلقائي)

| نوع الفحص | الأمر / الأداة | النتيجة الفعلية | الحالة | ملاحظات دقيقة |
|---|---|---|---|---|
| **البناء والتصريف الكامل (Build Verification)** | `compile_applet` | **نجح** (`Build succeeded - the applet is compiled`) | `VERIFIED` | لا توجد أخطاء تصريف بعد تقييد `EchoAdaptivePrefs` بمفتاح `auraLearningEnabled` وتحديث `backup_rules.xml` و`data_extraction_rules.xml` |
| **الحزمة المركّزة للتصحيحات المستهدفة (`Aura` + `Echo`)** | `./gradlew :app:testDebugUnitTest --tests "com.example.AuraUnifiedIntegrationTest" --tests "com.example.AuraFoundationAndIntelligenceTest" --tests "com.example.EchoNotificationLocalizationTest" --console=plain` | **نجح `23/23` عبر 3 حزم (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `33s` | `VERIFIED` | `AuraUnifiedIntegrationTest` (`13/13`, `4.160s`), `AuraFoundationAndIntelligenceTest` (`5/5`, `16.633s`), `EchoNotificationLocalizationTest` (`5/5`, `1.916s`) *(فُحصت الحزم المركّزة فقط دون إعادة تشغيل بقية حزم التراجع غير المرتبطة)* |
| **اختبارات الأجهزة الفعلية والمحاكي (Runtime)** | غير متاح في بيئة الخادم (لا يوجد Emulator/ADB) | **لم يُنفّذ** | `UNVERIFIED` | التعلّم الحي طويل المدى على جهاز فعلي، واختبار `Auto Backup` / `adb backup` الفعلي، واستقبال `ACTION_ECHO_DISMISSED` من ظل إشعارات النظام الحقيقي تتطلب جهاز Android فعلياً |

### الاختبارات الثلاثة عشر في `AuraUnifiedIntegrationTest.kt` (`13/13` ناجحة خلال `4.160s`)
1. `AuraRepository ingests multi-domain telemetry, coalesces noisy sliders, and detects replays and rewatches`: استيعاب أحداث الفيديو والصوت و`Canvas` و`Verse` و`Echo` والتنقل، وكبح الضجيج للمنزلقات المتتالية، وكشف إعادة تشغيل الأغنية وإعادة مشاهدة الفيديو.
2. `AuraTimeAnalyzer and AuraPreferenceEngine evolve taste anchors, detect shifts, and adapt confidence from feedback`: فصل الركائز طويلة الأمد عن الاهتمامات الناشئة، واكتشاف التحولات الزمنية والفنية (`TIME_WINDOW_SHIFT`/`ARTIST_SHIFT`)، وتوليد `EMERGING_TASTE_MIX`، وتكييف درجات الثقة من التغذية الراجعة.
3. `synthesizeUnifiedInsights strictly excludes hidden vault videos and generates cross-app guidance`: إقصاء معرفات `Hidden Vault` من توصيات الفيديو وتوليد توصيات `Home` و`Resonance` و`Canvas` و`Verse` و`Echo`.
4. `AuraDatabase MIGRATION_1_2 upgrades schema cleanly and clearAllAuraData wipes all four tables`: إدراج سجل مسبق في `aura_events` وسجل مسبق في `aura_sessions` على قاعدة `v1` ثم فتحها عبر `Room.databaseBuilder` مع `MIGRATION_1_2` والتحقق من سلامة السجلين وبنيتي الجدولين الجديدين (`aura_feedback`, `aura_habit_states`) ثم مسح الجداول الأربعة وتفضيلات Aura.
5. `EchoAdaptivePrefs transitions to quiet delivery after 3 consecutive dismissals and recovers when opened`: الانتقال إلى القناة الصامتة (`sonva_new_audio_silent`) بعد 3 حالات **سحب/إغلاق صريح** متتالية للإشعار عبر `EchoNotificationActionReceiver` (`ACTION_ECHO_DISMISSED`) — دون عدّ الإشعارات المتروكة دون فتح — وتصفير سلسلة الإغلاق المتتالي واستعادة قناة النغمة المختارة عند فتح الإشعار.
6. `Disabling Aura learning stops behavioral and Echo recording, preserves history, and respects user notification settings`: إثبات أن تعطيل مفتاح `auraLearningEnabled` يوقف تسجيل أحداث `AuraRepository` وعدادات `EchoAdaptivePrefs` ويمنع التوصيل الهادئ التكيفي ويحافظ على إعدادات المستخدم الطبيعية دون مسح التاريخ السلوكي القائم إلا عند طلب المسح الصريح.
7. `Notification settings soundEnabled false is respected independently of Aura learning switch`: التحقق من احترام `settings.soundEnabled = false` على القناة الصامتة سواء كان مفتاح تعلّم `Aura` مفعّلاً أو معطّلاً.
8. `Android backup rules exclude Aura raw database and Echo adaptive preferences across cloud and device transfer`: التحقق من استبعاد `sonva_aura.db` (مع `-wal` و`-shm` و`-journal`) و`sonva_echo_adaptive_v1.xml` في `backup_rules.xml` و`data_extraction_rules.xml` (`cloud-backup` و`device-transfer`).
9. `Home and Videos UI screens surface cross-app insights and gate hidden vault`: عرض بطاقة `home_aura_banner` وشريط `videos_aura_strip` والتأكد من التفعيل بالضغط الصريح فقط.
10. `HiddenVideosScreen never displays Aura recommendation strip`: التحقق من عدم ظهور أي توصيات أو شرائط Aura داخل `HiddenVideosScreen`.
11. `Resonance and Canvas apply learned recommendations only on explicit click`: ظهور توصيات الصوت و`Canvas` في `SonvaAudioScreenContent` دون أي تطبيق صامت على حالة المحرك إلا عند ضغط Apply.
12. `LyricsScreen shows Verse Aura tip and applies font scale only when user clicks Apply`: ظهور شريط `verse_aura_tip_pill` وبقاء المقياس كما هو حتى نقر المستخدم على زر التطبيق (`targetFontScaleLevel`) مع تسجيل حدث الفتح.
13. `AuraProfileScreen renders evolving understanding card, cross-app habits card, and EMERGING_TASTE_MIX`: عرض بطاقات الفهم المتطور وعادات التطبيق الشاملة واقتراح المزيج الناشئ والتطبيق الصريح.

---

## ملخص جلسة التحقق السابقة (`2026-12-12` — الدمج الشامل للذكاء السلوكي `Aura` عبر SONVA)

| نوع الفحص | الأمر / الأداة | النتيجة الفعلية | الحالة | ملاحظات دقيقة |
|---|---|---|---|---|
| **البناء والتصريف الكامل (Build Verification)** | `compile_applet` | **نجح** (`Build succeeded - the applet is compiled`) | `VERIFIED` | لا توجد أخطاء تصريف في `app` أو معالجة `Room` (`AuraDatabase` v2 + `MIGRATION_1_2`) بعد تعديلات البواعث، المحرك التحليلي، وشاشات `Home`/`Videos`/`Resonance`/`Canvas`/`Verse`/`Aura` |
| **الحزمة المركّزة لذكاء `Aura` والتكامل العابر للأنظمة** | `./gradlew :app:testDebugUnitTest --tests "com.example.AuraFoundationAndIntelligenceTest" --tests "com.example.AuraUnifiedIntegrationTest" --tests "com.example.EchoNotificationLocalizationTest" --tests "com.example.SonvaAudioIntegrationTest" --tests "com.example.VersePreferencesPersistenceTest" --tests "com.example.CanvasVisualizerEnhancementsTest" --tests "com.example.VideosAndHiddenVaultRobolectricTest"` | **نجح `43/43` عبر 7 حزم (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `30s` | `VERIFIED` | `AuraUnifiedIntegrationTest` (`10/10`, `2.187s`), `AuraFoundationAndIntelligenceTest` (`5/5`, `0.911s`), `EchoNotificationLocalizationTest` (`5/5`, `1.144s`), `SonvaAudioIntegrationTest` (`7/7`, `18.903s`), `VersePreferencesPersistenceTest` (`5/5`, `1.529s`), `CanvasVisualizerEnhancementsTest` (`5/5`, `0.800s`), `VideosAndHiddenVaultRobolectricTest` (`6/6`, `1.998s`) *(ملاحظة: فُحصت حزم التكامل المركّزة فقط دون تشغيل بقية حزم التراجع غير المرتبطة)* |
| **اختبارات الأجهزة الفعلية والمحاكي (Runtime)** | غير متاح في بيئة الخادم (لا يوجد Emulator/ADB) | **لم يُنفّذ** | `UNVERIFIED` | التعلّم الحي طويل المدى على جهاز فعلي، وربط Bluetooth/سماعات حقيقية وتفعيل `EchoNotificationActionReceiver` عبر ظل إشعارات النظام الحقيقي تتطلب جهاز Android فعلياً |

---

## ملخص جلسة التحقق السابقة (`2026-12-12` — التصحيحات المستهدفة للتزامن وI/O في الخيط الرئيسي ضمن `RM-11`)

| نوع الفحص | الأمر / الأداة | النتيجة الفعلية | الحالة | ملاحظات دقيقة |
|---|---|---|---|---|
| **البناء والتصريف الكامل (Build Verification)** | `compile_applet` | **نجح** (`Build succeeded - the applet is compiled`) | `VERIFIED` | لا توجد أخطاء تصريف بعد تعديل `VideoLibraryController.kt`, `VideosScreenComponents.kt`, `VideoPlayerSheets.kt`, `SonvaMediaBitmapLoader.kt`, `GlassComponents.kt`, و`Rm11TargetedCorrectionsTest.kt` |
| **الحزمة المركّزة للتصحيحات المستهدفة (`RM-11`)** | `./gradlew :app:testDebugUnitTest --tests "com.example.Rm11TargetedCorrectionsTest" --tests "com.example.Rm11LibraryPerformanceAndIndexingTest" --tests "com.example.VideoOrderAndControllerTest" --tests "com.example.VideosAndHiddenVaultRobolectricTest" --tests "com.example.PlaybackMediaSessionNotificationTest" --rerun --console=plain` | **نجح `25/25` عبر 5 حزم (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `31s` | `VERIFIED` | `Rm11TargetedCorrectionsTest` (`5/5`, `4.379s`), `Rm11LibraryPerformanceAndIndexingTest` (`7/7`, `4.488s`), `VideoOrderAndControllerTest` (`3/3`, `6.19s`), `VideosAndHiddenVaultRobolectricTest` (`6/6`, `3.662s`), `PlaybackMediaSessionNotificationTest` (`4/4`, `9.413s`)؛ شمل `Rm11TargetedCorrectionsTest` سباق `videoSyncSeq` داخل `stateMutex`، وحل المصغرات خارج الخيط الرئيسي مع الإعادة الفورية والإلغاء، وسباق آخر منتظر وإلغاء جميع المنتظرين في `SonvaMediaBitmapLoader`، وتحديث مفتاح Coil لـ `AlbumArtImage` عند تغيّر حجم ووقت تعديل الملف بنفس URI *(ملاحظة: لم تُعد تشغيل حزمة التراجع الكاملة هنا التزاماً بنطاق الفحص المركّز)* |
| **اختبارات الأجهزة الفعلية والمحاكي (Runtime)** | غير متاح في بيئة الخادم (لا يوجد Emulator/ADB) | **لم يُنفّذ** | `UNVERIFIED` | فحص سلوك `MediaStore` الفعلي على التخزين الحقيقي، التمرير البصري بـ `Coil` في العتاد الفعلي، واستخراج إطارات الفيديو الحقيقية تتطلب جهاز Android فعلياً |

---

## ملخص جلسة التحقق السابقة (`2026-12-10` — تنفيذ وإغلاق `RM-11`: أداء `MediaStore` والمكتبة الكبيرة)

| نوع الفحص | الأمر / الأداة | النتيجة الفعلية | الحالة | ملاحظات دقيقة |
|---|---|---|---|---|
| **البناء والتصريف الكامل (Build Verification)** | `compile_applet` | **نجح** (`Build succeeded - the applet is compiled`) | `VERIFIED` | لا توجد أخطاء تصريف بعد تعديل `MediaStoreRepository.kt`, `LibraryOrderCoordinator.kt`, `VideoOrderCoordinator.kt`, `SonvaLibraryViewModel.kt`, `VideoLibraryController.kt`, `MediaEngineHolder.kt`, `SonvaMediaBitmapLoader.kt`, `SonvaApp.kt`, `GlassComponents.kt`, `VideosScreenComponents.kt`, `VideoPlayerSheets.kt` و`Rm11LibraryPerformanceAndIndexingTest.kt` |
| **الحزمة المركّزة لأداء المكتبة والتراجعات (`RM-11`)** | `./gradlew :app:testDebugUnitTest --tests "com.example.Phase3LibraryOrderCoordinatorTest" --tests "com.example.Phase4DragDropAndPlaybackWiringTest" --tests "com.example.Rm10PreferencesAndQueueConsistencyTest" --tests "com.example.VideoOrderAndControllerTest" --tests "com.example.VideosAndHiddenVaultRobolectricTest" --tests "com.example.PlaybackMediaSessionNotificationTest" --tests "com.example.VideoIdentityEngineAndSyncTest" --tests "com.example.Rm11LibraryPerformanceAndIndexingTest" --rerun --console=plain` | **نجح `62/62` عبر 8 حزم (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `36s` | `VERIFIED` | `Rm11LibraryPerformanceAndIndexingTest` (`7/7`, `4.049s`), `Phase3LibraryOrderCoordinatorTest` (`10/10`, `0.157s`), `Phase4DragDropAndPlaybackWiringTest` (`19/19`, `9.194s`), `Rm10PreferencesAndQueueConsistencyTest` (`8/8`, `0.546s`), `VideoOrderAndControllerTest` (`3/3`, `4.852s`), `VideosAndHiddenVaultRobolectricTest` (`6/6`, `2.175s`), `PlaybackMediaSessionNotificationTest` (`4/4`, `1.524s`), `VideoIdentityEngineAndSyncTest` (`5/5`, `6.764s`) |
| **اختبارات الأجهزة الفعلية والمحاكي (Runtime)** | غير متاح في بيئة الخادم (لا يوجد Emulator/ADB) | **لم يُنفّذ** | `UNVERIFIED` | أداء `MediaStore` الحقيقي على وحدات التخزين، التمرير البصري بـ `Coil` في الشبكة/القائمة على العتاد الفعلي، واستخراج إطارات الفيديو الحقيقية تتطلب جهاز Android فعلياً |

### قياسات الأداء الحتمية في بيئة JVM / Robolectric (`1,600` مسار صوتي + `800` غلاف، و`500` فيديو)
> **تنبيه منهجي:** جميع الأرقام أدناه مقاسة داخل **JVM / Robolectric** باستخدام `MatrixCursor` وملفات مؤقتة؛ ولا تمثل قياساً مباشراً لعتاد حقيقي أو قرص Android أو عملية Binder الحقيقية.

| القياس (`1,600` صوت / `500` فيديو) | خط الأساس (`RM-10`) | بعد التحسين (`RM-11`) | التغيير / الملاحظة |
|---|---|---|---|
| `scanAudio` (`3` دورات كاملة) | `98.58 ms` متوسط `[128.85, 93.41, 73.50]` | `100.43 ms` متوسط `[182.80, 67.83, 50.66]` | الدورة الأولى باردة لتهيئة `JsonWriter`؛ الدورات الدافئة تحسنت (`50.66 ms` مقابل `73.50 ms`) + تخطي كتابة JSON المتطابقة وتخطي Cursor على API 30+ |
| `loadCachedAudio` (`1,600` مسار) | `51.12 ms` | `45.86 ms` دافئ (`120.34 ms` بارد) | تدفق `JsonReader` مقيّد الذاكرة بوسيط 32KB مع نقاط إلغاء تعاونية |
| `filterAndSortTracks` — `DEFAULT` سريع | `3.83 ms` | **`0.43 ms`** (**`-88.8%`**) | مسار `O(N)` يكتشف الترتيب اليدوي المطابق ويعيد المرجع نفسه بدون فرز |
| `filterAndSortTracks` — `DEFAULT` مبعثر | `3.83 ms` | **`1.34 ms`** (**`-65.0%`**) | مصفوفات رتب `IntArray` + `Arrays.sort` |
| `filterAndSortTracks` — `ARTIST` / `TITLE` | `3.97 ms` / `3.36 ms` | `2.38 ms` / `5.77 ms` | فرز في الخلفية (`Dispatchers.Default`) + تصفية `distinctUntilChanged` |
| `filterAndSortTracks` — بحث `"artist 4"` | `2.48 ms` | `4.81 ms` | يحافظ على الترتيب اليدوي أثناء البحث في وضع `DEFAULT` |
| `SmartLists` (`20` قراءة في الواجهة) | `29.08 ms` (متزامن بالخيط الرئيسي) | **`0.04 ms`** (**`-99.9%`**) | محسوبة سلفاً في `Dispatchers.Default` ومقدّمة عبر `StateFlow` |
| فرز الفيديو `500` (`Manual / Title / Date`) | `2.92` / `3.93` / `1.44 ms` | **`0.76` / `0.83` / `0.61 ms`** | تجميع مفاتيح `.lowercase()` مسبقة + مسار يدوي سريع |
| إشعار `Audio ContentObserver` عند تغيّر فيديو | `true` (استدعاء زائف) | **`false`** (`0` أحداث) | عزل كامل عبر `observeAudioMediaChanges` |

### الاختبارات السبعة في `Rm11LibraryPerformanceAndIndexingTest.kt` (`7/7` ناجحة خلال `4.049s`)
1. `largeLibraryAudioScan_indexesOver1500Tracks_deduplicatesAndFiltersShort_andSkipsUnchangedCacheRewrite`: فهرسة `1,600` مساراً صوتياً (مع `50` صفاً مكرراً و`30` مقطعاً قصيراً و`800` غلافاً مسبقاً) واسترداد الكاش ثم منع إعادة كتابة `audio_tracks_v1.json` عند التكرار غير المتغير.
2. `audioContentObserver_ignoresVideoMediaNotifications`: التحقق من تجاهل `observeAudioMediaChanges` لإشعارات `Video.Media` والاستجابة لإشعارات `Audio.Media` فقط.
3. `scanCancellationAndNewerScanPrecedence_andManualOrderPreservationAcrossRefresh`: إلغاء المسح الصوتي الأقدم وتغليب المسح الأحدث + حفظ الترتيب اليدوي (`DataStore`) عند حذف/إضافة مسارات من `MediaStore`.
4. `sortingCorrectness_searchPreservesManualOrder_videoSorts_andQueueCompatibility`: صحة فرز `DEFAULT/TITLE/ARTIST` والبحث مع الترتيب اليدوي والمسار السريع وجميع حقول فرز الفيديو الـ 5 وتوافق `MediaEngineHolder.loadQueue` + `syncLibraryTrackMove`.
5. `thumbnailDeduplication_cancellationSafety_signatureInvalidation_andBitmapLoaderCache`: توحيد `8` طلبات متزامنة إلى استدعاء استخراج واحد (`CoroutineStart.LAZY` + `synchronized(work)`), أمان إلغاء أحد المنتظرين دون إسقاط البقية، إلغاء كل المنتظرين، إبطال التوقيع عند تغيّر الحجم، وتقليص `<= 512px` ونجاح `LruCache` في `SonvaMediaBitmapLoader` دون لمس المشغّل من خيط الخلفية.
6. `videoScanPreQ_skipsSynchronousThumbExtraction_andResolvesLazily` (`SDK 28`): تخطي توليد مصغرات الفيديو داخل حلقة المسح وحلّها كسولياً فقط عند الطلب.
7. `largeLibraryAfterBenchmark_1600AudioTracksAnd500Videos`: تنفيذ قياسات ما بعد التحسين على `1,600` مقطع صوتي و`500` فيديو والتحقق من كل المخرجات.

---

## ملخص جلسة التحقق السابقة (`2026-12-10` — تنفيذ وإغلاق `RM-10` + التصحيح المستهدف لسباق الالتزام)

| نوع الفحص | الأمر / الأداة | النتيجة الفعلية | الحالة | ملاحظات دقيقة |
|---|---|---|---|---|
| **البناء والتصريف الكامل (Build Verification)** | `compile_applet` | **نجح** (`Build succeeded - the applet is compiled`) | `VERIFIED` | لا توجد أخطاء تصريف بعد تعديلات `LegacyFlutterPrefsMigrator.kt`, `MediaPreferences.kt`, `UserPreferencesRepository.kt`, `MediaEngineHolder.kt`, `NewAudioMonitorWorker.kt`, `SonvaLibraryViewModel.kt`, `Rm10PreferencesAndQueueConsistencyTest.kt` |
| **حزمة اختبارات التفضيلات والطابور والتراجعات لـ `RM-10`** | `./gradlew :app:testDebugUnitTest --tests "com.example.Rm10PreferencesAndQueueConsistencyTest" --tests "com.example.Phase1PreferencesPersistenceTest" --tests "com.example.Phase1QueuePersistenceJvmTest" --tests "com.example.Phase2QueueReorderResolverTest" --tests "com.example.LegacyFlutterPrefsMigratorTest" --tests "com.example.SettingsProAndBackupRobolectricTest" --tests "com.example.MusicPlayerRobolectricTest" --tests "com.example.PlaybackMediaSessionNotificationTest" --tests "com.example.EchoNotificationLocalizationTest" --tests "com.example.MediaEnginePlaybackRecoveryTest" --tests "com.example.StartupActivityRecreationRobolectricTest" --tests "com.example.StartupFlowRobolectricTest" --rerun --console=plain` | **نجح `76/76` عبر 12 حزمة مركّزة (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `32s` | `VERIFIED` | `Rm10PreferencesAndQueueConsistencyTest` (`8/8`, `9.584s`), `Phase1PreferencesPersistenceTest` (`8/8`, `0.362s`), `Phase1QueuePersistenceJvmTest` (`7/7`, `0.046s`), `Phase2QueueReorderResolverTest` (`13/13`, `0.01s`), `LegacyFlutterPrefsMigratorTest` (`2/2`, `0.104s`), `SettingsProAndBackupRobolectricTest` (`4/4`, `1.617s`), `MusicPlayerRobolectricTest` (`6/6`, `7.303s`), `PlaybackMediaSessionNotificationTest` (`4/4`, `0.225s`), `EchoNotificationLocalizationTest` (`5/5`, `1.416s`), `MediaEnginePlaybackRecoveryTest` (`5/5`, `0.268s`), `StartupActivityRecreationRobolectricTest` (`2/2`, `1.936s`), `StartupFlowRobolectricTest` (`12/12`, `2.381s`) |
| **اختبارات الأجهزة الفعلية والمحاكي (Runtime)** | غير متاح في بيئة الخادم (لا يوجد Emulator/ADB) | **لم يُنفّذ** | `UNVERIFIED` | الترقية على جهاز فعلي ببيانات تاريخية حقيقية واختبار قتل العملية الفعلي وإشعارات الخلفية الحقيقية تتطلب جهاز Android حقيقياً |

### الاختبارات الثمانية في `Rm10PreferencesAndQueueConsistencyTest.kt` (`8/8` ناجحة خلال `9.584s`)
1. `legacy media_prefs favorites and Flutter prefs migrate once and never resurrect cleared empty set`: ترحيل `media_prefs.favorites_ids` و`FlutterSharedPreferences` لمرة واحدة غير تدميرية وضمان عدم عودة المفضلات المحذوفة عند إعادة فتح DataStore.
2. `fresh repository and MediaPreferences preserve exact established default values`: التحقق من ثبات القيم الافتراضية المعتمدة (`DARK`, `AR`, `emptySet()`, `NotificationSettings()`, `PlaybackBehaviorSettings()`, `minAudioDurationSec=0`, وحالة الجلسة الافتراضية).
3. `MediaEngineHolder favorite toggles persist solely to DataStore and backup import updates playbackState`: حصر حفظ المفضلات في DataStore دون الكتابة العائدة إلى `media_prefs` وانعكاس استيراد النسخ الاحتياطي فورياً على `MediaEngineHolder.playbackState`.
4. `concurrent favorite toggles playlist edits and session progress writes preserve consistency`: صمود التحديثات المتزامنة (`setFavorite`, `addTracksToPlaylist`, `removeTrackFromPlaylist`, `setUserName`, `setMinAudioDurationSec`, تبديلات `MediaEngineHolder` المتلاحقة، و`savePlaybackProgress`) دون فقدان حقول أو عناصر.
5. `startup hydration does not overwrite early repeat shuffle or newer loadQueue mutations`: منع `restoreLastSession` من طمس `setRepeatMode`/`setShuffleMode` أو `loadQueue` الأحدث بعد الإقلاع.
6. `queue restoration reconciles ALL_SONGS with custom order while preserving entryId index position and modes`: توافق استعادة `ALL_SONGS` مع الترتيب المخصص والحفاظ على `entryId` و`currentIndex` و`positionMs` و`repeat`/`shuffle`.
7. `legacy queue upgrade corrupt preservation and concurrent NewAudioNotificationHelper sync stay safe`: ترقية `entryId` المستقرة وصون `last_queue` التالفة وحماية خط أساس إشعارات المسارات الجديدة تحت التزامن (`baselineMutex` — تحسين تزامن مجاور لا يُغلق `RM-15`).
8. `in-flight restore past initial generation check cannot commit stale queue after loadQueue or playAllFromLibrary`: اختبار تداخل حتمي يتحقق من عدم تمكن `restoreLastSession()` التي اجتازت فحص الجيل الأولي من كتابة طابور قديم بعد سبقها بـ `loadQueue` (+ `setRepeatMode`/`setShuffleMode`) أو `playAllFromLibrary` مع صمود الجلسة الأحدث بعد إعادة الفتح البارد للتخزين.

---

## ملخص جلسة التحقق السابقة (`2026-12-10` — إغلاق الفجوات النهائية المستهدفة لـ `RM-09` والتثبت الأمني لـ `ON_STOP`)

| نوع الفحص | الأمر / الأداة | النتيجة الفعلية | الحالة | ملاحظات دقيقة |
|---|---|---|---|---|
| **البناء والتصريف الكامل (Build Verification)** | `compile_applet` | **نجح** (`Build succeeded - the applet is compiled`) | `VERIFIED` | لا توجد أخطاء تصريف بعد تعديلات `PlayerTransitionCoordinator.kt`, `SonvaLibraryViewModel.kt`, `VideoLibraryController.kt`, `SonvaApp.kt`, `VideoPlayerScreen.kt`, `VideoPlaybackEngine.kt`, `VideoPlaybackService.kt`, `PlayerTransitionAndInterruptionTest.kt` |
| **حزمة اختبارات التراجع والتكامل لـ `RM-09`** | `./gradlew :app:testDebugUnitTest --tests "com.example.PlayerTransitionAndInterruptionTest" --tests "com.example.OrientationLockRobolectricTest" --tests "com.example.MiniPlayerMorphRobolectricTest" --tests "com.example.PlayitVideoPlayerRobolectricTest" --tests "com.example.StartupActivityRecreationRobolectricTest" --tests "com.example.VideoPositionPersistenceRobolectricTest" --tests "com.example.PlaybackMediaSessionNotificationTest" --tests "com.example.VideosAndHiddenVaultRobolectricTest" --rerun --console=plain` | **نجح `49/49` عبر 8 حزم (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `1m 20s` | `VERIFIED` | `PlayerTransitionAndInterruptionTest` (`20/20`, `37.188s`), `OrientationLockRobolectricTest` (`3/3`, `1.817s`), `MiniPlayerMorphRobolectricTest` (`3/3`, `1.336s`), `PlayitVideoPlayerRobolectricTest` (`3/3`, `2.452s`), `StartupActivityRecreationRobolectricTest` (`2/2`, `1.791s`), `VideoPositionPersistenceRobolectricTest` (`8/8`, `1.725s`), `PlaybackMediaSessionNotificationTest` (`4/4`, `0.426s`), `VideosAndHiddenVaultRobolectricTest` (`6/6`, `3.149s`) |
| **اختبارات الأجهزة الفعلية والمحاكي (Runtime)** | غير متاح في بيئة الخادم (لا يوجد Emulator/ADB) | **لم يُنفّذ** | `UNVERIFIED` | سلوك قفل النظام الفعلي على عتاد حقيقي، خدمة Foreground وإشعار MediaSession الفعلي، واستعادة النشاط بعد قتل العملية في نظام Android تتطلب جهاز Android حقيقياً |

### الاختبارات الستة الجديدة المضافة في `PlayerTransitionAndInterruptionTest.kt` (`15..20` — ليصبح الإجمالي `20/20`)
15. `resolveAppRequestedOrientationOrNull distinguishes loading null from persisted false and preserves overrides`: التحقق من عودة `null` فقط أثناء تحميل `videoAutoRotateFullscreen == null` مع غياب التخطي اليدوي، وإرجاع `PORTRAIT` لـ `false` المحفوظة و`SENSOR_LANDSCAPE` لـ `true` والتخطي اليدوي و`MusicPlayerRoute`.
16. `SonvaApp prevents transient portrait orientation on restored VideoPlayerRoute while persisted playbackBehavior loads`: اختبار Robolectric ببوابة `CompletableDeferred` على `DataStore` يتحقق من عدم فرض `SCREEN_ORIENTATION_PORTRAIT` مؤقتاً أثناء التحميل ثم تطبيق `SCREEN_ORIENTATION_SENSOR_LANDSCAPE` فور انبعاث `videoAutoRotateFullscreen = true`.
17. `SonvaApp stops Hidden Vault playback immediately on ON_STOP while preserving normal background playback`: التحقق من إيقاف مشغّل وجلسة `Hidden Vault` فور دخول النشاط حالة `CREATED` (`ON_STOP`) وقبل العودة إلى `ON_START` مع عدم استئناف التشغيل تلقائياً عند العودة إلى `ON_START`/`ON_RESUME`.
18. `SonvaApp stops Hidden Vault playback unconditionally on ON_STOP even when vaultLockState remains unlocked`: التحقق من أن أي جلسة `Hidden Vault` نشطة تُوقف وتُحرَّر بلا شرط في `ON_STOP` حتى عندما يبقى `vaultLockState.isUnlocked == true` (مثل تأخر القفل أو نشاط `isAuthenticatingPrompt`).
19. `SonvaApp preserves normal non-hidden background video playback across ON_STOP`: التحقق من بقاء التشغيل الخلفي للفيديو العادي (`fromHiddenVault = false`) سليماً ونشطاً عبر `ON_STOP` عندما يكون تشغيل الخلفية مفعّلاً.
20. `VideoPlaybackEngine and VideoPlaybackService keep live session across rapid normal-hidden-normal transitions and stale onDestroy`: التحقق من الحفاظ على الجلسة الحية الجديدة أثناء الانتقال السريع `normal(bg) -> hidden -> normal(bg)` دون استثناء تكرار معرف جلسة Media3 ودون مسح الجلسة الحية عند تنفيذ `onDestroy()` لخدمة سابقة متأخرة.

---

## ملخص جلسة التحقق السابقة (`2026-12-10` — المراجعة الهندسية النهائية وتصحيحات `RM-09`)

| نوع الفحص | الأمر / الأداة | النتيجة الفعلية | الحالة | ملاحظات دقيقة |
|---|---|---|---|---|
| **البناء والتصريف الكامل (Build Verification)** | `compile_applet` | **نجح** (`Build succeeded - the applet is compiled`) | `VERIFIED` | لا توجد أخطاء تصريف بعد تصحيح `PlayerTransitionCoordinator.kt`, `VideoPlaybackEngine.kt`, `VideoPlaybackService.kt`, `MiniPlayerMorph.kt`, `SonvaApp.kt`, `PlayerTransitionAndInterruptionTest.kt` |
| **حزمة اختبارات التراجع والتكامل لـ `RM-09`** | `./gradlew :app:testDebugUnitTest --tests "com.example.PlayerTransitionAndInterruptionTest" --tests "com.example.OrientationLockRobolectricTest" --tests "com.example.MiniPlayerMorphRobolectricTest" --tests "com.example.PlayitVideoPlayerRobolectricTest" --tests "com.example.StartupActivityRecreationRobolectricTest" --tests "com.example.VideoPositionPersistenceRobolectricTest" --tests "com.example.PlaybackMediaSessionNotificationTest" --tests "com.example.VideosAndHiddenVaultRobolectricTest" --rerun --console=plain` | **نجح `43/43` عبر 8 حزم (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `46s` | `VERIFIED` | `PlayerTransitionAndInterruptionTest` (`14/14`, `20.297s`), `OrientationLockRobolectricTest` (`3/3`, `2.553s`), `MiniPlayerMorphRobolectricTest` (`3/3`, `1.630s`), `PlayitVideoPlayerRobolectricTest` (`3/3`, `1.811s`), `StartupActivityRecreationRobolectricTest` (`2/2`, `1.671s`), `VideoPositionPersistenceRobolectricTest` (`8/8`, `1.928s`), `PlaybackMediaSessionNotificationTest` (`4/4`, `0.439s`), `VideosAndHiddenVaultRobolectricTest` (`6/6`, `3.049s`) |
| **اختبارات الأجهزة الفعلية والمحاكي (Runtime)** | غير متاح في بيئة الخادم (لا يوجد Emulator/ADB) | **لم يُنفّذ** | `UNVERIFIED` | الدوران الفعلي وسطح `TextureView` على عتاد حقيقي وإشعارات خدمة الفيديو الأمامية وسلوك القفل الفعلي عند الخروج من التطبيق تتطلب جهاز Android حقيقياً |

### الاختبارات الـ 14 المعتمدة في `PlayerTransitionAndInterruptionTest.kt` (`14/14` ناجحة خلال `20.297s`)
1. `orientation resolver enforces portrait defaults, unlocks music player, and respects video override`: التحقق من مرجعية الاتجاه الموحدة لجميع الحالات.
2. `resolveVideoForPlayerRoute rejects stale mismatched snapshot and engine videos`: التحقق من أولوية التطابق (`libraryVideo` > `stateVideo` > `engineVideo`) ورفض العناصر القديمة غير المطابقة لمعرّف المسار.
3. **`resolveVideoForPlayerRoute returns null when libraryVideo is non-null with mismatched id and neither state nor engine matches`** *(جديد)*: اختبار التراجع الإلزامي للتحقق من عودة `null` وعدم إرجاع `libraryVideo` غير المطابق كبديل احتياطي.
4. `evaluateVideoRouteNavigation deduplicates active video and replaces different video`: منع الدفع المكرر لمسار الفيديو نفسه واستبداله النظيف عند اختلاف الفيديو أو حالة الخزنة.
5. `MiniPlayerMorphState snapCollapsed synchronously zeroes progress and collapses null track overlay`: تصفير `progress`/`isActive` فورياً في الإطار نفسه وانهيار التراكب عند غياب المقطع.
6. `VideoPlaybackEngine openAndPlay deduplicates duplicate open and preserves session state unless forceRestart`: عدم إعادة إنشاء/تهيئة الفيديو النشط وحفظ حالة `A-B` إلا عند `forceRestart = true`.
7. `MediaEngineHolder loadQueue autoPlay=false leaves active video playing while autoPlay=true pauses video`: عدم مقاطعة الفيديو عند تحميل طابور موسيقى صامت وإيقافه عند التشغيل الفعلي.
8. `VideoPlaybackEngine pauseIfPlaying cancels pending hydration prepare job`: إلغاء تحضير الفيديو المعلّق قبل التهيئة حتى لا يسرق الصوت بعد بدء الموسيقى.
9. `VideoPlayerScreen with manageOrientationLocally false preserves host orientation on dispose`: عدم طمس توجيه المضيف أثناء تلاشي خروج `VideoPlayerScreen`.
10. `VideoPlaybackEngine openAndPlay pauses active music playback`: التحقق من إيقاف `playWhenReady` للموسيقى فوراً عند فتح وتشغيل الفيديو.
11. `MiniPlayerMorphState rapid expand-collapse-expand settles cleanly expanded`: ثبات السباقات السريعة لحالة التمدد والانكماش.
12. **`MiniPlayerMorphState snapCollapsed during active drag ignores subsequent onDragCancel and onDragEnd`** *(جديد)*: التحقق من أن `snapCollapsed()` أثناء السحب يمنع `onDragCancel()`/`onDragEnd()` اللاحق من إعادة تفعيل التراكب.
13. **`VideoPlaybackEngine pauseIfPlaying after cancelling pending prepare preserves saved resume position on reopen`** *(جديد)*: التحقق من عدم ضياع موضع الاستئناف المحفوظ (`42_500ms`) أو الكتابة فوقه بـ `0L` بعد إلغاء التحضير المؤجل عبر `pauseIfPlaying()` ثم إعادة الفتح بـ `forceRestart = false`.
14. **`VideoPlaybackEngine opening hidden vault video clears prior background service session`** *(جديد)*: التحقق من إيقاف خدمة الخلفية وتحرير `MediaSession` بأمان دون خطأ `session not found` عند الانتقال من فيديو عادي يعمل بالخلفية إلى فيديو في `Hidden Vault`.

---

## ملخص جلسة التحقق السابقة (`2026-12-10` — تنفيذ `RM-09`: تحسينات انتقال المشغّل وتنسيق المقاطعات)

| نوع الفحص | الأمر / الأداة | النتيجة الفعلية | الحالة | ملاحظات دقيقة |
|---|---|---|---|---|
| **البناء والتصريف الكامل (Build Verification)** | `compile_applet` | **نجح** (`Build succeeded - the applet is compiled`) | `VERIFIED` | لا توجد أخطاء تصريف بعد إضافة `PlayerTransitionCoordinator.kt` وتعديل `MainActivity.kt`, `MiniPlayerMorph.kt`, `VideoPlaybackEngine.kt`, `MediaEngineHolder.kt`, `SonvaPlayerViewModel.kt`, `VideoPlayerScreen.kt`, `SonvaApp.kt` |
| **اختبارات الانتقال والمقاطعات والتراجعات (`RM-09`)** | `./gradlew :app:testDebugUnitTest --tests "com.example.PlayerTransitionAndInterruptionTest" --tests "com.example.OrientationLockRobolectricTest" --tests "com.example.MiniPlayerMorphRobolectricTest" --tests "com.example.PlayitVideoPlayerRobolectricTest" --tests "com.example.StartupActivityRecreationRobolectricTest" --tests "com.example.VideoPositionPersistenceRobolectricTest" --console=plain` | **نجح `29/29` عبر 6 حزم (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `35s` | `VERIFIED` | `PlayerTransitionAndInterruptionTest` (`10/10`, `4.234s`), `OrientationLockRobolectricTest` (`3/3`, `3.780s`), `MiniPlayerMorphRobolectricTest` (`3/3`, `16.076s`), `PlayitVideoPlayerRobolectricTest` (`3/3`, `1.920s`), `StartupActivityRecreationRobolectricTest` (`2/2`, `1.271s`), `VideoPositionPersistenceRobolectricTest` (`8/8`, `1.952s`) |
| **اختبارات الأجهزة الفعلية والمحاكي (Runtime)** | غير متاح في بيئة الخادم (لا يوجد Emulator/ADB) | **لم يُنفّذ** | `UNVERIFIED` | السلاسة البصرية الفعلية لسطح `TextureView` والدوران على الأجهزة الحقيقية واختبار `Surface` والتمرير بالعتاد تتطلب جهاز Android فعلياً |

---

## ملخص جلسة التحقق السابقة (`2026-12-10` — تنفيذ `RM-07`: حفظ تفضيلات `Verse` الدائم وتوضيح الروابط الخارجية)

| نوع الفحص | الأمر / الأداة | النتيجة الفعلية | الحالة | ملاحظات دقيقة |
|---|---|---|---|---|
| **البناء والتصريف الكامل (Build Verification)** | `compile_applet` | **نجح** (`Build succeeded - the applet is compiled`) | `VERIFIED` | لا توجد أخطاء تصريف بعد تعديل `MediaModels.kt`, `LegacyFlutterPrefsMigrator.kt`, `UserPreferencesRepository.kt`, `SonvaPlayerViewModel.kt`, `SonvaApp.kt`, `MusicPlayerScreen.kt`, `SonvaStrings.kt`, `LyricsScreens.kt` |
| **اختبارات حفظ تفضيلات `Verse` والتراجعات المرتبطة (`RM-07`)** | `./gradlew :app:testDebugUnitTest --tests "com.example.VersePreferencesPersistenceTest" --tests "com.example.FourScreensThemeAndProFeaturesRobolectricTest" --tests "com.example.MusicPlayerRobolectricTest" --tests "com.example.SonvaUiRobolectricTest" --tests "com.example.Phase1PreferencesPersistenceTest" --console=plain` | **نجح `33/33` عبر 5 حزم (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `48s` | `VERIFIED` | `VersePreferencesPersistenceTest` (`5/5`, `18.902s`): حفظ واستعادة `syncOffsetMs` و`fontScaleLevel` لكل مقطع في DataStore، منع الكتابة الزائدة، هوية المقطع الآمنة، صمود `SonvaPlayerViewModel` عبر إعادة التشغيل والتبديل السريع، واجهة `LyricsScreen` وحساب الـ `Seek` مع الإزاحة، وتسميات الروابط الخارجية AR/EN/FR؛ إضافةً لنجاح `FourScreensThemeAndProFeaturesRobolectricTest` (`6/6`, `3.680s`) و`MusicPlayerRobolectricTest` (`6/6`, `3.227s`) و`SonvaUiRobolectricTest` (`8/8`, `2.555s`) و`Phase1PreferencesPersistenceTest` (`8/8`, `0.429s`) |
| **اختبارات الأجهزة الفعلية والمحاكي (Runtime)** | غير متاح في بيئة الخادم (لا يوجد Emulator/ADB) | **لم يُنفّذ** | `UNVERIFIED` | سلوك المتصفح الخارجي وإعادة تشغيل الجهاز الفعلي يتطلبان جهاز Android حقيقياً |

### الاختبارات الخمسة الجديدة في `RM-07` (`VersePreferencesPersistenceTest.kt` — `5/5` ناجحة خلال `18.902s`)
1. `saves and restores per-track syncOffsetMs and fontScaleLevel across repository recreation`: استمرارية القيم المستقلة لكل مقطع عبر إعادة إنشاء `UserPreferencesRepository` على نفس ملف DataStore، ومنع الكتابات المكررة، وإزالة السجل عند إعادته إلى الافتراضي.
2. `track identity handles incomplete metadata safely without cross-track collisions`: التحقق من `resolveTrackKey` عبر `id` ثم `__uri__` ثم `__path__`، وتجاهل المقاطع عديمة البيانات الوصفية/الفارغة دون تداخل أو كتابات زائدة.
3. `SonvaPlayerViewModel persists across simulated process restart and rapid track switches`: التحقق من التحديث الفوري دون وميض، وإلغاء القراءة القديمة عند التبديل السريع، وبقاء التفضيلات بعد تدمير `ViewModelStore` وإعادة إنشاء `DataStore` و`ViewModel`.
4. `LyricsScreen restores per-track preferences and preserves seek and offset sync behavior`: التحقق من واجهة `LyricsScreen` عند ضبط `+1.0s`/`L` و`-0.5s`/`S` لمقطعين مختلفين، وحساب `onSeekTo(line.timeMs - syncOffsetMs)`، واستعادة تفضيلات كل مقطع بعد التخلص من الشاشة والعودة إليها.
5. `external search and translation labels are explicit across AR EN FR and preserve URLs`: التحقق من وضوح التسميات الخارجية (`Google` / `Genius` / `Translate via Google`) عبر اللغات الثلاث وأيقونة/أزرار الترجمة في الشريط السفلي وقائمة الثلاث نقاط وحالة الفراغ مع إرسال نوايا `ACTION_VIEW` إلى نفس الروابط المعتمدة.

---

## ملخص جلسة التحقق السابقة (`2026-12-10` — تنفيذ `RM-05`: توطين إشعارات الصوت و`Echo`)

| نوع الفحص | الأمر / الأداة | النتيجة الفعلية | الحالة | ملاحظات دقيقة |
|---|---|---|---|---|
| **البناء والتصريف الكامل (Build Verification)** | `compile_applet` | **نجح** (`Build succeeded - the applet is compiled`) | `VERIFIED` | لا توجد أخطاء تصريف بعد تعديل `SonvaStrings.kt`, `EchoNotificationLocalizer.kt`, `NewAudioMonitorWorker.kt`, `PlaybackService.kt`, `UserPreferencesRepository.kt`, `MediaEngineHolder.kt` |
| **اختبارات توطين إشعارات `Echo` و`PlaybackService` والتوافق (`RM-05`)** | `./gradlew :app:testDebugUnitTest --tests "com.example.EchoNotificationLocalizationTest" --tests "com.example.PlaybackMediaSessionNotificationTest" --console=plain` | **نجح `9/9` عبر حزمتين (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `16s` | `VERIFIED` | `EchoNotificationLocalizationTest` (`5/5`, `10.746s`): توطين `Echo` و`PlaybackService` عبر AR/EN/FR، تحديث القنوات موضعياً دون حذف تفضيلات المستخدم أو تكرار، ومنع الإشعارات الزائدة في الخمول؛ `PlaybackMediaSessionNotificationTest` (`4/4`, `0.312s`): لا يوجد أي تراجع في `MediaSession` أو `VideoPlaybackService` |
| **اختبارات الأجهزة الفعلية والمحاكي (Runtime)** | غير متاح في بيئة الخادم (لا يوجد Emulator/ADB) | **لم يُنفّذ** | `UNVERIFIED` | سلوك ظل الإشعارات وتحديث اسم القناة على أجهزة OEM الفعلية يتطلب جهاز Android حقيقياً |

---

## ملخص جلسة التحقق السابقة (`2026-12-10` — دورة الأنظمة الذكية: `RM-16` + `RM-14` + `RM-17` + `RM-18`)

| نوع الفحص | الأمر / الأداة | النتيجة الفعلية | الحالة | ملاحظات دقيقة |
|---|---|---|---|---|
| **البناء والتصريف الكامل (Build Verification)** | `compile_applet` | **نجح** (`Build succeeded - the applet is compiled`) | `VERIFIED` | لا توجد أخطاء تصريف في `app` أو معالجات `KSP`/`Room` (`AuraDatabase` و`SonvaPegelDatabase`) |
| **اختبارات Canvas وAura والاستوديو وتراجعات المرحلة 1** | `./gradlew :app:testDebugUnitTest --tests "com.example.CanvasVisualizerEnhancementsTest" --tests "com.example.AuraFoundationAndIntelligenceTest" --tests "com.example.SonvaAudioIntegrationTest" --tests "com.example.SonvaUiRobolectricTest" --tests "com.example.Phase1PreferencesPersistenceTest" --tests "com.example.SonvaReverbAudioProcessorTest" --tests "com.example.VideoPositionPersistenceRobolectricTest" --tests "com.example.MiniPlayerMorphRobolectricTest" --console=plain` | **نجح `47/47` عبر 8 حزم (`0` فشل، `0` أخطاء، `0` تجاوز)** خلال `41s` | `VERIFIED` | `CanvasVisualizerEnhancementsTest` (`5/5`, `15.327s`), `AuraFoundationAndIntelligenceTest` (`5/5`, `1.184s`), `SonvaAudioIntegrationTest` (`7/7`, `6.275s`), `SonvaUiRobolectricTest` (`8/8`, `3.529s`), `Phase1PreferencesPersistenceTest` (`8/8`, `0.613s`), `SonvaReverbAudioProcessorTest` (`3/3`, `0.208s`), `VideoPositionPersistenceRobolectricTest` (`8/8`, `2.235s`), `MiniPlayerMorphRobolectricTest` (`3/3`, `1.615s`) |
| **اختبارات الأجهزة الفعلية والمحاكي (Runtime)** | غير متاح في بيئة الخادم | **لم يُنفّذ** | `UNVERIFIED` | الفحص السماعي على عتاد حقيقي وأداء الرسم على الشاشة الحقيقية يتطلب جهازاً فعلياً |

---

## ملخص جلسة التحقق السابقة (`2026-12-10` — بعد تنفيذ `RM-03` و`RM-04` و`RM-06`)

| نوع الفحص | الأمر / الأداة | النتيجة الفعلية | الحالة | ملاحظات دقيقة |
|---|---|---|---|---|
| **اختبارات Reverb وتكامل الاستوديو (`RM-03`)** | `./gradlew :app:testDebugUnitTest --tests "com.example.SonvaAudioIntegrationTest" --tests "com.example.SonvaReverbAudioProcessorTest" --console=plain` | **نجح `10/10` (`SonvaAudioIntegrationTest` `7/7` في `21.295s` + `SonvaReverbAudioProcessorTest` `3/3` في `0.269s`)** | `VERIFIED` | يتحقق من تفعيل محرك الصوت و`MediaEngineHolder.reverbProcessor` تلقائياً عند اختيار غرفة Reverb أو تشغيل المفتاح والمحرك مطفأ، ومنع التفعيل العرضي عند التحويل إلى `NONE` |
| **اختبارات `visualizerStyle` و`MiniPlayer` (`RM-04` + `RM-06`)** | `./gradlew :app:testDebugUnitTest --tests "com.example.Phase1PreferencesPersistenceTest" --tests "com.example.PegelPhase1StorageAndAssetsTest" --tests "com.example.SonvaAudioIntegrationTest" --tests "com.example.MiniPlayerMorphRobolectricTest" --tests "com.example.SonvaUiRobolectricTest" --console=plain` | **نجح `33/33` (`8/8` + `7/7` + `7/7` + `3/3` + `8/8`)** | `VERIFIED` | يتحقق من ترحيل `EQ_VISUALIZER_STYLE` إلى `CANVAS_VISUALIZER_STYLE` دون المساس بمفاتيح `eq_*`، وتوافق `MiniPlayer` بعد رفع `shadowElevation` إلى `8.dp * morphAlpha` |

---

## ملخص جلسة التحقق السابقة (`2026-12-09` — بعد تنفيذ `RM-02`)

| نوع الفحص | الأمر / الأداة | النتيجة الفعلية | الحالة | ملاحظات دقيقة |
|---|---|---|---|---|
| **الفحص الثابت للكود والبناء** | مراجعة مباشرة للمصدر والإعدادات | مكتمل | `VERIFIED` | فحص حزم `com.example.*` والـ 37 ملف اختبار تحت `app/src/test/java/com/example` |
| **البناء والتصريف (Build Verification)** | `compile_applet` | **نجح** (`Build succeeded`) | `VERIFIED` | لا توجد أخطاء تصريف في الكود أو الموارد أو معالجة KSP/Room |
| **اختبارات الوحدة وRobolectric** | `./gradlew :app:testDebugUnitTest --console=plain` (دون متغيرات بيئة إضافية) | **نجح `37/37` حزمة — `213/213` اختباراً (`0` فشل، `0` خطأ، `0` تجاوز)** | `VERIFIED` | الزمن الفعلي للتشغيل الكامل: `57s` (إجمالي أزمنة ملفات XML: `42.21s`). الاختبارات من نوع JVM/Robolectric وليست اختبارات أجهزة فعلية |
| **اختبارات الأجهزة الفعلية والمحاكي (Runtime)** | غير متاح في بيئة الخادم (لا يوجد Emulator/ADB) | **لم يُنفّذ** | `UNVERIFIED` | مطلوب للتحقق الفعلي من العتاد الصوتي وخدمات الخلفية واستئناف الفيديو على جهاز فعلي |

### الاختبارات الثمانية الجديدة في `RM-02` (`VideoPositionPersistenceRobolectricTest.kt` — `8/8` ناجحة خلال `1.37s`)
1. `persists playback position across simulated process death and cold-restores without blocking`: الحفظ في DataStore وإعادة الاستعادة عند التشغيل البارد بعد محاكاة قتل العملية دون حجب الخيط الرئيسي.
2. `queue switching saves outgoing position while starting next previous and picked item from zero`: حفظ موضع الفيديو المغادر عند التنقل (`Next`/`Previous`/`Queue Index`) مع بدء العنصر الجديد من `0L`.
3. `VideoPlaybackService onTaskRemoved and onDestroy flush active position to DataStore`: التحقق من تفريغ الموضع النشط عند `onTaskRemoved` و`onDestroy`.
4. `disabling rememberPlaybackPosition clears memory and DataStore and prevents restoring stale entries`: مسح الذاكرة وDataStore ومنع حفظ أو استعادة مواضع قديمة عند تعطيل التذكّر.
5. `near-end short duration and past-duration positions normalize and reset cleanly`: تصفير المواضع عند النهاية وآخر `2.5s` وتجاهل المقاطع `< 2501ms` وتقييد القيم المتجاوزة للمدة.
6. `hidden vault videos keep position in memory during session but never leak to DataStore`: بقاء مواضع `Hidden Vault` بالذاكرة فقط أثناء الجلسة وعدم تسرب معرفاتها أو مواضعها إلى DataStore. *(تنبيه نطاق: تغيّر هوية الملفات بعد النقل/إعادة التسمية غير مشمول ولم يُختبر كحل في `RM-02`.)*
7. `repository bounds saved video positions to 250 entries by recency and excludes them from backup`: التحقق من سقف `250` سجلاً بإزالة الأقدم واستبعاد المواضع من `exportFullAppBackupJson()`.
8. `debounced seek persists without immediate pause and cancelling remember prevents stale write`: الحفظ المؤجل للـ `Seek` (`350ms`) وإلغاء الكتابة المعلقة عند تعطيل التذكّر مباشرة.

---

## سجل جلسة التحقق السابقة (`2026-12-09` — بعد تنفيذ `RM-01`)

| نوع الفحص | الأمر / الأداة | النتيجة الفعلية | الحالة | ملاحظات دقيقة |
|---|---|---|---|---|
| **الفحص الثابت للكود والبناء** | مراجعة مباشرة للمصدر والإعدادات + `grep` | مكتمل | `VERIFIED` | فحص حزم `com.example.*` و`gradle/libs.versions.toml` و`app/build.gradle.kts` و`AndroidManifest.xml` والـ 36 ملف اختبار تحت `app/src/test/java/com/example` |
| **البناء والتصريف (Build Verification)** | `compile_applet` | **نجح** (`Build succeeded`) | `VERIFIED` | لا توجد أخطاء تصريف في الكود أو الموارد أو معالجة KSP/Room |
| **اختبارات الوحدة وRobolectric** | `./gradlew :app:testDebugUnitTest --console=plain` (دون متغيرات بيئة إضافية) | **نجح `36/36` حزمة — `205/205` اختباراً (`0` فشل، `0` خطأ، `0` تجاوز) عبر 4 تشغيلات متتالية** | `VERIFIED` | الأزمنة الفعلية للتشغيل الكامل: `49s`، `45s`، `46s`، `43s` (مع إعادة تشغيل `--rerun` في التشغيلات الثلاث الأخيرة للتحقق من الاستقرار) |
| **اختبارات الأجهزة الفعلية والمحاكي (Runtime)** | غير متاح في بيئة الخادم (لا يوجد Emulator/ADB) | **لم يُنفّذ** | `UNVERIFIED` | مطلوب للتحقق الفعلي من العتاد الصوتي وخدمات الخلفية |

---

## جرد ملفات الاختبار المتحققة في المشروع (`37` ملفاً — `213` اختباراً تحت `app/src/test/java/com/example/`)

تم التحقق الفعلي من جميع الحزم الـ 37 بنجاح (`0` فشل، `0` أخطاء، `0` تجاوز):

- `AudioTrimmerAndApkShareTest.kt` (`7` اختبارات — `6.92s`)
- `ExampleRobolectricTest.kt` (`1` اختبار — `0.05s`)، `ExampleUnitTest.kt` (`1` اختبار — `0.00s`)
- `FourScreensThemeAndProFeaturesRobolectricTest.kt` (`6` اختبارات — `6.50s`)
- `HiddenVaultCryptoTest.kt` (`3` اختبارات — `3.00s`)
- `LegacyFlutterPrefsMigratorTest.kt` (`2` اختبارات — `0.12s`)
- `LyricsAndEqualizerTest.kt` (`9` اختبارات — `0.10s`)
- `MediaEnginePlaybackRecoveryTest.kt` (`5` اختبارات — `1.05s`)
- `MiniPlayerMorphRobolectricTest.kt` (`3` اختبارات — `0.84s`)
- `MusicPlayerRobolectricTest.kt` (`6` اختبارات — `2.55s`)
- `OrientationLockRobolectricTest.kt` (`3` اختبارات — `1.19s`)
- `PegelEngineIntegrationTest.kt` (`5` اختبارات — `0.02s`)، `PegelFullIntegrationTest.kt` (`6` اختبارات — `0.89s`)، `PegelPhase1StorageAndAssetsTest.kt` (`7` اختبارات — `0.38s`)، `PegelPhase2IntegrationTest.kt` (`7` اختبارات — `0.01s`)
- `Phase1PreferencesPersistenceTest.kt` (`7` اختبارات — `0.23s`)، `Phase1QueuePersistenceJvmTest.kt` (`7` اختبارات — `0.03s`)، `Phase2QueueReorderResolverTest.kt` (`13` اختباراً — `0.01s`)، `Phase3LibraryOrderCoordinatorTest.kt` (`10` اختبارات — `0.10s`)، `Phase3LibraryOrderDataStoreTest.kt` (`1` اختبار — `0.05s`)، `Phase4DragDropAndPlaybackWiringTest.kt` (`19` اختباراً — `3.39s`)
- `PlaybackMediaSessionNotificationTest.kt` (`4` اختبارات — `0.44s`)
- `PlayitVideoPlayerRobolectricTest.kt` (`3` اختبارات — `0.74s`)
- `SettingsProAndBackupRobolectricTest.kt` (`4` اختبارات — `1.07s`)
- `SonvaAudioIntegrationTest.kt` (`6` اختبارات — `2.73s`)، `SonvaDeviceLayerPhase2Test.kt` (`4` اختبارات — `0.31s`)، `SonvaMasterVolumePhase2Test.kt` (`8` اختبارات — `0.08s`)، `SonvaReverbAudioProcessorTest.kt` (`3` اختبارات — `0.15s`)، `SonvaUiRobolectricTest.kt` (`8` اختبارات — `1.45s`)
- `SplashScreenRobolectricTest.kt` (`6` اختبارات — `0.92s`)، `StartupActivityRecreationRobolectricTest.kt` (`2` اختبارات — `0.61s`)، `StartupFlowRobolectricTest.kt` (`12` اختباراً — `1.44s`)
- `VideoIdentityEngineAndSyncTest.kt` (`5` اختبارات — `0.11s`)، `VideoOrderAndControllerTest.kt` (`3` اختبارات — `1.75s`)، `VideoPositionPersistenceRobolectricTest.kt` (`8` اختبارات — `1.37s`)، `VideosAndHiddenVaultRobolectricTest.kt` (`6` اختبارات — `1.39s`)
- `WelcomeAndSettingsColorSwatchRobolectricTest.kt` (`3` اختبارات — `0.32s`)

---

## ما يتطلب تحققاً ميدانياً على جهاز فعلي (`Android Physical Device Checklist`)

1. اختبار المؤثرات الصوتية الفعلية لـ Pegel (`DynamicsProcessing`, `BassBoost`, `Virtualizer`) عبر جلسة خاصة (`PRIVATE_FIRST`) والسقوط الآمن (`Session 0`) على أجهزة مصنّعين مختلفين.
2. اختبار تضخيم الصوت فوق `100%` وحتى `180%` ومعالج الصدى `SonvaReverbAudioProcessor` للـ 6 غرف سماعياً ضد التشويه أو القطع.
3. اختبار `NewAudioMonitorWorker` في الخلفية الحقيقية وقنوات الإشعار في Android O+.
4. اختبار تعديل وسوم ID3 عبر `MediaStore.createWriteRequest` على Android 11+، والمصادقة البيومترية (`BiometricPrompt`)، ووضع `Picture-in-Picture` أثناء الفيديو.
