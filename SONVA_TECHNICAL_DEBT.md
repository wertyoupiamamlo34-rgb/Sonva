# SONVA — سجل الديون التقنية والمشكلات المفتوحة (Technical Debt & Issues)

**المرجع:** القسم 12 من `SONVA_DEVELOPMENT_MASTER_PLAN.md`  
**آخر تحديث:** 2026-12-12  
**ملاحظة:** مستند بالكامل على فحص الشيفرة الفعلية والنتائج المتحققة.

---

## أولوية حرجة / عالية (`P0` – `P1`)

### `TD-001` [`P1` — Resolved / Closed (`RM-02`)] فقدان مواضع استئناف الفيديو بعد إغلاق التطبيق
- **الموقع:** `LegacyFlutterPrefsMigrator.kt`, `MediaModels.kt`, `UserPreferencesRepository.kt`, `VideoPlaybackEngine.kt`, `VideoPlaybackService.kt`, `SonvaApp.kt`, `VideoPositionPersistenceRobolectricTest.kt`
- **الوصف والحل المطبّق:**
  1. إضافة مفتاح `VIDEO_PLAYBACK_POSITIONS_JSON` (`video_playback_positions_v1`) ونموذج `VideoPlaybackPositionEntry` مع دوال القراءة والحفظ والتقليم في `UserPreferencesRepository` (حد أقصى `250` سجلاً بالأحدث عبر `updatedAtMs`، ومسح ذري عند تعطيل `rememberPlaybackPosition`).
  2. إبقاء `lastPositionsMs` كذاكرة سريعة محمية بـ `stateLock` مع تحميل أولي غير حاجب للخيط الرئيسي (`ensureHydrated`) وحفظ متسلسل ومجمّع (`5000ms` أثناء التشغيل، `350ms` لـ `seekTo`/`seekBy`، وحفظ فوري عند الإيقاف المؤقت و`STATE_ENDED` وتبديل القائمة و`stopAndReleaseSession` و`ON_STOP` و`onTaskRemoved`/`onDestroy`).
  3. تصفير المواضع المنتهية أو ضمن آخر `2.5s` واستبعاد المقاطع القصيرة جداً (`< 2501ms`).
  4. **الخصوصية وحدود النطاق:** مواضع فيديوهات `Hidden Vault` تبقى بالذاكرة فقط أثناء الجلسة ومستثناة تماماً من التخزين الدائم والنسخ الاحتياطي؛ كما أن استمرار الموضع عند تغيّر `MediaStore ID` بعد نقل أو إعادة تسمية الملف يظل خارج نطاق `RM-02` وغير محلول ضمنها.
- **التحقق:** نجحت حزمة الاختبارات الكاملة `./gradlew :app:testDebugUnitTest --console=plain` (`37/37` حزمة، `213/213` اختباراً، `0` فشل، `0` أخطاء، `0` تجاوز خلال `57s` — متضمنةً `8/8` اختبارات جديدة في `VideoPositionPersistenceRobolectricTest`)؛ وتبقى اختبارات الأجهزة الفعلية `UNVERIFIED`.
- **المرحلة المرتبطة:** M03 (Video Core)

### `TD-002` [`P1` — Open] تجزؤ نظام النسخ الاحتياطي وفقدان بيانات مستخدم مهمة
- **الموقع:** `UserPreferencesRepository.kt` (`exportFullAppBackupJson`/`importFullAppBackupJson`) و`data/pegel/PegelBackup.kt`
- **الوصف:** يوجد مساران منفصلان لا يغطيان: الترتيب اليدوي للأغاني والفيديوهات، عدادات التشغيل (`playCounts`/`lastPlayedAt`)، صور الخلفية/الأفاتار، موضع/طابور التشغيل، مع عدم وجود بيان واضح للمستخدم حول ما هو مشمول ومستثنى.
- **المرحلة المرتبطة:** M12 (Integration & Data)

