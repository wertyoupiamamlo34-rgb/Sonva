# SONVA — خارطة التطوير القادمة وخطة التنفيذ الهندسية (Next Development Roadmap)

**المرجع الحاكم:** `SONVA_DEVELOPMENT_MASTER_PLAN.md` (الأقسام 2، 6–13)  
**السجلات المرافقة:** `SONVA_DECISIONS.md` · `SONVA_TECHNICAL_DEBT.md` · `SONVA_TEST_REPORT.md` · `SONVA_CHANGELOG.md`  
**تاريخ التحديث:** 2026-12-12  
**الحالة:** المرحلة 1 مكتملة (`RM-01`..`RM-04` + `RM-06`) + دورة الأنظمة الذكية مكتملة مع **توسيع الدمج السلوكي الشامل لـ `Aura` عبر التطبيق (`Home`, `Music`, `Video`, `Resonance`, `Canvas`, `Echo`, `Verse` باستثناء `Hidden Vault`) وتصحيحاته المستهدفة (احترام مفتاح التعلّم واستبعاد بيانات السلوك من النسخ الاحتياطي التلقائي، مُتحقق منه في `23/23` عبر 3 حزم مركّزة بعد `43/43` في جولة التكامل)** + `RM-05` + `RM-07` + `RM-09` + `RM-10` + `RM-11` (`JVM/Robolectric`) — والمهام المتبقية هي `RM-08` (`DEC-008`)، `RM-12*`، `RM-15` (التوحيد الأوسع لـ `Echo`)، `RM-13` (`Backup v2`)، واختبارات العتاد الفعلي (`M13`).

---

## 1. تقييم الوضع الحالي (خلاصة هندسية محدّثة)

استناداً إلى المراجعة المباشرة لأحدث ملفات المصدر والتكوينات في المستودع والوثائق المرجعية الخمس:

- **نضج النواة الحالية:** وصلت أنظمة التشغيل والمكتبة (`Music Core`, `Video Core`, `Resonance/Pegel`, `Canvas`, `Verse`, `Hidden Vault`) إلى مستوى متقدم وتعمل عبر مسارات حقيقية واضحة (`MediaEngineHolder`, `VideoPlaybackEngine`, `PegelAudioCoordinator`, `SonvaReverbAudioProcessor`, `SonvaMasterVolumeAudioProcessor`, `LyricsRepository`, `HiddenVaultCrypto`).
- **ما هو مثبّت ومتفق مع القرارات المعتمدة (`DEC-001`..`DEC-007`):**
  - واجهة Audio Studio بهيئتها الحالية (10 أعمدة 3D، 4 مقابض دوارة + شريط `Balance` أفقي، بطاقة `Reverb` بالـ 6 غرف + `NONE`، ومظهر Dark Neumorphism/Aluminum) معتمدة بالكامل ولا يُعاد تصميمها.
  - محرك `Pegel` ومعالجات PCM الحالية محفوظة كما هي.
- **نقاط الضعف والعوائق الفعلية المؤثرة على المنتج الآن:**
  1. **عائق التحقق (`TD-004` — تم إغلاقه في `RM-01`):** أصبحت جميع الاختبارات الـ 36 (`205` اختبارات) في `:app:testDebugUnitTest` تعمل وتنجح باستقرار خلال `43s`–`49s`.
  2. **فجوات استمرارية البيانات (`TD-001` — تم إغلاقه في `RM-02`، و`TD-002` ما زال مفتوحاً):** أصبحت مواضع تشغيل الفيديو العادية تُحفظ دائماً في `DataStore` (`VIDEO_PLAYBACK_POSITIONS_JSON`) مع احترام `rememberPlaybackPosition` واستعادة غير حاجبة بعد إعادة تشغيل العملية، مع **استثناء مواضع `Hidden Vault` من التخزين الدائم والنسخ الاحتياطي** وبقاء معالجة تغيّر هوية الملفات بعد النقل أو إعادة التسمية خارج نطاق `RM-02`. ما زالت تجزئة النسخ الاحتياطي (`TD-002`) قائمة حتى `RM-13`.
  3. **خلل تفعيل الصدى وازدواجية الحالة (`TD-003` — مُغلق بالكامل في `RM-03` + `RM-04`):** تم إصلاح التفعيل التلقائي لمحرك الصوت عند اختيار أي غرفة Reverb في `SonvaAudioScreen` (`RM-03`)، كما تم فصل مصدر `visualizerStyle` إلى مفتاح `CANVAS_VISUALIZER_STYLE` في `UserPreferencesRepository` مع ترحيل `EQ_VISUALIZER_STYLE` غير التدميري وربط `SonvaAudioScreen` بـ `playerVm.visualizerStyle` (`RM-04`).
  4. **ثغرات التوطين وتكامل الواجهة (`TD-006` جزء التوطين مُغلق في `RM-05`, `TD-010` مُغلق في `RM-06`, `DEC-008`):** تم توطين قنوات ونصوص وأزرار إشعارات `PlaybackService` و`NewAudioNotificationHelper` بالكامل عبر `SonvaStrings` (AR/EN/FR) في `RM-05` مع تحديث القنوات في موضعها دون حذف تفضيلات المستخدم؛ وما زال توحيد تنسيق `Echo` (`RM-15`) ورابط `Application Settings` في Drawer الاستوديو (`DEC-008`) قائمين.
  5. **الأنظمة الذكية والبنية المتقدمة، حفظ `Verse`، استقرار الانتقال، اتساق التخزين، وأداء المكتبة (`RM-07` + `RM-09` + `RM-10` + `RM-11`):** تم بناء طبقة الأحداث `SonvaEventBus` (`RM-14`)، وتطوير تخصيصات ودورة حياة `Canvas` مع `CanvasTuningSheet` (`RM-16`)، وبناء `SONVA Aura` (`RM-17` + `RM-18`)، وحفظ تفضيلات `Verse` الدائم (`RM-07`)، وتنسيق انتقال المشغّل (`RM-09`)، وحسم ملكية التخزين (`RM-10`)، وإنجاز تحسينات `RM-11` لأداء `MediaStore` والفرز وتدفقات الحالة والمصغرات على مكتبات تفوق `1,500` مقطعاً مع حفظ الترتيب اليدوي (`TD-009` مغلق جزئياً في جانب الأداء وتبقّى تقسيم الملفات المتضخمة/فصل Domain). وما زال `RM-08` (`DEC-008`) و`RM-12*` و`RM-15` و`Backup v2` (`RM-13`) قائمة للاستكمال، مع بقاء اختبارات الجهاز الفعلي `UNVERIFIED`.

