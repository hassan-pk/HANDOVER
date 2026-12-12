# Android motion: springs, the liquid FAB and reduced motion

All motion in the app comes from one small system in `:core:designsystem`
(`com.handover.core.designsystem.motion`). Screens never pick durations or easing curves. They pick a
**role**, and the role maps to a spring defined by its physics.

| File | What it holds |
|---|---|
| `motion/SpringPhysics.kt` | `SpringParams` (the physics and the closed-form solution), `HandoverSprings` (the tokens). Pure Kotlin. |
| `motion/Motion.kt` | `HandoverMotion` (tokens as Compose specs, reduced-motion switch), `LocalHandoverMotion`, `rememberReducedMotion()` |
| `motion/Transitions.kt` | Shared-axis and fade-through screen transitions, `StateCrossfade`, `Modifier.animateListItem` |
| `motion/PressFeedback.kt` | `Modifier.pressScale(interactionSource)`: spring press feedback (a `Modifier.Node`) |
| `motion/Metaball.kt` | Connecting-Bézier metaball and area-preserving squash. Pure Kotlin. |
| `motion/ScrollExpansion.kt` | `ScrollDirectionTracker` / `rememberFabExpansionState()`: collapse the FAB on scroll down, expand on scroll up |
| `component/LiquidFab.kt` | `LiquidExtendedFab`, `LiquidDropletFab`, `Modifier.liquidBridge`, `LiquidFabState` |
| `:core:ui` `ConfirmationMark.kt` | The confirmation icon: pop-in and a ring ripple |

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
- the liquid FAB draws no bridge, does not squash, and the droplet does not emerge;
- press scale stays at 1;
- the confirmation mark appears without the pop and the ring.

CI runs the emulator with animations off (scale 0), so the E2E flows exercise this path. Tests can force
either path with `HandoverTheme(reduceMotion = true/false)`.

## 3. The liquid "Add asset" button

The Assets tab shows the manager two FABs, and they behave as one blob of liquid. "Add asset" is the
**body**: a pill-shaped extended FAB. "Scan QR code" sits above it as a small circular **droplet**.

### Squash and stretch, anchored at the finger

A press drives the squash s toward 0.07 on `Snappy`. The body is drawn with

```
scaleY = 1 − s,   scaleX = 1 / (1 − s)    ⇒  scaleX · scaleY = 1
```

Liquid is incompressible: it bulges sideways by exactly as much as it loses in height. The transform
origin is the touch point (`PressInteraction.Press.pressPosition`), so the shape flattens under the
finger. s is clamped to ±0.3, so a violent fling cannot turn the shape inside out.

### Wobble on release, velocity-aware

On release, s returns to 0 on `Liquid` (ζ = 0.55). It starts from the velocity it has at that moment
(`animateTo(0, liquid, initialVelocity = squash.velocity)`). After a quick tap the squash is still
moving inward, so the spring overshoots further. A long press releases from rest and gives the
textbook 12.6 %. Overshoot makes s negative: the body briefly stretches upward, then settles in about
0.34 s.

### The metaball bridge

The press also pulls the droplet 14 dp toward the body (`pull` from 0 to 1). The two shapes are
modelled as circles:

- the droplet: radius 20 dp, at the centre of the small FAB;
- the body's right end cap: radius h/2 = 28 dp. Its centre moves with the squash, scaled about the
  touch point by (scaleX, scaleY). Its radius stays 28 dp, because the equal-area radius r·√(scaleX·scaleY) = r.

When the gap between them is less than 10 dp edge to edge, `Metaball.connect` draws a neck between
them. This is the connecting-Bézier metaball (Hiroyuki Sato's construction, as in the Paper.js
example):

1. Let d be the distance between centres and θ the angle of c₂ − c₁. Draw nothing if d > reach
   (the drop has separated) or d ≤ |r₁ − r₂| (one circle is inside the other).
2. If the circles overlap, find where they intersect with the law of cosines:
   u₁ = acos((r₁² + d² − r₂²)/(2r₁d)) and u₂ = acos((r₂² + d² − r₁²)/(2r₂d)). Otherwise u₁ = u₂ = 0.
3. The widest the neck can attach is the outer tangent: maxSpread = acos((r₁ − r₂)/d).
4. Find the attach angles by interpolating with the spread v ∈ [0, 1]:
   - on circle 1: θ ± (u₁ + (maxSpread − u₁)·v)
   - on circle 2: θ + π ∓ (u₂ + (π − u₂ − maxSpread)·v)
5. Add Bézier handles tangent to each circle, with length r·h, where
   h = min(v·2.4, |p₁ − p₃|/(r₁ + r₂)) · min(1, 2d/(r₁ + r₂)).
6. Draw the path: p₁ → cubic → p₃ → line → p₄ → cubic → p₂ → close. Fill it with the FAB's container colour, behind both FABs.

The spread v starts at 0.5 while the circles touch and falls linearly to 0 at the reach. As the droplet
springs back, the neck therefore thins and then pinches off, like a drop separating from a tap.
`MetaballTest` checks that:

- the attach points lie on their circles;
- the handles are tangent;
- the shape is symmetric;
- the neck narrows monotonically as d grows;
- squash preserves area.

When the buttons first appear, the droplet starts inside the body (pull = 2.4) and separates from it
on the `Liquid` spring. While moving, the droplet also elongates along its motion by
s = −min(0.012·|v|, 0.3), again preserving area.

### Why no blur

A threshold-on-blur goo would need a `RenderEffect` (blur plus an alpha-threshold `ColorMatrix`,
API 31+) on a layer that contains both buttons. It would also blur the icons, unless they are drawn in a
second layer. The path metaball has neither problem: it costs two cubic Béziers per frame, renders the
same on API 26–37, and needs no fallback beyond reduced motion. On API 26–30 the user sees exactly
what they see on 31+.

### Expand and collapse on scroll

`rememberFabExpansionState()` watches the list through nested scroll. If the user scrolls down by
24 dp in one direction, the label folds away; scrolling up by 24 dp brings it back. Overscroll at the
ends does not count, and neither does jitter while reading. The width animates on `Gentle` (IntSize)
and the label fades on `Gentle`. The member's single "Scan QR code" FAB uses the same body and
behaviour, without the droplet.

### Accessibility is unchanged

The body still sets `Modifier.semantics { contentDescription = "Add asset" }` and its visible text
still uses `clearAndSetSemantics {}`. Clicks, ripples and semantics come from the Material
`FloatingActionButton`. The liquid only observes the button's `InteractionSource` and never consumes
input, so one tap is one click. Maestro flow `15_accessibility_labels` relies on this, and so do
`AssetsListFabRobolectricTest` and `LiquidFabRobolectricTest`. The collapsed button keeps its label.

`subflows/open_add_asset.yaml` taps the button by position (80 %, 84 %). The button is expanded
whenever the list is at the top, which is how each flow reaches it.

### 60 fps budget

- Every per-frame value (squash, pull, velocity) is read inside `graphicsLayer {}` or `drawBehind {}`
  lambdas. An animation frame re-runs only those lambdas: no recomposition, no relayout.
- The droplet moves with `translationY` in its layer, not with `offset`, so layout never runs per
  frame. Hit testing follows the layer.
- The bridge reuses one `Path` (`rewind()`) and one `FloatArray`. Scale pairs go into preallocated
  arrays. Positions are stored in `mutableFloatStateOf` from `onPlaced`. A frame allocates nothing.
- `pressScale` is a `Modifier.Node` that reads its `Animatable` in `placeWithLayer {}`.

## 4. App-wide motion

| Where | What |
|---|---|
| Main `NavHost` (`HandoverApp`) | Switching bottom-navigation tabs fades through: fade on `Gentle`, scale from 94 % on `Snappy`. Other screens use shared axis X: a 10 % slide on `Snappy` plus a fade, forward on push and backward on pop. The transitions are spring specs, which predictive back can seek. |
| Auth `NavHost` | Shared axis X |
| Lists: assets, handovers, activity, notifications | `Modifier.animateListItem`: placement on `Snappy`, fade in/out on `Gentle` |
| Loading → content → empty / error | `StateCrossfade` on Assets, Asset details, Handovers, Handover details, Activity, Home |
| Sync badges ("Not yet recorded") | The badge row folds away (`revealExit`) once the asset is recorded. `StatusChip` blends its colours on `Gentle`. |
| `ReceiptStatusBanner` ("Saved on this device — not yet recorded" → "Recorded") | Colours blend, the icon pops in on `Liquid`, and the size animates on `Gentle`. It is still announced through the polite live region. |
| Handover success screen | `ConfirmationMark`: the icon pops in from 50 % on `Liquid`. Once the server confirms, a ring ripples out to 1.6× (`Snappy`) and fades (`Gentle`). |
| `HoButton`, clickable `HoCard`, "New handover" FAB | `pressScale` |
| Filter chips | The label change ("Status" → "Status: Assigned") animates its width |
| Dialogs and bottom sheets | Material 3's own enter and exit, unchanged |

Not changed on purpose: the organization join and invitation flow (`feature/organization`'s
`OrganizationNavigation`), `HandoverRoot` (crossfading root states would briefly recreate
ViewModels), texts, labels, content descriptions and navigation logic.

## 5. What has and has not been verified

- **Unit-tested:** the physics, the metaball geometry and the scroll tracker run as JVM tests. The
  liquid FAB, reduced motion and one-click-per-tap run as Robolectric Compose tests, which advance
  the clock frame by frame and check squash, overshoot and settle. See `docs/testing.md`.
- **Rendered off-device:** `LiquidFabFramesRobolectricTest` writes frames of the emergence, the
  press and the release to `core/designsystem/build/outputs/motion-frames/` using Robolectric's
  native graphics, so a person can look at them.
- **Not verifiable without a device:** perceived smoothness, frame pacing and jank, and how the goo
  reads at real size. Judge these on a phone, ideally with Profile GPU rendering or a Macrobenchmark
  `FrameTimingMetric` trace. CI's emulator runs with animations off and has no GPU.