### `TD-003` [`P1` — Resolved / Closed (`RM-03` + `RM-04`)] عدم تفعيل محرك الصوت تلقائياً عند اختيار غرفة Reverb وازدواجية `eq_*`
- **الموقع:** `ui/sonva/SonvaAudioScreen.kt`, `ui/viewmodel/SonvaPlayerViewModel.kt`, `data/preferences/UserPreferencesRepository.kt`, `data/preferences/LegacyFlutterPrefsMigrator.kt`
- **الوصف والحل المطبّق:**
  1. **مُغلق (`RM-03`):** استدعاء `ensurePegelEnabled()` داخل `onSelectReverb` عند `room != ReverbRoom.NONE` وتمرير `soundVm::mutate` لـ `onMutateSound` حتى يتفعّل المحرك ومعالج `reverbProcessor` تلقائياً عند اختيار أي غرفة دون إعادة تشغيله عند تحويل المفتاح إلى `NONE` (`SonvaAudioIntegrationTest` `7/7` و`SonvaReverbAudioProcessorTest` `3/3`).
  2. **مُغلق (`RM-04`):** فصل مصدر `visualizerStyle` إلى `UserPrefKeys.CANVAS_VISUALIZER_STYLE` (`canvas_visualizer_style_v1`) و`visualizerStyleFlow` مع ترحيل `EQ_VISUALIZER_STYLE` في `ensureMigrated()` وقراءة احتياطية متوافقة، وإضافة `SonvaPlayerViewModel.visualizerStyle` وربط `SonvaAudioScreen` به مباشرة (`Phase1PreferencesPersistenceTest` `8/8` و`SonvaAudioIntegrationTest` `7/7`).
- **المرحلة المرتبطة:** M04 / M05 / M06

### `TD-004` [`P1` — Resolved / Closed (`RM-01`)] عدم القدرة على إتمام تشغيل حزمة اختبارات الوحدة `:app:testDebugUnitTest` ضمن المهلة
- **الموقع:** `app/build.gradle.kts` واختبارات `SplashScreenRobolectricTest.kt`, `OrientationLockRobolectricTest.kt`, `StartupActivityRecreationRobolectricTest.kt`, `StartupFlowRobolectricTest.kt`
- **الوصف والحل المطبّق:**
  1. ضبط `maxHeapSize = "2048m"` وحل مسار `maven.repo.local` في `testOptions.unitTests.all` داخل `app/build.gradle.kts`.
  2. استبدال `performScrollTo()` العالقة مع `autoAdvance = false` في `SplashScreenRobolectricTest` بتمرير دلالي صريح مع تحريك ساعة الإطارات.
  3. توحيد تنظيف دورة حياة `DataStore` في `OrientationLockRobolectricTest`, `StartupActivityRecreationRobolectricTest`, `StartupFlowRobolectricTest` (تفريغ `MainLooper` وإعادة ضبط `MediaEngineHolder` وإلغاء `storeJob` مع مهلة صريحة تفشل بصراحة عند التسرب).
- **التحقق:** نجحت 4 تشغيلات متتالية لـ `./gradlew :app:testDebugUnitTest --console=plain` (`36/36` ملفاً، `205/205` اختباراً، `0` فشل، `0` تجاوز) خلال `43s`–`49s`.
- **المرحلة المرتبطة:** M01 / M13

---

## أولوية متوسطة (`P2`)

### `TD-005` [`P2` — Open] شيفرة معزولة أو يتيمة غير متصلة بمسار التنفيذ الفعلي
- **المواقع:**
  - `MediaEngineHolder.kt` (`dspAudioProcessor = SonvaDspAudioProcessor()`, `attachAudioEffects()` المعطّلة عند `usePegelOnly = true`)
  - `SonvaAudioScreen.kt` (منطق وطلب صلاحية `RECORD_AUDIO` و`visualizerNeedsMic` رغم اعتماد `SonvaPcmTapProcessor`)
  - `ui/pegel/` (`PegelSuggestionBanner`, `PegelEqCard`, `PegelCurveView`, `PegelEffectCard` غير مربوطة بأي شاشة نشطة)
  - `AndroidManifest.xml` / `playback/MediaActionReceiver.kt` (أوامر مخصصة لا يستخدمها `PlaybackService` الحالي)