---

## 2. تصنيف المهام والمشكلات والتحسينات

يُميَّز كل بند وفق نوع التدخل المطلوب:
- **`[إصلاح خلل]`:** معالجة سلوك خاطئ في ميزة قائمة.
- **`[استكمال وظيفة ناقصة]`:** إتمام جزء مفقود من ميزة مصممة أو مُفعّلة الإعداد.
- **`[تحسين وظيفة موجودة]`:** رفع جودة الأداء أو التماسك أو تجربة الاستخدام دون تغيير الهوية المعتمدة.
- **`[إضافة وظيفة جديدة]`:** قدرة جديدة ضمن نظام قائم.
- **`[إنشاء نظام جديد]`:** بناء نظام غير موجود برمجياً بعد.

### أ. الإصلاحات واستكمال الثغرات العاجلة
| المعرّف | النوع | المهمة والملفات المتأثرة | الأولوية | الأثر على المستخدم | مخاطرة التنفيذ |
|---|---|---|---|---|---|
| **RM-01** | `[إصلاح خلل — DONE / VERIFIED]` | **تشخيص وإصلاح بطء/تعليق `:app:testDebugUnitTest`** في `app/build.gradle.kts` و`SplashScreenRobolectricTest.kt` و`OrientationLockRobolectricTest.kt` و`StartupActivityRecreationRobolectricTest.kt` و`StartupFlowRobolectricTest.kt` (نجاح `36/36` حزمة / `205` اختبارات عبر 4 تشغيلات متتالية في `43s`–`49s`) | **P1** | غير مباشر (ضمان سلامة التطوير ومنع التراجعات) | مُنجز |
| **RM-02** | `[استكمال وظيفة ناقصة — DONE / VERIFIED]` | **حفظ دائم لمواضع الفيديو (`Video Resume`)**: ترحيل `VideoPlaybackEngine.lastPositionsMs` إلى تخزين دائم متسلسل في `UserPreferencesRepository` (`VIDEO_PLAYBACK_POSITIONS_JSON` بحد `250` سجلاً) مع استعادة غير حاجبة عند التشغيل البارد، وحفظ عند التوقف/الإغلاق/`Seek`/تبديل القائمة، مع **استثناء مواضع `Hidden Vault` من DataStore والنسخ الاحتياطي** وبقاء تغيّر هوية الملف بعد النقل/إعادة التسمية خارج النطاق (`LegacyFlutterPrefsMigrator.kt`, `MediaModels.kt`, `UserPreferencesRepository.kt`, `VideoPlaybackEngine.kt`, `VideoPlaybackService.kt`, `SonvaApp.kt`, `VideoPositionPersistenceRobolectricTest.kt` — نجاح `37/37` حزمة / `213` اختباراً — يغلق `TD-001`) | **P1** | مرتفع (استئناف الأفلام بعد إغلاق التطبيق) | مُنجز |
| **RM-03** | `[إصلاح خلل — DONE / VERIFIED]` | **تفعيل محرك الصوت عند اختيار غرفة Reverb**: استدعاء `ensurePegelEnabled()` في `SonvaAudioScreen.kt` (`onSelectReverb`) فقط عند `room != ReverbRoom.NONE` وتبسيط `onMutateSound` إلى `soundVm::mutate` ليعمل `reverbProcessor` فور اختيار أي غرفة مع بقاء الإيقاف صامتاً إذا كان المحرك مطفأً (`SonvaAudioScreen.kt`, `SonvaAudioIntegrationTest.kt` — نجاح `SonvaAudioIntegrationTest` `7/7` و`SonvaReverbAudioProcessorTest` `3/3` — يغلق الجزء 1 من `TD-003`) | **P1** | مرتفع (منع الصمت الوهمي للـ Reverb) | مُنجز |
| **RM-04** | `[إصلاح خلل — DONE / VERIFIED]` | **توحيد مصدر `visualizerStyle` بعيداً عن `eq_*` القديمة**: إضافة `CANVAS_VISUALIZER_STYLE` (`canvas_visualizer_style_v1`) و`visualizerStyleFlow` في `UserPreferencesRepository` مع ترحيل `EQ_VISUALIZER_STYLE` داخل `ensureMigrated()` وقراءة احتياطية متوافقة، وإضافة `SonvaPlayerViewModel.visualizerStyle` وربط `SonvaAudioScreen` به مباشرة (`LegacyFlutterPrefsMigrator.kt`, `UserPreferencesRepository.kt`, `SonvaPlayerViewModel.kt`, `SonvaAudioScreen.kt`, `Phase1PreferencesPersistenceTest.kt`, `SonvaAudioIntegrationTest.kt` — يغلق `TD-003`) | **P1** | متوسط (منع تضارب الإعدادات الصوتية) | مُنجز |
| **RM-05** | `[إصلاح خلل — DONE / VERIFIED]` | **تعريب وتوطين إشعارات الصوت و`Echo` بالكامل (AR/EN/FR)**: توحيد التوطين عبر `SonvaStrings` و`EchoNotificationLocalizer` لقنوات الصوت وتنبيهات `NewAudioNotificationHelper`، وعناوين وحالات التشغيل وأزرار التحكم (`Play`/`Pause`/`Next`/`Previous`/`Favorite`/`Repeat`) والبدائل المجهولة في `PlaybackService` و`NewAudioMonitorWorker.kt` مع تحديث القنوات الموجودة موضعياً دون حذفها أو إعادة ضبط تفضيلات المستخدم (`SonvaStrings.kt`, `EchoNotificationLocalizer.kt`, `NewAudioMonitorWorker.kt`, `PlaybackService.kt`, `UserPreferencesRepository.kt`, `MediaEngineHolder.kt`, `EchoNotificationLocalizationTest.kt` — نجاح `EchoNotificationLocalizationTest` `5/5` و`PlaybackMediaSessionNotificationTest` `4/4` و`compile_applet` — يغلق جزء التوطين في `TD-006`) | **P2** | مرتفع للمستخدم العربي والفرنسي | مُنجز |
| **RM-06** | `[تحسين وظيفة موجودة — DONE / VERIFIED]` | **ظل `MiniPlayer` الخارجي**: رفع `shadowElevation` في `MiniPlayer.kt` إلى `8.dp * morphAlpha` ليتطابق مع مبدأ البطاقات البارزة ويتلاشى بسلاسة أثناء التحول (`MiniPlayer.kt` — نجاح `MiniPlayerMorphRobolectricTest` `3/3` و`SonvaUiRobolectricTest` `8/8` — يغلق `TD-010`) | **P3** | منخفض–متوسط (تماسك بصري) | مُنجز |
| **RM-07** | `[تحسين وظيفة موجودة — DONE / VERIFIED]` | **حفظ دائم لتفضيلات `Verse` لكل مقطع وتوضيح الروابط الخارجية**: حفظ `syncOffsetMs` و`fontScaleLevel` لكل مقطع عبر مفتاح `VERSE_TRACK_PREFERENCES_JSON` في `UserPreferencesRepository` (DataStore) باستخدام معرّف مقطع مستقر (`AudioTrack.id` ثم احتياطات آمنة، وسقف 500 مقطع، وإزالة الافتراضيات وتفادي الكتابة المكررة)، مع حالة متفائلة متزامنة في `SonvaPlayerViewModel`، وتطبيق `syncOffsetMs` في معاينة كلمات `MusicPlayerScreen`، وتوضيح تسميات البحث والترجمة الخارجية في `LyricsScreens.kt` و`SonvaStrings.kt` (AR/EN/FR) مع الحفاظ على الوجهات الخارجية نفسها (`MediaModels.kt`, `LegacyFlutterPrefsMigrator.kt`, `UserPreferencesRepository.kt`, `SonvaPlayerViewModel.kt`, `SonvaApp.kt`, `MusicPlayerScreen.kt`, `SonvaStrings.kt`, `LyricsScreens.kt`, `VersePreferencesPersistenceTest.kt` — نجاح `33/33` عبر 5 حزم مركّزة منها `VersePreferencesPersistenceTest` `5/5` و`compile_applet` — يغلق `TD-012`) | **P2** | متوسط–مرتفع (استرجاع مزامنة وحجم كلمات كل مقطع دائماً) | مُنجز |

