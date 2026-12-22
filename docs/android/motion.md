# Android motion: springs, the thread and reduced motion

All motion in the app comes from one small system in `:core:designsystem`
(`com.handover.core.designsystem.motion`). Screens never pick durations or easing curves. They pick a
**role**, and the role maps to a spring defined by its physics.

| File | What it holds |
|---|---|
| `motion/SpringPhysics.kt` | `SpringParams` (the physics and the closed-form solution), `HandoverSprings` (the tokens). Pure Kotlin. |
| `motion/Motion.kt` | `HandoverMotion` (tokens as Compose specs, reduced-motion switch), `LocalHandoverMotion`, `rememberReducedMotion()` |
| `motion/Transitions.kt` | Shared-axis, fade-through, rise and grow screen transitions, `StateCrossfade`, `Modifier.animateListItem` |
| `motion/PressFeedback.kt` | `Modifier.pressScale(interactionSource)`: spring press feedback (a `Modifier.Node`) |
| `motion/Entrance.kt` | `rememberEntrance()`, `riseIn`, `popIn`: the parts of a screen arrive one after another, once |
| `component/SlideToConfirm.kt` | The slide that accepts a handover |
| `component/Burst.kt` | The burst when a handover is on record |
| `:core:ui` `thread/HandoverThread.kt` | Two people joined by a thread, with the item travelling along it |
| `:core:ui` `receipt/PaperReceipt.kt` | The receipt that prints out of a slot, and the stamp |
| `:core:ui` `system/SharedAsset.kt` | The asset's picture flying from a list into its details |

## 1. Springs from physics

Each animation is a damped harmonic oscillator with unit mass:

```
m·x'' + c·x' + k·x = 0,   m = 1
```

Here x is the distance still to travel. This is the same equation Compose's
`spring(dampingRatio, stiffness)` solves, and a unit test checks our closed form against Compose's
spring. Two parameters define a spring:

- **stiffness** k: how hard the spring pulls;
- **damping ratio** ζ = c / (2√(k·m)): ζ < 1 overshoots and wobbles, ζ = 1 is critically damped
  (the fastest approach with no overshoot), ζ > 1 is sluggish.

Everything else is derived:

| Quantity | Formula | Meaning |
|---|---|---|
| natural frequency | ω₀ = √(k/m) = √k | how fast it would oscillate with no friction (rad/s) |
| damped frequency | ω_d = ω₀·√(1 − ζ²) | how fast it actually oscillates (ζ < 1) |
| decay rate | σ = ζ·ω₀ | the amplitude envelope is e^(−σt) |
| settle time (2 %) | t_s ≈ 4 / (ζ·ω₀) | e^(−4) ≈ 1.8 % < 2 % |
| overshoot (released from rest) | M_p = exp(−ζπ / √(1 − ζ²)) | how far it goes past the target |
| first peak | t_p = π / ω_d | when the overshoot happens |

Closed-form solution for x(0) = x₀ and x'(0) = v₀, implemented in `SpringParams.displacement`:

- ζ < 1: x(t) = e^(−σt)·(x₀·cos ω_d t + (v₀ + σx₀)/ω_d · sin ω_d t)
- ζ = 1: x(t) = e^(−ω₀t)·(x₀ + (v₀ + ω₀x₀)·t)
- ζ > 1: x(t) = e^(−σt)·(x₀·cosh γt + (v₀ + σx₀)/γ · sinh γt), with γ = ω₀√(ζ² − 1)

The 4/(ζω₀) estimate only follows the envelope. It ignores the phase of the oscillation and, for
ζ = 1, the (1 + ω₀t) factor. So the table also gives the **exact** 2 % settle time: the last moment
|x(t)| ≥ 0.02, found by sampling the closed form (`SpringParams.settleTime`). For a critically
damped spring the exact value is t = u/ω₀, where (1 + u)·e^(−u) = 0.02, which gives u ≈ 5.834.

### The tokens

| Token | k | ζ | ω₀ (rad/s) | ω_d (rad/s) | c | 4/(ζω₀) | exact 2 % settle | overshoot | Role |
|---|---|---|---|---|---|---|---|---|---|
| `Snappy` | 400 | 0.85 | 20.00 | 10.54 | 34.0 | 235 ms | 209 ms | 0.63 % | spatial: press feedback, screen slides, list placement |
| `Liquid` | 300 | 0.55 | 17.32 | 14.47 | 19.1 | 420 ms | 337 ms | 12.6 % (first peak at 217 ms) | the liquid FAB: wobble, droplet, confirmation pop |
| `Gentle` | 200 | 1.00 | 14.14 | — | 28.3 | 283 ms | 413 ms | 0 % | effects and size: fades, colour, expand/shrink (alpha must never overshoot 1) |

Every settle time falls in 200–500 ms. `Snappy` overshoots by 0.6 %, which you cannot see, so it reads
as crisp. `Liquid` makes one visible wobble (12.6 %). Its next peak, one full damped period later, is
under 2 %. `Gentle` never crosses its target.

`SpringPhysicsTest` (plain JVM) proves these numbers. It checks:

- the formulas above;
- the closed form against a 4th-order Runge–Kutta integration of the equation (to 1e-6), for v₀ = 0, −8 and 15;
- the closed form against Compose's own `spring()` (to 1e-3);
- the overshoot formula against the simulated peak (to 1e-4);
- each token's exact and estimated settle time against 200–500 ms, and that the motion then stays in the band;
- the exact table values above;
- that release velocity increases the wobble (velocity-aware).

### Using them