- **المخاطر:** تضليل قراءة البنية وصعوبة الصيانة إذا لم تُحدَّد حالتها (تفعيل أو إزالة بموافقة).
- **المرحلة المرتبطة:** M01 / M04 / M05 / M06 / M09

### `TD-006` [`P2` — Partially Resolved (`RM-05` + `Aura EchoAdaptivePrefs` Verified) / Echo Unification Open (`RM-15`)] توطين إشعارات `Echo` وتوحيد تنسيقها
- **المواقع:** `playback/EchoNotificationLocalizer.kt`, `playback/NewAudioMonitorWorker.kt`, `playback/EchoNotificationActionReceiver.kt`, `playback/PlaybackService.kt`, `ui/i18n/SonvaStrings.kt`
- **الوصف والوضع الحالي:** تم إغلاق شق التوطين بالكامل في `RM-05` (`SonvaStrings` + `EchoNotificationLocalizer` عبر AR/EN/FR للقنوات والحالات وأزرار التحكم وإشعارات المسارات الجديدة مع التحديث الموضعي للقنوات والتحقق عبر `EchoNotificationLocalizationTest` `5/5` و`PlaybackMediaSessionNotificationTest` `4/4`)، كما أُضيفت آلية `EchoAdaptivePrefs` لربط فتح الإشعار والإغلاق الصريح عبر `ACTION_ECHO_DISMISSED` بذكاء `Aura` (تحت حراسة `auraLearningEnabled`، دون عدّ الإشعارات المتروكة دون فتح، مع استبعادها من النسخ الاحتياطي التلقائي) وتحقيق `AuraUnifiedIntegrationTest` `13/13`. ويبقى شق توحيد طبقة تنسيق الإشعارات ومنع التكرار الأوسع مخصصاً لـ `RM-15`.
- **المرحلة المرتبطة:** M09 (Echo)

### `TD-007` [`P2` — Resolved / Closed (`RM-10`)] تداخل تخزين الحالة بين `MediaPreferences` و`UserPreferencesRepository`
- **المواقع:** `data/preferences/LegacyFlutterPrefsMigrator.kt`, `data/preferences/MediaPreferences.kt`, `data/preferences/UserPreferencesRepository.kt`, `playback/MediaEngineHolder.kt`, `playback/NewAudioMonitorWorker.kt`, `ui/viewmodel/SonvaLibraryViewModel.kt`, `Rm10PreferencesAndQueueConsistencyTest.kt`
- **الوصف والحل المطبّق:**
  1. **ملكية وحيدة واضحة (Single Ownership):**
     - `UserPreferencesRepository` (`sonva_prefs` DataStore — مع `PegelSettingsStore`) هو المالك المرجعي الوحيد للمفضلات (`UserPrefKeys.FAVORITE_IDS`) وجميع تفضيلات التطبيق الدائمة.
     - `MediaPreferences` (`media_prefs` SharedPreferences) مخصّص لحالة جلسة النقل والطابور السريعة فقط (`last_queue`, `last_queue_source`, `last_index`, `last_position_ms`, `repeat_mode`, `shuffle_mode`)، مع إبقاء `favorites_ids` كمصدر ترحيل قديم للقراءة فقط غير تدميري (معلّم بـ `@Deprecated`) وإيقاف كل الكتابات المزدوجة إليه.
      - بقاء `sonva_audio_baseline_v1` معزولاً لخط أساس `NewAudioNotificationHelper` (وحماية `syncAndNotifyIfNeeded` بـ `baselineMutex` على `Dispatchers.IO` بوصفها **تحسين تزامن مجاور لا يُعدّ إغلاقاً لـ `RM-15`**) وبقاء `sonva_notif_lang_cache_v1` ضمن نطاق `Echo` السريع (`RM-15` ما زال مفتوحاً).
  2. **ترحيل آمن وإلغاء قيامة المجموعة الفارغة:** إضافة `LEGACY_MEDIA_FAVS_MIGRATED` و`MediaPreferences.loadFavoritesIfPresent` ودمج `applyInPlaceMigrations` في `ensureMigrated()` و`resolveAndMarkStartupState()` وعمليات المفضلات؛ فحذف جميع المفضلات يحفظ `emptySet()` دائماً دون استعادتها من `media_prefs` القديمة.
  3. **تحديثات ذرية وتزامن آمن:** إضافة `setFavorite`/`toggleFavorite` و`removeTrackFromPlaylist` داخل `dataStore.edit`، وحماية كتابة صور الخلفية/الأفاتار بـ `backgroundWriteMutex`/`avatarWriteMutex`، وتوحيد `MediaPreferences.savePlaybackProgress` و`loadPlaybackSessionReady` وتأمين كل دوال `MediaPreferences` تحت `queueMigrationLock` مع تقييم `shouldCommit` في `saveQueueSessionCommitted` داخل `queueMigrationLock` مباشرة قبل `.commit()`، ومراقبة `favoriteIdsFlow` في `MediaEngineHolder` مع تسلسل التبديلات عبر `favoritePersistMutex` واستخدام `AtomicLong` لـ `sessionGeneration`/`repeatMutationSeq`/`shuffleMutationSeq` لمنع `restoreLastSession` المتأخر (حتى بعد اجتيازه فحص الجيل الأولي) من كتابة طابور قديم فوق `loadQueue` أو `playAllFromLibrary` أو مساسه بـ `setRepeatMode`/`setShuffleMode` الأحدث.