### ب. التحسينات الوظيفية وتوحيد المكونات القائمة
| المعرّف | النوع | المهمة والملفات المتأثرة | الأولوية | الأثر على المستخدم | مخاطرة التنفيذ |
|---|---|---|---|---|---|
| **RM-08** | `[استكمال وظيفة ناقصة]` | **إضافة `Application Settings` إلى القائمة الجانبية لـ `SonvaAudioScreen`** (`SonvaDrawerItem` في `SonvaAudioComponents.kt` و`SonvaAudioScreen.kt`) لفتح `SettingsRoute` مباشرة *(يتطلب اعتماد `DEC-008`)* | **P2** | متوسط (تسهيل الوصول للإعدادات من الاستوديو) | منخفضة |
| **RM-09** | `[تحسين وظيفة موجودة — DONE / VERIFIED]` | **تحسينات انتقال المشغّل والتنسيق والمقاطعات (مع المراجعة النهائية وإغلاق الفجوات الثلاث)**: توحيد مرجعية الاتجاه (`resolveAppRequestedOrientationOrNull` + `playbackBehaviorLoaded` بمبدئية `null` + `entrySnapshot` ثابت لمنع الاتجاه العمودي المؤقت أثناء الاستعادة) مع قفل البداية البارد في `MainActivity` ومزامنة `VideoPlayerScreen`؛ تثبيت `VideoPlayerRoute` بدون وميض (`EnterTransition.None`) ومنع الدفع المكرر وإعادة `null` صارمة في `resolveVideoForPlayerRoute`؛ تزامن `MiniPlayerMorphState`؛ صون `pendingDeferredPositionRestore` وإيقاف `Hidden Vault` فورياً وبلا شرط على `ON_STOP` بغض النظر عن توقيت تحديث حالة القفل مع بقاء الفيديو العادي بالخلفية؛ وإحكام `VideoPlaybackEngine`/`VideoPlaybackService` بـ `sessionLock` وفحص الهوية في `detachSession` ومعرّفات جلسات فريدة ضد الانتقالات السريعة (`PlayerTransitionCoordinator.kt`, `MainActivity.kt`, `MiniPlayerMorph.kt`, `VideoPlaybackEngine.kt`, `VideoPlaybackService.kt`, `MediaEngineHolder.kt`, `SonvaPlayerViewModel.kt`, `SonvaLibraryViewModel.kt`, `VideoLibraryController.kt`, `VideoPlayerScreen.kt`, `SonvaApp.kt`, `PlayerTransitionAndInterruptionTest.kt` — نجاح `49/49` عبر 8 حزم منها `PlayerTransitionAndInterruptionTest` `20/20` و`compile_applet` — يغلق `TD-008`) | **P2** | متوسط (سلاسة الانتقال وتجنب الوميض) | مُنجز |
| **RM-10** | `[تحسين وظيفة موجودة — DONE / VERIFIED]` | **تقليص تداخل تخزين `MediaPreferences` و`UserPreferencesRepository` واتساق التفضيلات والطابور**: جعل `UserPreferencesRepository` (DataStore) المالك الوحيد للمفضلات (`setFavorite`/`toggleFavorite`) والتفضيلات الدائمة مع ترحيل غير تدميري لمرة واحدة (`LEGACY_MEDIA_FAVS_MIGRATED`) ومنع عودة المفضلات المحذوفة؛ وقصر `MediaPreferences` على حالة جلسة النقل والطابور السريعة مع أقفال متزامنة لقطة جلسة ذرية (`loadPlaybackSessionReady`, `savePlaybackProgress`, والتحقق من `shouldCommit` داخل `queueMigrationLock` في `saveQueueSessionCommitted`)؛ وحراسة تزامن `MediaEngineHolder` (مراقبة `favoriteIdsFlow`، تسلسل التبديلات عبر `favoritePersistMutex`، وتتبع `sessionGeneration`/`repeatMutationSeq`/`shuffleMutationSeq` عبر `AtomicLong` لمنع `restoreLastSession` المتأخر من الكتابة فوق `loadQueue` أو `playAllFromLibrary` أو طمس `setRepeatMode`/`setShuffleMode`)، وجعل `removeTrackFromPlaylist` وحفظ الخلفية/الأفاتار و`NewAudioNotificationHelper.baselineMutex` (تصحيح تزامن مجاور لا يغلق `RM-15`) آمنة ضد التزامن (`LegacyFlutterPrefsMigrator.kt`, `MediaPreferences.kt`, `UserPreferencesRepository.kt`, `MediaEngineHolder.kt`, `NewAudioMonitorWorker.kt`, `SonvaLibraryViewModel.kt`, `Rm10PreferencesAndQueueConsistencyTest.kt` — نجاح `76/76` عبر 12 حزمة مركّزة منها `Rm10PreferencesAndQueueConsistencyTest` `8/8` و`compile_applet` — يغلق `TD-007`) | **P2** | غير مباشر (سلامة واتساق البيانات) | مُنجز |
| **RM-11** | `[تحسين وظيفة موجودة — DONE / VERIFIED (JVM/Robolectric)]` | **تحسين كفاءة قراءة وفهرسة وفرز ومصغرات المكتبة الكبيرة (`>1,500` مقطع) + التصحيحات المستهدفة للتزامن وI/O**: فهرسة `album_art` لمرة واحدة + تدفق `JsonReader`/`JsonWriter` + عزل `observeAudioMediaChanges`؛ تسلسل المسح (`audioScanSeq`/`videoSyncSeq` مع إعادة التحقق داخل `stateMutex` قبل الالتزام) ونقل الفرز/القوائم الذكية إلى `Dispatchers.Default`؛ إزالة فحوصات ملفات مصغرات الفيديو المتزامنة من Compose؛ توحيد وتأمين `SonvaMediaBitmapLoader` ضد سباقات الإلغاء ومنع نشر النتائج الملغاة؛ وتوقيع حجم/تعديل الغلاف في `AlbumArtImage` لـ `Coil` (`MediaStoreRepository.kt`, `LibraryOrderCoordinator.kt`, `VideoOrderCoordinator.kt`, `SonvaLibraryViewModel.kt`, `VideoLibraryController.kt`, `MediaEngineHolder.kt`, `SonvaMediaBitmapLoader.kt`, `SonvaApp.kt`, `GlassComponents.kt`, `VideosScreenComponents.kt`, `VideoPlayerSheets.kt`, `Rm11LibraryPerformanceAndIndexingTest.kt`, `Rm11TargetedCorrectionsTest.kt` — نجاح `62/62` للتحسينات الأصلية + `25/25` عبر 5 حزم مركّزة للتصحيحات و`compile_applet`؛ يغلق جانب الأداء من `TD-009` بينما يبقى الفحص على جهاز فعلي `UNVERIFIED`) | **P2** | مرتفع لأصحاب المكتبات الكبيرة (>1500 مقطع) | مُنجز (JVM) |
| **RM-12** | `[تحسين وظيفة موجودة]` | **مراجعة وتأكيد مصير الإرث غير المربوط (`TD-005`, `TD-011`)**: عرض تقرير أثر تفصيلي على المكونات المعزولة (`SonvaDspAudioProcessor`، منطق طلب `RECORD_AUDIO`، `MediaActionReceiver`، البطاقات اليتيمة `PegelSuggestionBanner`/`PegelEqCard`، `applicationId`، `google-services`) **لطلب موافقة صريحة قبل أي حذف أو تفعيل** | **P2–P3** | غير مباشر (نظافة وصيانة المشروع) | منخفضة (قبل الموافقة: قراءة/قرار فقط) |

