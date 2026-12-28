# Android UI kit: `:core:ui` and `:core:camera`

Reusable building blocks for the asset (M2) and handover (M4) screens. Both modules follow
`HandoverTheme` and keep all user-facing strings in resources. Pure logic lives in plain Kotlin
objects that are unit-tested on the JVM.

| Module | Depends on | Use it for |
|---|---|---|
| `:core:ui` | `:core:designsystem`, `:core:model`, Coil 3 | Stateless handover/asset composables. No data layer, no ViewModels, no Hilt. |
| `:core:camera` | `:core:designsystem`, `:core:common`, CameraX, ML Kit, ZXing, ExifInterface | Camera permission, QR scanning, photo capture and processing, QR labels. Hilt-injectable helpers. |

Add them to a feature module with `implementation(projects.core.ui)` / `implementation(projects.core.camera)`.

## `:core:ui`

### SignaturePad

```kotlin
val signature = rememberSignaturePadState(content)   // survives rotation; removed when content, what is signed, changes
SignaturePad(signature)                               // "Sign here" hint, Clear button, "Type your name instead"
HoButton("Confirm", onClick = { upload(signature.exportPng()) }, enabled = !signature.isEmpty)
```

`export()` returns a 1000×400 white-background `Bitmap` with the strokes scaled and centred.
`exportPng()` returns the PNG bytes. Geometry (smoothing, bounds, fitting) is in `SignatureGeometry`.

### ConditionSelector

```kotlin
ConditionSelector(selected = condition, onSelect = { condition = it }, previous = lastCondition)
```

A scale from unusable to new with the item above it, to drag or tap, plus a "Same as before: Good" quick action
when `previous` is set. `AssetCondition.tone`, `.label()` and `.labelRes` are public, and so are
the same helpers for `AssetStatus` and `DiscrepancyType`.

### AccessoryChecklist (sender) / AccessoryVerificationChecklist (receiver)

```kotlin
AccessoryChecklist(items, onItemsChange = { items = it })            // add, remove, include, quantity

var checks by remember { mutableStateOf(AccessoryChecklistLogic.startVerification(sentItems)) }
AccessoryVerificationChecklist(checks, onChecksChange = { checks = it })
val missing = AccessoryChecklistLogic.missing(checks)                // highlighted rows
```

Every state change goes through `AccessoryChecklistLogic`, which you can also call from a ViewModel.

### PhotoStrip

```kotlin
PhotoStrip(photos = uris, onAdd = { showCamera = true }, onRemove = { uris -= it })
```

Shows Coil thumbnails, an "Add photo" tile (up to `maxPhotos`) and remove buttons. Tapping a
thumbnail opens a full-screen viewer you can swipe through.

### StepIndicator

```kotlin
StepIndicator(steps = listOf("Asset", "Receiver", "Inspection", "Review"), currentStep = 1)
// "Step 2 of 4 · Receiver"
```

### PersonRow / PersonAvatar

```kotlin
PersonRow("Amina Yusuf", subtitle = "Manager · Operations", selected = id == selectedId, onClick = { select(id) })
PersonAvatar("Amina Yusuf", size = 56.dp)   // "AY"; initialsOf(name) is public
```

### AssetSummaryCard / AssetThumbnail

```kotlin
AssetSummaryCard(name, assetTag, AssetStatus.Assigned, holderName = "Amina Yusuf", thumbnail = signedUrl, onClick = { … })
```

`thumbnail` accepts any Coil model (Uri, File or URL). A placeholder icon shows while it loads.

### DiscrepancyEditor

```kotlin
DiscrepancyEditor(
    discrepancies = drafts,
    onAdd = { drafts += it },
    onRemove = { id -> drafts = drafts.filterNot { it.id == id } },
    accessories = sentItems,          // optional link for "Missing accessory" / "Damage"
)
```

The rules live in `DiscrepancyRules`. A description is required, except for a missing accessory
that names the accessory.

### ReceiptStatusBanner

```kotlin
ReceiptStatusBanner(ReceiptSyncState.SavedLocally)                       // "Not sent yet"
ReceiptStatusBanner(ReceiptSyncState.Recorded, detail = "Receipt HO-2026-000123")
ReceiptStatusBanner(ReceiptSyncState.Failed, detail = error, actionLabel = "Review", onAction = …)
```

Never show `Recorded` before the server has confirmed the handover (proposal §1.7).
State changes animate (colours blend, the icon pops in); see [motion.md](motion.md).

### HandoverThread / MiniThread

```kotlin
HandoverThread(ThreadPerson("Sara Haddad"), ThreadPerson("Omar Said", isMe = true), ItemArt.Laptop, stage = ThreadStage.WithReceiver)
```

Who hands what to whom, as a picture. Decorative: always say it in text too. See [motion.md](motion.md).