- **التحقق:** نجح `compile_applet`، ونجحت الحزم الـ 12 المركّزة (`76/76` اختباراً — منها `Rm10PreferencesAndQueueConsistencyTest` `8/8` مع `--rerun`)؛ وتبقى اختبارات الجهاز الفعلي `UNVERIFIED`.
- **المرحلة المرتبطة:** M01 / M12

### `TD-008` [`P2` — Resolved / Closed (`RM-09` + Final Review & Gap Closure)] تعارض مسارات التوجيه والمشغّل الكامل ومقاطعات الانتقال
- **المواقع:** `MainActivity.kt`, `ui/navigation/PlayerTransitionCoordinator.kt`, `ui/components/MiniPlayerMorph.kt`, `ui/screens/VideoPlayerScreen.kt`, `ui/SonvaApp.kt`, `ui/viewmodel/SonvaPlayerViewModel.kt`, `ui/viewmodel/SonvaLibraryViewModel.kt`, `ui/viewmodel/VideoLibraryController.kt`, `playback/VideoPlaybackEngine.kt`, `playback/VideoPlaybackService.kt`, `playback/MediaEngineHolder.kt`, `PlayerTransitionAndInterruptionTest.kt`
- **الوصف والحل المطبّق:**
  1. توحيد مرجعية الاتجاه عبر `resolveAppRequestedOrientationOrNull(...)` و`resolveAppRequestedOrientation(...)` مع إبقاء `SCREEN_ORIENTATION_PORTRAIT` في `MainActivity` عند التشغيل البارد (`savedInstanceState == null`)، وإضافة `playbackBehaviorLoaded` (قيمة مبدئية `null`) في `SonvaLibraryViewModel` والتقاط `entrySnapshot`/`autoRotateSetting` ثابتين في `SonvaApp` لمنع فرض الاتجاه العمودي مؤقتاً أثناء تحميل DataStore عند استعادة `VideoPlayerRoute`، ومزامنة `localLandscape` في `VideoPlayerScreen` وإلغاء كتابة `onDispose` المتنافسة (`manageOrientationLocally = false`).
  2. إزالة وميض فتح الفيديو عبر `EnterTransition.None` لمسار `VideoPlayerRoute`، وتفادي التشغيل المكرر في `VideoPlaybackEngine.openAndPlay` لنفس الفيديو النشط، وتصحيح `resolveVideoForPlayerRoute` لإعادة `null` صراحةً عند عدم تطابق أي مرشّح مع `routeVideoId` (مع أولوية `libraryVideo` ثم `stateVideo` ثم `engineVideo`)، ومنع الدفع المكرر في `NavController` عبر `evaluateVideoRouteNavigation` و`navigateSingleTopRoute`.
  3. الحفاظ على `MusicPlayerRoute` و`SonvaMorphPlayerOverlay` معاً مع منع تداخلهما (`supportsMiniPlayerMorph` يستبعد `MusicPlayerRoute`، و`MiniPlayerMorphState.snapCollapsed()` يصفر التقدم وحالة النشاط فورياً في الإطار نفسه، وتتبع `pendingDragProgress` + حماية `onDragDelta`/`onDragEnd`/`onDragCancel` ضد إعادة التفعيل بعد `snapCollapsed()`, وانهيار التراكب تلقائياً عند `currentTrack == null`).
  4. إصلاح مقاطعات الصوت/الفيديو وأمان الخزنة وجلسات الخلفية السريعة: إلغاء `pendingPlaybackPrepareJob` وإيقاف الحالة المخزنة مؤقتاً في `pauseIfPlaying()` مع صون `pendingDeferredPositionRestore`، وقصر إيقاف الفيديو داخل `MediaEngineHolder.loadQueue` على `autoPlay == true`، وحفظ `PauseOrigin.USER` في `togglePlayPause()`، وإيقاف جلسة `Hidden Vault` النشطة فورياً وبلا شرط في `LifecycleEventEffect(Lifecycle.Event.ON_STOP)` بغض النظر عن توقيت تحديث `vaultLockState.isUnlocked` دون التأثير على الفيديوهات العادية، وإحكام `VideoPlaybackEngine`/`VideoPlaybackService` بـ `sessionLock`، والتحقق بالهوية في `detachSession(session)`، وتنظيف الجلسات القديمة في `onStartCommand()`، ومعرّفات جلسات Media3 تسلسلية فريدة (`sonva_video_session_<seq>`)، وحراسة `removeSession` في `onDestroy()`.