### ج. التكامل الموحد، النسخ الاحتياطي، وبنية الأحداث (`M12` التأسيسي)
| المعرّف | النوع | المهمة والملفات المتأثرة | الأولوية | الأثر على المستخدم | مخاطرة التنفيذ |
|---|---|---|---|---|---|
| **RM-13** | `[استكمال وظيفة ناقصة]` | **نظام النسخ الاحتياطي الموحّد (`SonvaBackupBundle` v2)**: توسيع التصدير والاستيراد في `UserPreferencesRepository` وربطه بـ `PegelBackup` عبر منسّق واحد يشمل: إعدادات التطبيق، المظهر، المفضلات، القوائم، الكلمات وإزاحاتها، الترتيب اليدوي للأغاني والفيديوهات، إحصائيات التشغيل، وبروفايلات وإعدادات `Pegel` — مع **استثناء صريح ومكتوب** لمحتوى الخزنة المخفية والملفات الثنائية، ومعاينة ملخصة قبل الاستعادة (`TD-002`) | **P1** | مرتفع جداً (حماية جهد المستخدم بالكامل) | متوسطة |
| **RM-14** | `[إضافة وظيفة جديدة — DONE / VERIFIED]` | **بنية الأحداث المركزية الخفيفة (`SonvaEventBus`)**: ناقل `MutableSharedFlow(replay = 0, extraBufferCapacity = 64)` لأحداث المجال العابرة (`TrackPlaybackStarted/Completed`, `TrackSkipped`, `FavoriteToggled`, `AudioProfileApplied`, `OutputDeviceChanged`, `VideoSessionRecorded` خارج الخزنة, `ScreenVisited` مع حجب الخزنة, `MediaLibrarySynced`) دون استبدال `StateFlow` (`SonvaEventBus.kt`, `MediaEngineHolder.kt`, `VideoPlaybackEngine.kt`, `SonvaLibraryViewModel.kt`, `SonvaApp.kt`) | **P2** | غير مباشر (تمكين `Aura` و`Echo` دون تشابك Singletons) | مُنجز |