### PrintedReceipt / Stamp

The paper slip on the success screen, and the "Completed" stamp on a receipt. The stamp is at rest; pass
`fresh = true` only when the record ended in front of the user.

### Navigator

`rememberNavigator()` next to a `NavHost` gives `open`, `back`, `replace<From>` and `leave<From>`. Pass these to the
screens instead of calling the `NavController`: a double tap then opens one screen and never closes Home.

### SignOutDialog

`SignOutDialog(waiting, refused, unexplained, unfinished, onSignOut, onDismiss)` says how many records and unfinished handovers would be lost. Use it for every
sign-out, with the counts of `UnsentWorkRepository.observeAll()`.

### RefreshNote and BottomActions

`RefreshNote(offline, savedAt, onRetry)` is the one note for a failed refresh. `BottomActions` fades the page out above
itself, so a scrolling page above it ends with `FadeAboveActions` as bottom padding.

### Accessibility and insets

`Modifier.announced(message)` speaks a message that appears, `Modifier.newStepHeading(title)` or
`StepTitle(announce = true)` a new step. `Modifier.focusRing(…)` shows keyboard focus. `Modifier.sideInsets()` and
`screenInsets` keep content clear of a cutout or navigation bar at the side in landscape. `HoSearchField` is
the one search field.

### OptionField, PasswordStrengthMeter, HoTextField helpers

`OptionField` opens a menu of choices (location, role, department). `passwordStrength(password, minLength)`
gives 0 to 4; anything the server would refuse stays at 1. `rememberSyncedTextFieldState` connects a
text field to a string in a ViewModel.

## `:core:camera`

### Camera permission

```kotlin
CameraPermissionGate(alternativeLabel = "Enter tag manually", onAlternative = onManualEntry) {
    QrScannerView(onScanned = { raw -> QrPayload.parse(raw)?.let(onAssetToken) ?: showNotAnAssetCode() })
}
```

`rememberCameraPermissionState()` exposes `status` (`Granted`, `NotRequested`, `Denied` or
`PermanentlyDenied`), `request()` and `openAppSettings()`. The status is re-read every time the
screen resumes.

### QrScannerView

The scanner uses a CameraX preview and ML Kit's bundled model, so it works offline and reads QR
codes only. Analysis runs on a background thread with `STRATEGY_KEEP_ONLY_LATEST`. A code that stays
in view is reported once, and again only after it has been out of view for 2 s (`ScanDeduplicator`).
Set `enabled = false` to pause the scanner while you resolve a code. The camera is unbound when the
scanner leaves composition.

### QrPayload

```kotlin
QrPayload.parse("https://handover.app/a/Xy7_k2Lm9QpR4tVw8zA1bC")?.token   // accepted
QrPayload.parse("handover://a/Xy7_k2Lm9QpR4tVw8zA1bC")?.token             // accepted
QrPayload.assetUri(token)                                                  // "handover://a/<token>": what to encode
```

A token is 16–64 characters from `[A-Za-z0-9_-]`. Anything else is rejected, including `http`,
other paths, query strings, fragments and user info.

### Photos

```kotlin
PhotoCaptureView(onPhotoCaptured = { uri -> photos += uri }, onError = ::showError)
val pickFromGallery = rememberGalleryPhotoPicker(onPhotoPicked = { photos += it })

// In a ViewModel or repository (Hilt):
class X @Inject constructor(private val images: ImageProcessor) { suspend fun f(uri: Uri) = images.process(uri) }
```

`ImageProcessor` takes a `file://` or `content://` Uri and writes a new JPEG to
`cache/handover/photos/` at no more than 1600 px on the long edge and quality 80. It applies the
EXIF orientation to the pixels and then drops all EXIF data, including GPS. The size and orientation
maths is in `ImageSizing`. The system can clear the cache, so move a photo into app-private files
before you queue it in the outbox.

### QR codes and labels

```kotlin
val bitmap = QrCodeGenerator.bitmap(QrPayload.assetUri(token), sizePx = 512)   // EC level M, 4-module quiet zone
QrLabel(QrPayload.assetUri(token), assetName, assetTag)                          // on-screen label

// Share or print (Hilt):
val uri = qrLabelExporter.exportPng(token, assetName, assetTag)                  // or exportPdf(...)
context.startActivity(ShareableFiles.shareIntent(uri, "image/png"))
```

The library manifest declares `HandoverFileProvider` with authority `${applicationId}.fileprovider`.
It exposes only `cache/handover/shared/`. Do not declare another provider with the same authority in
`:app`.

### Manifest

The module declares the `CAMERA` permission and marks `android.hardware.camera.any`, `camera` and
`camera.autofocus` as not required. The app therefore stays installable on devices without a back
camera, which can still use manual lookup and gallery photos.