- **التحقق:** نجح `compile_applet`، ونجحت الحزم الثماني المركّزة (`49/49` اختباراً — منها `PlayerTransitionAndInterruptionTest` `20/20` مع `--rerun`)؛ وتبقى اختبارات الجهاز الفعلي/العتاد `UNVERIFIED`.
- **المرحلة المرتبطة:** M01 / M02 / M03

### `TD-009` [`P2` — Partially Resolved (`RM-11` Performance Closed / Structural Domain Modularization Open)] أداء فهرسة مكتبة الوسائط وتضخم بعض الملفات المحورية
- **المواقع:** `MediaStoreRepository.kt`, `SonvaLibraryViewModel.kt`, `LibraryOrderCoordinator.kt`, `VideoOrderCoordinator.kt`, `VideoLibraryController.kt`, `SonvaMediaBitmapLoader.kt`, `MediaEngineHolder.kt` *(مُعالَج في جانب الأداء)*؛ و`SonvaAudioComponents.kt` (1712 سطراً) + فصل طبقة Domain الكامل *(ما زال مفتوحاً)*
- **الوصف والحل المطبّق (`RM-11`):**
  1. **مُغلق في `RM-11` (أداء المكتبة >1,500 مقطع + التصحيحات المستهدفة للتزامن وI/O):** إزالة فحص الملفات per-row من المسح، عزل `observeAudioMediaChanges`، منع تداخل المسح (`audioScanSeq`/`videoSyncSeq` مع إعادة التحقق داخل `stateMutex` قبل الالتزام)، التدفق المباشر لـ `JsonReader`/`JsonWriter`، نقل الفرز والبحث والقوائم الذكية إلى `Dispatchers.Default` مع مسار سريع `O(N)` للترتيب اليدوي المرتب، نقل فحوصات ملفات مصغرات الفيديو في Compose إلى `Dispatchers.IO` عبر `rememberVideoThumbnailData`، توحيد وتأمين استخراج المصغرات و`SonvaMediaBitmapLoader` (انضمام وإلغاء ذري للانتظار ومقاطعة العامل ومنع نشر النتائج الملغاة دون تدوير مشترك)، وتوقيع ملف الغلاف في `AlbumArtImage` داخل `Coil` (`62/62` في حزمة `RM-11` الأصلية + `25/25` عبر 5 حزم مركّزة للتصحيحات منها `Rm11TargetedCorrectionsTest` `5/5` ونجاح `compile_applet`؛ مع بقاء القياس على جهاز فعلي `UNVERIFIED`).
  2. **ما زال مفتوحاً:** فصل طبقة Domain المستقلة وتقسيم الملفات المتضخمة (`MediaEngineHolder.kt`, `SonvaAudioComponents.kt`, وتقليص بقية مسؤوليات `SonvaLibraryViewModel.kt`).