### د. الأنظمة الجديدة والتحسينات المتقدمة (`Canvas` · `Echo` · `Aura`)
| المعرّف | النوع | المهمة والملفات المتأثرة | الأولوية | الأثر على المستخدم | مخاطرة التنفيذ |
|---|---|---|---|---|---|
| **RM-15** | `[تحسين وظيفة موجودة]` | **تعميق قدرات `Echo` (`M09`)**: طبقة تنسيق إشعارات موحدة تحترم أولوية القنوات، منع التكرار بين `MediaSession` وتنبيهات المكتبة، وضبط إعدادات نوع التنبيهات | **P2** | متوسط (إشعارات متسقة وموثوقة) | منخفضة |
| **RM-16** | `[تحسين وظيفة موجودة — DONE / VERIFIED]` | **تحسين `Canvas` (`M06`)**: تخصيصات دائمة (`CanvasSettings`: السلاسة `SNAPPY/BALANCED/SILKY`, استجابة التردد `NEUTRAL/BASS_FOCUS/VOCAL_CLEAR/AIRY_TREBLE`, الحساسية `0.5..1.8`, معدل التحديث `60Hz/30Hz Eco`)، قياس الأداء الحي (`CanvasPerformanceSnapshot`), تعليق حلقة الرسم عبر `snapshotFlow` عند السكون/الخلفية/تبديل التبويبات دون استهلاك Choreographer، وبطاقة `SonvaCanvasTuningSheet` المعدنية (`MediaModels.kt`, `AndroidVisualizerEngine.kt`, `UserPreferencesRepository.kt`, `SonvaPlayerViewModel.kt`, `SonvaAudioComponents.kt`, `ProAudioVisualizer.kt`, `SonvaMetallicSheets.kt`, `SonvaAudioScreen.kt`, `CanvasVisualizerEnhancementsTest.kt` `5/5`) | **P3** | متوسط (تجربة بصرية أكثر كفاءة واستقراراً) | مُنجز |
| **RM-17** | `[إنشاء نظام جديد — DONE / VERIFIED]` | **بناء أساس `SONVA Aura` (`M10` — Passive Learning المحلي 100%)**: قاعدة بيانات `AuraDatabase` (`Room`: `AuraEventEntity`, `AuraSessionEntity` بسقف 500/150)، تتبع الجلسات (نافذة 15 دقيقة)، التحليل الزمني `AuraTimeAnalyzer` (`MORNING/AFTERNOON/EVENING/NIGHT` + أيام العمل مقابل نهاية الأسبوع + أفضل الفنانين والمقاطع)، مستودع `AuraRepository`، استبعاد صريح ومطلق للخزنة المخفية، وشاشة `AuraProfileScreen` مع أزرار Pause Learning وReset All Aura Data (AR/EN/FR) (`AuraModels.kt`, `AuraDatabase.kt`, `AuraTimeAnalyzer.kt`, `AuraRepository.kt`, `AuraProfileScreen.kt`, `SonvaAuraViewModel.kt`, `AuraFoundationAndIntelligenceTest.kt` `5/5`) | **P2** | متوسط–مرتفع (شفافية وخصوصية كاملة 100% محلياً) | مُنجز |
| **RM-18** | `[إضافة وظيفة جديدة — DONE / VERIFIED]` | **ذكاء `SONVA Aura` التكيفي (`M11` — Evidence-Based Personalization)**: محرك `AuraPreferenceEngine` المضاد للتلويث (عزل `FORCED_EXTERNAL` والتوقفات `<10s`، رفض التفضيل من حدث واحد، تقليل أولوية المقاطع غير المفضلة فقط عند تخطٍ متكرر متعمد `>= 2`، حماية المفضلات الصريحة، عدم تجاوز بروفايل السماعة الصريح)، توليد حتى 3 اقتراحات مفسّرة قابلة للتطبيق أو التجاهل فقط بموافقة المستخدم الصريحة في `AuraProfileScreen` وشريط `AuraPlaylistSuggestionStrip` في `Playlists` (`AuraPreferenceEngine.kt`, `SonvaAuraViewModel.kt`, `MusicLibraryScreen.kt`, `HomeScreen.kt`, `SettingsScreens.kt`) | **P3** | مرتفع (تحقيق مبدأ *"SONVA adapts to the user"*) | مُنجز |

