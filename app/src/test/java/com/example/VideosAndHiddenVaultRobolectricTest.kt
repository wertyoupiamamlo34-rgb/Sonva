package com.example

import android.app.Activity
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.activity.ComponentActivity
import com.example.data.model.AppLanguage
import com.example.data.model.HiddenVaultLockState
import com.example.data.model.VideoAccessState
import com.example.data.model.VideoItem
import com.example.data.model.VideoSortField
import com.example.data.model.VideoSortSpec
import com.example.data.model.VideoViewMode
import com.example.ui.screens.GridCellBounds
import com.example.ui.screens.HiddenVideosScreen
import com.example.ui.screens.VideoDragDropGeometry
import com.example.ui.screens.VideosScreen
import com.example.ui.theme.SonvaTheme
import com.example.ui.viewmodel.PinChangeResult
import com.example.ui.viewmodel.PinVerifyResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class VideosAndHiddenVaultRobolectricTest {

  @get:Rule
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  private fun sampleVideos() = listOf(
    VideoItem(
      id = "v1",
      uri = "content://media/external/video/media/1",
      title = "First Clip",
      displayName = "first.mp4",
      durationMs = 45_000L,
      width = 1920,
      height = 1080,
      bucketName = "Camera",
    ),
    VideoItem(
      id = "v2",
      uri = "content://media/external/video/media/2",
      title = "Second Clip",
      displayName = "second.mp4",
      durationMs = 90_000L,
      width = 1280,
      height = 720,
      bucketName = "Movies",
    ),
  )

  @Test
  fun `videos screen exposes 3 view modes, 3 top controls, and single-confirm remove preserving selection on cancel`() {
    var currentView by mutableStateOf(VideoViewMode.LIST)
    var currentSort by mutableStateOf(VideoSortSpec(VideoSortField.MANUAL_DEFAULT))
    var selectionMode by mutableStateOf(false)
    var selectedUris by mutableStateOf<Set<String>>(emptySet())
    var removedUris: Set<String> = emptySet()
    var hiddenOpened = false

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        VideosScreen(
          videos = sampleVideos(),
          query = "",
          hasPermission = true,
          onGrantPermission = {},
          onQueryChange = {},
          onVideoClick = {},
          viewMode = currentView,
          sortSpec = currentSort,
          selectionMode = selectionMode,
          selectedUris = selectedUris,
          onCycleViewMode = { currentView = currentView.next() },
          onSelectSortField = { currentSort = VideoSortSpec(it, it.defaultDirection()) },
          onEnterSelectionMode = { selectionMode = true },
          onExitSelectionMode = { selectionMode = false; selectedUris = emptySet() },
          onToggleVideoSelection = { uri ->
            selectedUris = if (uri in selectedUris) selectedUris - uri else selectedUris + uri
          },
          onExcludeSelectedVideos = {
            removedUris = selectedUris
            selectionMode = false
            selectedUris = emptySet()
          },
          onOpenHiddenVideos = { hiddenOpened = true },
        )
      }
    }

    composeRule.waitForIdle()
    // 3 top controls exist cleanly
    composeRule.onNodeWithTag("video_search_input").assertIsDisplayed()
    composeRule.onNodeWithTag("video_sort_manage_button").assertIsDisplayed()
    composeRule.onNodeWithTag("video_view_switch_button").assertIsDisplayed()

    // View cycles List -> Grid 2 -> Grid 3 -> List
    composeRule.onNodeWithTag("videos_list_view").assertIsDisplayed()
    composeRule.onNodeWithTag("video_view_switch_button").performClick()
    composeRule.waitForIdle()
    assertEquals(VideoViewMode.GRID_2, currentView)
    composeRule.onNodeWithTag("videos_grid2_view").assertIsDisplayed()

    composeRule.onNodeWithTag("video_view_switch_button").performClick()
    composeRule.waitForIdle()
    assertEquals(VideoViewMode.GRID_3, currentView)
    composeRule.onNodeWithTag("videos_grid3_view").assertIsDisplayed()

    composeRule.onNodeWithTag("video_view_switch_button").performClick()
    composeRule.waitForIdle()
    assertEquals(VideoViewMode.LIST, currentView)

    // Open Sort & Manage -> verify no delete from device text -> enter Selection Mode
    composeRule.onNodeWithTag("video_sort_manage_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("video_sort_manual").assertIsDisplayed()
    composeRule.onNodeWithTag("video_sort_date_added").assertIsDisplayed()
    composeRule.onNodeWithTag("video_sort_title").assertIsDisplayed()
    composeRule.onNodeWithTag("video_sort_duration").assertIsDisplayed()
    composeRule.onNodeWithTag("video_sort_size").assertIsDisplayed()
    composeRule.onNodeWithTag("video_menu_hidden_videos").assertIsDisplayed()
    composeRule.onNodeWithText("Delete from device").assertDoesNotExist()
    composeRule.onNodeWithTag("video_menu_select_videos").performClick()
    composeRule.waitForIdle()

    // Select first video and click Remove from App
    composeRule.onNodeWithTag("video_card_v1").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("video_remove_selected_btn").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("video_remove_confirm_dialog").assertIsDisplayed()

    // Cancel preserves selection state!
    composeRule.onNodeWithTag("video_remove_cancel_btn").performClick()
    composeRule.waitForIdle()
    assertTrue(selectionMode)
    assertEquals(setOf("content://media/external/video/media/1"), selectedUris)
    assertTrue(removedUris.isEmpty())

    // Confirm excludes from app only
    composeRule.onNodeWithTag("video_remove_selected_btn").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("video_remove_confirm_btn").performClick()
    composeRule.waitForIdle()
    assertEquals(setOf("content://media/external/video/media/1"), removedUris)
    assertFalse(hiddenOpened)
  }

  @Test
  fun `2D grid drag geometry swaps cleanly across columns and rows`() {
    val cells = listOf(
      GridCellBounds("k0", 0, left = 0f, top = 0f, width = 100f, height = 100f),
      GridCellBounds("k1", 1, left = 110f, top = 0f, width = 100f, height = 100f),
      GridCellBounds("k2", 2, left = 0f, top = 110f, width = 100f, height = 100f),
      GridCellBounds("k3", 3, left = 110f, top = 110f, width = 100f, height = 100f),
    )
    // Drag k0 horizontally right into k1
    val rightSwap = VideoDragDropGeometry.findGridSwapIndex("k0", 0, draggedCenterX = 160f, draggedCenterY = 50f, cells = cells)
    assertEquals(1, rightSwap?.index)

    // Drag k0 diagonally down-right into k3
    val diagSwap = VideoDragDropGeometry.findGridSwapIndex("k0", 0, draggedCenterX = 160f, draggedCenterY = 160f, cells = cells)
    assertEquals(3, diagSwap?.index)
  }

  @Test
  fun `hidden videos screen sets FLAG_SECURE, enforces PIN setup and unlock, and blocks inaccessible item playback`() {
    var lockState by mutableStateOf(HiddenVaultLockState(isPinConfigured = false, isUnlocked = false))
    var setupPinValue = ""
    var playedCount = 0

    val inaccessibleHidden = VideoItem(
      id = "hv1",
      uri = "content://media/external/video/media/99",
      title = "Restricted Secret",
      displayName = "secret.mp4",
      durationMs = 30_000L,
      isAccessible = false,
    )

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        HiddenVideosScreen(
          hiddenVideos = listOf(inaccessibleHidden),
          lockState = lockState,
          videoAccessState = VideoAccessState.PARTIAL,
          selectionMode = false,
          selectedUris = emptySet(),
          onBack = {},
          onGrantPermission = {},
          onPlayHiddenVideo = { playedCount++ },
          onUnhideVideos = {},
          onExcludeVideosFromApp = {},
          onEnterSelectionMode = {},
          onExitSelectionMode = {},
          onToggleSelection = {},
          onSelectAll = {},
          onVerifyPin = { pin ->
            if (pin == setupPinValue) {
              lockState = lockState.copy(isUnlocked = true)
              PinVerifyResult.Success
            } else {
              PinVerifyResult.Invalid(1, 0L)
            }
          },
          onSetupPin = { pin ->
            setupPinValue = pin
            lockState = lockState.copy(isPinConfigured = true, isUnlocked = true)
            true
          },
          onChangePin = { _, _ -> PinChangeResult.Success },
          onRecoverPinAfterDeviceCredential = { true },
          onBiometricSucceeded = {},
          onToggleBiometric = {},
          onSetAuthenticatingPrompt = {},
          onLockNow = { lockState = lockState.copy(isUnlocked = false) },
          manageFlagSecureLocally = true,
        )
      }
    }

    composeRule.waitForIdle()
    val flags = (composeRule.activity as Activity).window.attributes.flags
    assertTrue((flags and WindowManager.LayoutParams.FLAG_SECURE) != 0)

    // Complete 6-digit PIN setup (enter 1-2-3-4-5-6 twice)
    listOf('1', '2', '3', '4', '5', '6').forEach { d ->
      composeRule.onNodeWithTag("pin_key_$d").performClick()
    }
    composeRule.waitForIdle()
    listOf('1', '2', '3', '4', '5', '6').forEach { d ->
      composeRule.onNodeWithTag("pin_key_$d").performClick()
    }
    composeRule.waitForIdle()

    assertTrue(lockState.isUnlocked)
    assertEquals("123456", setupPinValue)

    // Inaccessible hidden item shows Restricted badge & Expand Access button, NEVER triggers playback on click
    composeRule.onNodeWithTag("hidden_video_inaccessible_hv1").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("hidden_inaccessible_badge_hv1").assertIsDisplayed()
    composeRule.onNodeWithTag("hidden_grant_access_hv1").assertIsDisplayed()
    assertEquals(0, playedCount)
  }

  @Test
  fun `pin card locks LTR keypad geometry across Arabic RTL and English LTR while keeping localized text`() {
    var language by mutableStateOf(AppLanguage.AR)
    val lockState = HiddenVaultLockState(
      isPinConfigured = true,
      isUnlocked = false,
      biometricEnabled = true,
      biometricAvailable = true,
    )

    composeRule.setContent {
      SonvaTheme(language = language) {
        com.example.ui.screens.HiddenVaultAuthGate(
          lockState = lockState,
          onVerifyPin = { PinVerifyResult.Success },
          onSetupPin = { true },
          onRecoverPinAfterDeviceCredential = { true },
          onBiometricSucceeded = {},
          onSetAuthenticatingPrompt = {},
        )
      }
    }

    composeRule.waitForIdle()
    // Localized Arabic prompt still renders cleanly
    composeRule.onNodeWithText("أدخل رمز PIN المكوّن من 6 أرقام").assertIsDisplayed()

    fun assertLtrKeypadOrdering() {
      val b1 = composeRule.onNodeWithTag("pin_key_1").fetchSemanticsNode().boundsInRoot
      val b2 = composeRule.onNodeWithTag("pin_key_2").fetchSemanticsNode().boundsInRoot
      val b3 = composeRule.onNodeWithTag("pin_key_3").fetchSemanticsNode().boundsInRoot
      val b4 = composeRule.onNodeWithTag("pin_key_4").fetchSemanticsNode().boundsInRoot
      val b5 = composeRule.onNodeWithTag("pin_key_5").fetchSemanticsNode().boundsInRoot
      val b6 = composeRule.onNodeWithTag("pin_key_6").fetchSemanticsNode().boundsInRoot
      val b7 = composeRule.onNodeWithTag("pin_key_7").fetchSemanticsNode().boundsInRoot
      val b8 = composeRule.onNodeWithTag("pin_key_8").fetchSemanticsNode().boundsInRoot
      val b9 = composeRule.onNodeWithTag("pin_key_9").fetchSemanticsNode().boundsInRoot
      val bBio = composeRule.onNodeWithTag("vault_biometric_unlock_btn").fetchSemanticsNode().boundsInRoot
      val b0 = composeRule.onNodeWithTag("pin_key_0").fetchSemanticsNode().boundsInRoot
      val bDel = composeRule.onNodeWithTag("pin_key_backspace").fetchSemanticsNode().boundsInRoot

      assertTrue("Row 1 not LTR", b1.left < b2.left && b2.left < b3.left)
      assertTrue("Row 2 not LTR", b4.left < b5.left && b5.left < b6.left)
      assertTrue("Row 3 not LTR", b7.left < b8.left && b8.left < b9.left)
      assertTrue("Row 4 not LTR", bBio.left < b0.left && b0.left < bDel.left)
      assertTrue("Rows not stacked top-to-bottom", b1.bottom < b4.top && b4.bottom < b7.top && b7.bottom < b0.top)
    }

    // Verify in Arabic (RTL theme wrapper)
    assertLtrKeypadOrdering()

    // Switch to English (LTR theme wrapper) and verify identical relative keypad geometry
    language = AppLanguage.EN
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Enter your 6-digit PIN").assertIsDisplayed()
    assertLtrKeypadOrdering()
  }

  @Test
  fun `pin keypad uses equal square buttons and integrates biometric slot inside grid symmetrically`() {
    var bioEnabled by mutableStateOf(true)
    composeRule.setContent {
      SonvaTheme(language = AppLanguage.AR) {
        com.example.ui.screens.HiddenVaultAuthGate(
          lockState = HiddenVaultLockState(
            isPinConfigured = true,
            isUnlocked = false,
            biometricEnabled = bioEnabled,
            biometricAvailable = true,
          ),
          onVerifyPin = { PinVerifyResult.Success },
          onSetupPin = { true },
          onRecoverPinAfterDeviceCredential = { true },
          onBiometricSucceeded = {},
          onSetAuthenticatingPrompt = {},
        )
      }
    }

    composeRule.waitForIdle()
    val keypadBounds = composeRule.onNodeWithTag("vault_pin_keypad").fetchSemanticsNode().boundsInRoot
    val b1 = composeRule.onNodeWithTag("pin_key_1").fetchSemanticsNode().boundsInRoot
    val b0Before = composeRule.onNodeWithTag("pin_key_0").fetchSemanticsNode().boundsInRoot
    val bDelBefore = composeRule.onNodeWithTag("pin_key_backspace").fetchSemanticsNode().boundsInRoot
    val bBio = composeRule.onNodeWithTag("vault_biometric_unlock_btn").fetchSemanticsNode().boundsInRoot

    // Equal square dimensions on digits, biometric button, and backspace
    assertEquals(b1.width, b1.height, 1f)
    assertEquals(b1.width, bBio.width, 1f)
    assertEquals(b1.height, bBio.height, 1f)
    assertEquals(b1.width, bDelBefore.width, 1f)
    assertEquals(b1.height, bDelBefore.height, 1f)

    // Biometric slot sits on exact same row inside keypad grid as 0 and Backspace
    assertEquals(b0Before.top, bBio.top, 1f)
    assertEquals(b0Before.bottom, bBio.bottom, 1f)
    assertEquals(b0Before.top, bDelBefore.top, 1f)
    assertTrue(bBio.left >= keypadBounds.left - 1f && bBio.bottom <= keypadBounds.bottom + 1f)

    // Disable biometrics -> biometric button disappears without shifting 0 or Backspace
    bioEnabled = false
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("vault_biometric_unlock_btn").assertDoesNotExist()
    val bEmptySlot = composeRule.onNodeWithTag("vault_biometric_slot_empty").fetchSemanticsNode().boundsInRoot
    val b0After = composeRule.onNodeWithTag("pin_key_0").fetchSemanticsNode().boundsInRoot
    val bDelAfter = composeRule.onNodeWithTag("pin_key_backspace").fetchSemanticsNode().boundsInRoot

    assertEquals(bBio.left, bEmptySlot.left, 1f)
    assertEquals(bBio.width, bEmptySlot.width, 1f)
    assertEquals(b0Before.left, b0After.left, 1f)
    assertEquals(b0Before.top, b0After.top, 1f)
    assertEquals(bDelBefore.left, bDelAfter.left, 1f)
    assertEquals(bDelBefore.top, bDelAfter.top, 1f)
  }

  @Test
  fun `unlocked hidden videos screen unifies controls, 3 view modes, sort menu, unhide, and single-confirm remove`() {
    var viewMode by mutableStateOf(VideoViewMode.LIST)
    var sortSpec by mutableStateOf(VideoSortSpec(VideoSortField.MANUAL_DEFAULT))
    var query by mutableStateOf("")
    var selectionMode by mutableStateOf(false)
    var selectedUris by mutableStateOf<Set<String>>(emptySet())
    var unhiddenUris: Set<String> = emptySet()
    var removedUris: Set<String> = emptySet()
    val videos = sampleVideos()

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.AR) {
        HiddenVideosScreen(
          hiddenVideos = videos,
          lockState = HiddenVaultLockState(isPinConfigured = true, isUnlocked = true),
          videoAccessState = VideoAccessState.FULL,
          selectionMode = selectionMode,
          selectedUris = selectedUris,
          query = query,
          viewMode = viewMode,
          sortSpec = sortSpec,
          onBack = {},
          onGrantPermission = {},
          onPlayHiddenVideo = {},
          onUnhideVideos = { unhiddenUris = it; selectionMode = false; selectedUris = emptySet() },
          onExcludeVideosFromApp = { removedUris = it; selectionMode = false; selectedUris = emptySet() },
          onEnterSelectionMode = { selectionMode = true },
          onExitSelectionMode = { selectionMode = false; selectedUris = emptySet() },
          onToggleSelection = { uri ->
            selectedUris = if (uri in selectedUris) selectedUris - uri else selectedUris + uri
          },
          onSelectAll = { selectedUris = videos.map { it.uri }.toSet() },
          onQueryChange = { query = it },
          onCycleViewMode = { viewMode = viewMode.next() },
          onSelectSortField = { sortSpec = VideoSortSpec(it, it.defaultDirection()) },
          onVerifyPin = { PinVerifyResult.Success },
          onSetupPin = { true },
          onChangePin = { _, _ -> PinChangeResult.Success },
          onRecoverPinAfterDeviceCredential = { true },
          onBiometricSucceeded = {},
          onToggleBiometric = {},
          onSetAuthenticatingPrompt = {},
          onLockNow = {},
          manageFlagSecureLocally = false,
        )
      }
    }

    composeRule.waitForIdle()
    // Same 3 top controls
    composeRule.onNodeWithTag("hidden_search_input").assertIsDisplayed()
    composeRule.onNodeWithTag("hidden_sort_manage_button").assertIsDisplayed()
    composeRule.onNodeWithTag("hidden_view_switch_button").assertIsDisplayed()

    // Same 3 view modes
    composeRule.onNodeWithTag("hidden_list_view").assertIsDisplayed()
    composeRule.onNodeWithTag("hidden_view_switch_button").performClick()
    composeRule.waitForIdle()
    assertEquals(VideoViewMode.GRID_2, viewMode)
    composeRule.onNodeWithTag("hidden_grid2_view").assertIsDisplayed()

    composeRule.onNodeWithTag("hidden_view_switch_button").performClick()
    composeRule.waitForIdle()
    assertEquals(VideoViewMode.GRID_3, viewMode)
    composeRule.onNodeWithTag("hidden_grid3_view").assertIsDisplayed()

    composeRule.onNodeWithTag("hidden_view_switch_button").performClick()
    composeRule.waitForIdle()
    assertEquals(VideoViewMode.LIST, viewMode)

    // Single card menu supports Unhide directly and Remove with single confirmation dialog
    composeRule.onNodeWithTag("hidden_card_menu_v1").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("hidden_unhide_v1").performClick()
    composeRule.waitForIdle()
    assertEquals(setOf("content://media/external/video/media/1"), unhiddenUris)

    composeRule.onNodeWithTag("hidden_card_menu_v2").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("hidden_remove_v2").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("video_remove_confirm_dialog").assertIsDisplayed()
    composeRule.onNodeWithTag("video_remove_cancel_btn").performClick()
    composeRule.waitForIdle()
    assertTrue(removedUris.isEmpty())

    // Sort & Manage menu has 5 sort options + Select Videos, without duplicate "Hidden Videos" item
    composeRule.onNodeWithTag("hidden_sort_manage_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("hidden_sort_manual").assertIsDisplayed()
    composeRule.onNodeWithTag("hidden_sort_date_added").assertIsDisplayed()
    composeRule.onNodeWithTag("hidden_sort_title").assertIsDisplayed()
    composeRule.onNodeWithTag("hidden_sort_duration").assertIsDisplayed()
    composeRule.onNodeWithTag("hidden_sort_size").assertIsDisplayed()
    composeRule.onNodeWithTag("hidden_menu_hidden_videos").assertDoesNotExist()

    // Enter multi-select, Select All, and confirm bulk remove dialog
    composeRule.onNodeWithTag("hidden_menu_select_videos").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("hidden_select_all_btn").performClick()
    composeRule.waitForIdle()
    assertEquals(setOf("content://media/external/video/media/1", "content://media/external/video/media/2"), selectedUris)

    composeRule.onNodeWithTag("hidden_unhide_selected_btn").assertIsDisplayed()
    composeRule.onNodeWithTag("hidden_remove_selected_btn").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("video_remove_confirm_dialog").assertIsDisplayed()
    composeRule.onNodeWithTag("video_remove_confirm_btn").performClick()
    composeRule.waitForIdle()
    assertEquals(setOf("content://media/external/video/media/1", "content://media/external/video/media/2"), removedUris)
  }
}