- **المرحلة المرتبطة:** M01 / M02 / M03

---

## أولوية منخفضة (`P3`)

### `TD-010` [`P3` — Resolved / Closed (`RM-06`)] ظل `MiniPlayer` المسطّح مقارنة بتوجيه التصميم البارز
- **الموقع:** `ui/components/MiniPlayer.kt`
- **الوصف والحل المطبّق:** رفع `shadowElevation` في `Surface` الخاصة بـ `MiniPlayer` إلى `8.dp * morphAlpha` ليتطابق مع ارتفاع البطاقات البارزة في SONVA ويتلاشى بسلاسة أثناء التحول إلى المشغل الكامل (`MiniPlayerMorphRobolectricTest` `3/3` و`SonvaUiRobolectricTest` `8/8`).
- **المرحلة المرتبطة:** M05 / التلميع البصري

### `TD-011` [`P3` — Open] بقايا إعدادات القالب في `build.gradle.kts` و`metadata.json`
- **المواقع:** `app/build.gradle.kts`, `metadata.json`
- **الوصف:** `applicationId` لا يزال `"com.example.native_media_app"`، وإضافة `com.google.gms.google-services` مفعّلة مع تحذير، و`metadata.json` يذكر `MAJOR_CAPABILITY_SERVER_SIDE_GEMINI_API` دون أي ميزة سحابية أو AI في التطبيق.
- **المرحلة المرتبطة:** M01 / M13

### `TD-012` [`P3` — Resolved / Closed (`RM-07`)] وضوح تسمية رابط الترجمة الخارجي وحفظ تفضيلات `Verse` الدائم
- **الموقع:** `MediaModels.kt`, `LegacyFlutterPrefsMigrator.kt`, `UserPreferencesRepository.kt`, `SonvaPlayerViewModel.kt`, `SonvaApp.kt`, `MusicPlayerScreen.kt`, `SonvaStrings.kt`, `LyricsScreens.kt`, `VersePreferencesPersistenceTest.kt`
- **الوصف والحل المطبّق:**
  1. حفظ `syncOffsetMs` و`fontScaleLevel` لكل مقطع عبر مفتاح `VERSE_TRACK_PREFERENCES_JSON` في DataStore باستخدام معرّف مستقر (`AudioTrack.id` ثم احتياطات آمنة، سقف 500 مقطع، وإزالة الافتراضيات وتفادي الكتابات الزائدة) مع تزامن متفائل في `SonvaPlayerViewModel` وتطبيق الإزاحة في معاينة كلمات `MusicPlayerScreen`.
  2. توضيح تسميات البحث في Google وGenius والترجمة عبر Google كروابط خارجية صريحة في العربية والإنجليزية والفرنسية (`SonvaStrings.kt` و`LyricsScreens.kt` مع أيقونة `OpenInNew` وخيار في قائمة الثلاث نقاط) مع الحفاظ على الوجهات الخارجية وتصميم الشاشة نفسه.
- **التحقق:** نجح `compile_applet`، ونجحت الحزم الخمس المركّزة (`33/33` اختباراً — منها `VersePreferencesPersistenceTest` `5/5`)؛ وتبقى اختبارات الجهاز الفعلي `UNVERIFIED`.
- **المرحلة المرتبطة:** M07 (Lyrics / Verse)