---

## 3. ترتيب مراحل التطوير القادمة والاعتماديات (Phased Execution Plan)

```text
[Phase 1: خط الأساس وإصلاحات P1] (RM-01 → RM-02, RM-03, RM-04, RM-06)
        │
        ▼
[Phase 2: استكمال Core & Studio & Verse & Echo] (RM-05, RM-07, RM-08*, RM-09, RM-10, RM-11, RM-12*, RM-15)
        │
        ▼
[Phase 3: التكامل الموحّد — Backup v2 & EventBus] (RM-13, RM-14)
        │   (RM-14 يفتح الطريق لـ Aura)
        ▼
[Phase 4: نظام SONVA Aura — M10 ثم M11 + Canvas] (RM-17 → RM-18, RM-16)
        │
        ▼
[Phase 5: التحقق الشامل والإصدار — M13] (اختبارات كاملة + فحص جهاز فعلي + توثيق نهائي)
```
*\* البنود المعلّمة بـ `(*)` مثل `RM-08` و`RM-12` تتطلب حسم القرار المفتوح أو موافقة صاحب المشروع قبل تنفيذ أي تعديل أو حذف.*

### تفاصيل المراحل

#### المرحلة 1 — تثبيت التحقق وإصلاحات `P1` المباشرة (`M01/M03/M04/M05`)
- **المهام:** `RM-01` (`DONE / VERIFIED`), `RM-02` (`DONE / VERIFIED`), `RM-03` (`DONE / VERIFIED`), `RM-04` (`DONE / VERIFIED`), `RM-06` (`DONE / VERIFIED`).
- **الاعتماديات:** أُغلقت المرحلة 1 بالكامل؛ والخطوة التالية هي البدء بالمرحلة 2 عبر `RM-05` (تعريب إشعارات `Echo`).