```kotlin
val motion = HandoverTheme.motion            // provided by HandoverTheme
animateFloatAsState(target, motion.snappy())
AnimatedVisibility(visible, enter = motion.revealEnter(), exit = motion.revealExit()) { … }
StateCrossfade(contentKey) { key -> … }      // loading → content → empty
items(list, key = { it.key }) { Row(Modifier.animateListItem(this, motion)) }
Button(onClick, Modifier.pressScale(interactions), interactionSource = interactions)
```

`HoButton` and clickable `HoCard`s already have press feedback (4 % and 1.5 %).

## 2. Reduced motion

`HandoverTheme(reduceMotion = null)` reads `rememberReducedMotion()`. Motion is reduced when:

- `Settings.Global.ANIMATOR_DURATION_SCALE` is 0. Developer options set it, and so does
  Accessibility › "Remove animations". `ValueAnimator.areAnimatorsEnabled()` is also checked. In this
  case Compose already runs every animation in zero time; we also skip the purely decorative ones;
- TalkBack (touch exploration) is on.

The app watches both settings with a `ContentObserver` and an `AccessibilityManager` listener, so a
change applies immediately. With reduced motion:

- spatial specs (`snappy`, `liquid`) become `snap()`: nothing slides, bounces or wobbles;
- `gentle` becomes a 150 ms tween: content still cross-fades briefly, which helps orientation;
- the thread is drawn whole and the item stands where it belongs; the receipt is already printed;
- there is no burst, and `SlideToConfirm` is an ordinary button;
- numbers show their value instead of counting up;
- press scale stays at 1;

CI runs the emulator with animations off (scale 0), so the E2E flows exercise this path. Tests can force
either path with `HandoverTheme(reduceMotion = true/false)`.

## 3. The thread

`HandoverThread` is the picture the whole app is built around: a line from the sender to the receiver,
with the item on it. The line draws itself, then the item moves to its `ThreadStage`: with the sender,
between them, or with the receiver. When the stage changes, the item continues from where it is, and it
tilts with its own velocity (at most 14 degrees). At an end it rests on the lower inner edge of the
avatar, so the initials stay readable. The thread is decorative and hidden from screen readers; the
text next to it says who hands what to whom. It is mirrored in right-to-left layouts.

### Slide to accept

Accepting moves responsibility to another person, so it takes a deliberate gesture. `SlideToConfirm`
confirms when the handle is let go past 86 % of the track, and springs back otherwise. Tapping it, or Enter on a
keyboard, asks to tap again and then confirms; the second tap of a hasty double tap does not count. The handle nudges
once when the control becomes available. For assistive technology it is one button with a plain name
("Accept"), and with reduced motion it is drawn as that button. The E2E emulator runs with animations
off, so the flows tap the button; the gesture is covered by `SlideToConfirmRobolectricTest`.

### 60 fps budget

- Per-frame values are read inside `graphicsLayer {}`, `drawBehind {}` or `offset {}` lambdas: an
  animation frame re-runs only those, without recomposition.
- The thread's path is built once per size (`drawWithCache`); a frame only cuts a piece of it.
- `pressScale` is a `Modifier.Node` that reads its `Animatable` in `placeWithLayer {}`.

## 4. App-wide motion

| Where | What |
|---|---|
| Bottom bar (`Dock`) | The chosen tab's icon lifts and grows on `Liquid`; the scan button presses in |
| Asset pictures | Fly from the list into the details (`sharedAsset`) |
| Segmented control | The pill's leading edge runs ahead on `Snappy`, the trailing edge follows on `Gentle` |
| Scanner | The brackets snap onto the code that was read |
| Main `NavHost` (`HandoverApp`) | `ScreenTransitions` picks by destination. Switching tabs fades through, and the old page is gone before the new one appears. The scanner grows out of the Scan button, the wizard rises and the success screen fades in, each over a page that holds still. Other screens use shared axis X: a 10 % slide on `Snappy` plus a fade, forward on push and backward on pop. |
| Auth and organization setup `NavHost` | Shared axis X |
| Parts of the app (`HandoverRoot`) | Cross-fade; the part that leaves keeps what it was showing |
| Lists: assets, handovers, activity, notifications | `Modifier.animateListItem`: placement on `Snappy`, fade in/out on `Gentle` |
| Loading → content → empty / error | `StateCrossfade` on Assets, Asset details, Handovers, Handover details, Activity, Home |
| Sync badges ("Not yet recorded") | The badge row folds away (`revealExit`) once the asset is recorded. `StatusChip` blends its colours on `Gentle`. |
| `ReceiptStatusBanner` ("Saved on this device — not yet recorded" → "Recorded") | Colours blend, the icon pops in on `Liquid`, and the size animates on `Gentle`. It is still announced through the polite live region. |
| Handover success screen | The item arrives at the receiver, a burst plays, and the receipt prints out of its slot. Until the server confirms, the page is cobalt and says "Saved on this device"; it turns green when the record is official. |
| `HoButton`, clickable `HoCard`, chips, tabs | `pressScale` |
| Filter chips | The label change ("Status" → "Status: Assigned") animates its width |
| Dialogs and bottom sheets | Material 3's own enter and exit, unchanged |

Pictures do not fly between tabs, only into a screen that is opened.

## 5. What has and has not been verified

- **Unit-tested:** the spring physics run as JVM tests. Reduced motion and the slide run as Robolectric
  Compose tests. See `docs/testing.md`.
- **Rendered off-device:** the `*ScreensRobolectricTest` classes draw every screen at rest, in light,
  dark and double-size text, to `build/outputs/screens/` of their module.
- **Not verifiable without a device:** perceived smoothness, frame pacing and jank. Judge these on a
  phone, ideally with Profile GPU rendering or a Macrobenchmark `FrameTimingMetric` trace. CI's
  emulator runs with animations off and has no GPU.