#### المرحلة 2 — صقل الأنظمة القائمة واستكمال الفجوات الوظيفية (`M02/M05/M07/M09`)
- **المهام:** **`RM-05` (`DONE / VERIFIED`)**، **`RM-07` (`DONE / VERIFIED`)**، **`RM-09` (`DONE / VERIFIED`)**، **`RM-10` (`DONE / VERIFIED`)**، **`RM-11` (`DONE / VERIFIED in JVM/Robolectric`)**، `RM-08` (بعد اعتماد `DEC-008`)، `RM-12` (عرض قرارات التنظيف فقط دون حذف غير معتمد)، `RM-15`.
- **الاعتماديات:** أُنجزت `RM-05` و`RM-07` و`RM-09` و`RM-10` و`RM-11` (`Rm11LibraryPerformanceAndIndexingTest` `7/7` + 7 حزم تراجع بإجمالي `62/62` وتسكير شق الأداء من `TD-009` مع بقاء التحقق الميداني على جهاز فعلي `UNVERIFIED`)؛ والمتبقي في المرحلة 2 هو `RM-08` (المعلّق باعتماد `DEC-008`) و`RM-12*` و`RM-15`.

#### المرحلة 3 — توحيد البيانات والنسخ الاحتياطي وبنية الأحداث (`M12`)
- **المهام:** `RM-13` (النسخ الاحتياطي الموحد v2 المتوافق رجعياً مع v1 و`.pegel` — متبقٍ)، **`RM-14` (`SonvaEventBus` — `DONE / VERIFIED`)**.
- **الاعتماديات:** أُنجزت بنية الأحداث `RM-14` لدعم `Aura` وكذلك توحيد مصادر البيانات في `RM-10`؛ وأصبح الطريق مفتوحاً لتنفيذ `RM-13` لاحقاً.

#### المرحلة 4 — بناء `SONVA Aura` (`M10 → M11`) وتحسين `Canvas` (`M06`)
- **المهام:** **`RM-17` (`DONE / VERIFIED`)**، **`RM-18` (`DONE / VERIFIED`)**، **`RM-16` (`DONE / VERIFIED`)**.
- **الاعتماديات:** أُنجزت الأنظمة الثلاثة بنجاح عبر `SonvaEventBus`، ومعالجة محلية 100% وضوابط خصوصية كاملة دون أي تعديل على مسار Reverb أو Pegel.

#### المرحلة 5 — ضبط الجودة والتحقق النهائي للإطلاق (`M13`)
- **المهام:** تشغيل كامل الاختبارات الآلية، اختبارات الترقية (`Migration`) من النسخ الأقدم، مراجعة الأمان والخصوصية (الخزنة، الصلاحيات، Offline-First)، وتوثيق اختبارات العتاد الفعلي.
- **الاعتماديات:** إغلاق المراحل 1–4.

---

## 4. معايير القبول والاختبارات المطلوبة لكل مرحلة

| المرحلة | الاختبارات الآلية المطلوبة (JVM / Robolectric / Integration) | معايير القبول القابلة للقياس (`Acceptance Criteria`) |
|---|---|---|
| **المرحلة 1** | تشغيل كامل الـ 36 ملف اختبار بنجاح دون مهلة؛ + اختبار مثابرة موضع الفيديو عبر إعادة إنشاء `UserPreferencesRepository`؛ + اختبار اختيار Reverb والمحرك مطفأ؛ + اختبار ترحيل `visualizerStyle` | - انتهاء `:app:testDebugUnitTest` بنسبة نجاح 100% دون `DEADLINE_EXCEEDED`.<br>- بقاء موضع الفيديو محفوظاً بعد إعادة تشغيل التطبيق.<br>- تفعيل `reverbProcessor` فعلياً عند اختيار أي من الغرف الست. |
| **المرحلة 2** | اختبارات توطين `NewAudioNotificationHelper` في AR/EN/FR؛ اختبار حفظ `syncOffsetMs` و`fontScaleLevel`؛ اختبارات `LibraryOrderCoordinator` لمكتبة كبيرة؛ اختبار تنقل `Application Settings` من Drawer | - ظهور إشعارات المسارات الجديدة بلغة التطبيق المختارة.<br>- استرجاع إزاحة الكلمات وحجم الخط بعد إغلاق المشغل.<br>- عدم وجود تراجع في `MusicPlayer` أو `VideoPlayer` أو `Audio Studio`. |
| **المرحلة 3** | اختبارات `BackupCodec v2` (تصدير، استيراد، توافق رجعي مع ملفات v1 وPegel v1، رفض الملفات التالفة، التحقق من عدم تسريب أسرار الخزنة)؛ اختبارات وحدة لـ `SonvaEventBus` | - استعادة كاملة لإعدادات التطبيق + القوائم + الترتيب اليدوي + الإحصائيات + بروفايلات Pegel في عملية واحدة مع تقرير واضح للمشمول والمستثنى.<br>- انبعاث أحداث موثقة دون تسريب ذاكرة أو حجب الخيط الرئيسي. |
| **المرحلة 4** | اختبارات وحدة لـ `AuraSessionTracker`, `AuraTimeAnalyzer`, `AuraPreferenceEngine` (تثبت أن الحدث الواحد والتوقف القسري لا يصنعان تفضيلاً، وأن حذف البيانات يصفر القاعدة بالكامل)؛ اختبارات دورة حياة `ProAudioVisualizer` | - تسجيل صامت لبيانات الاستخدام في `M10` مع عمل أزرار الإيقاف المؤقت والحذف الكامل.<br>- عدم تطبيق أي تغيير تكيفي في `M11` قبل موافقة المستخدم.<br>- توقف معالجة الرسم في `Canvas` فور إخفاء الشاشة أو الإيقاف. |
| **المرحلة 5** | حزمة `testDebugUnitTest` كاملة + قائمة فحص الجهاز الفعلي (`SONVA_TEST_REPORT.md`: `DynamicsProcessing`/`Virtualizer`/`SonvaMasterVolume` 100–180% / `SonvaReverb` 6 غرف / `BiometricPrompt` / `PiP` / `WorkManager`) | - بناء نظيف واختبارات آلية خضراء + توثيق نتائج التشغيل المادي على أجهزة Android حقيقية لكل بنود M13. |

---

## 5. المخاطر التقنية والحلول المقترحة

| الخطر التقني | الاحتمال / الأثر | الحل الهندسي المقترح |
|---|---|---|
| **تضخم وتكلفة اختبارات Robolectric في بيئة البناء المحدودة زمنياً** | مرتفع / مرتفع | عزل الاختبارات التي تعلق بسبب انتظار Coroutines غير منتهية أو Looper غير متزامن، وإمكانية تشغيل الحزم مقسمة أو تحسين تهيئة `Robolectric` و`TestDispatcher` دون إزالة أي اختبار. |
| **انكسار التوافق الرجعي للنسخ الاحتياطية السابقة أو ملفات `.pegel`** | متوسط / مرتفع | الإبقاء الكامل على دعم قراءة صيغة تطبيق SONVA v1 وصيغة `.pegel` v1 داخل المفكك الجديد (`v2`) مع اختبارات تراجع إجبارية. |
| **تداخل حالات الصوت أثناء تفعيل/تعطيل Pegel وتبديل الأجهزة** | متوسط / مرتفع | الإبقاء على منطق `PegelAudioCoordinator` و`SonvaMasterVolumeControl` و`SonvaReverbAudioProcessor` كما هو، وحصر التعديلات في نقطة الربط الواجهية ومصدر `visualizerStyle` مع تغطيتها باختبارات `MediaEnginePlaybackRecoveryTest` و`PegelEngineIntegrationTest`. |
| **تحوّل `EventBus` إلى فوضى معمارية أو تعقيد زائد** | متوسط / متوسط | قصر `SonvaEventBus` على أحداث المجال المشتركة العابرة للأنظمة (بأسماء وحمولات محصورة بـ `sealed interface`) والإبقاء على `StateFlow` لكل حالة شاشة أو محرك. |
| **تضخم بيانات `Aura` أو التأثير على البطارية والأداء** | منخفض–متوسط / مرتفع | تجميع إحصاءات زمنية مدمجة وتقويم دوري لسجلات الأحداث الأقدم (Retention Cap)، ومعالجة التحليل عند فتح الإحصاءات أو في مهام خفيفة غير متكررة على خيط `IO` دون خدمات خلفية دائمة. |
| **حذف مكوّن يتيم قد يظنه البعض غير مستعمل لكنه مطلوب أو مغطّى باختبار** | متوسط / متوسط | الالتزام الصارم بالقاعدة: **لا يُحذف أي كود قائم (`TD-005`، `MusicPlayerRoute`، إلخ) إلا بعد تدقيق كامل المرجعيات وطرح أثره في `SONVA_DECISIONS.md` ونيل موافقة صاحب المشروع.** |

---

*نهاية الخطة — جاهزة للمراجعة واعتماد المرحلة الأولى والقرارات المفتوحة (`DEC-008`..`DEC-010`) قبل أي تعديل برمجي.*
