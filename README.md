# zNova

A client-side Fabric QoL and visual utility mod for **Minecraft 1.21.11**, built around a
crisp, modern client menu: a centered glass window with search, category sidebar, module
cards and per-module settings, plus a drag-and-drop HUD editor.

> **Disclaimer:** zNova is a quality-of-life and visual utility mod, intended for
> singleplayer and quality-of-life use. It is **not** a cheat client: there is no combat,
> reach or movement automation aimed at other players.

## UI

- **ClickGUI (`Right Shift`)** — centered, rounded, dark-translucent modal with a glowing
  cyan rim. Header holds the wordmark, a search field and a `HUD` button. The sidebar lists
  Performance / Visual / Utility / Information with counts in their own right-aligned column,
  so a long category name can never collide with its number. The content area shows one
  smoothly scrolling grid of module cards with category icons, name, description, keybind
  badge and an animated toggle switch.
- **Scrollable grid** — the whole content area below the category heading is a single
  scrollable viewport. The mouse wheel eases the offset instead of jumping, a strict scissor
  keeps cards from painting over the header or footer, and a slim scrollbar appears in the
  right gutter only when the list is taller than the viewport. Switching category or editing
  the search query glides the offset back to the top; pagination is gone.
- **Settings layer** — clicking a card (or its switch-free area) slides the content area to
  a settings view with a back button, the universal keybind chip and every module setting:
  pill toggles, draggable sliders, mode chips and four-channel RGBA colour pickers.
- **HUD editor** — `HUD` in the header (or edit `config/znova.json`) opens the layout screen.
  Every HUD element, including the ArrayList, is drawn at its real position (switched-off
  ones as grey ghosts), can be dragged, and snaps to the screen edges, the centre line and
  the edges of other elements, with cyan guide lines. Clicking an element opens a style bar
  that toggles its label and background and jumps to its full label-text and colour
  settings; right-clicking any element switches it on or off. `Reset` restores the tidy
  default column, `Done`/`Escape` returns to the game.

## Rendering

All UI geometry goes through `RenderUtils`, which rasterises rounded rectangles from their
exact shape instead of snapping to whole pixels:

- each rounded corner is cut into horizontal bands, and every band is emitted on a
  quarter-pixel grid with an alpha equal to its real coverage — so arcs, toggle tracks,
  chips and borders have no stair steps at any GUI scale;
- the straight middle of a rectangle is emitted as one block, keeping the extra fills of
  anti-aliasing limited to the corners;
- outlines are drawn as the difference between the outer shape and an inset copy, which
  keeps border thickness constant around the arcs;
- sliders use an anti-aliased gradient pill with a circular knob.

This is a CPU coverage rasteriser on top of the vanilla `DrawContext`/`GuiRenderState`
pipeline: it needs no custom GLSL program, framebuffer or MSAA setting, and it composes
correctly with the HUD and the splash overlay.

## Modules (27)

**Information (14)** — Watermark, ArrayList, FPS, CPS, Coordinates, Keystrokes, Armor
Status, Ping, Speed, Time, Direction, Memory, Entity Count, Player Status.

**Visual (4)** — Fullbright (Night Vision + gamma slider), Zoom (smooth FOV with
magnification), Custom Crosshair (cross/dot styles, distance-based RGBA colouring, hides the
vanilla crosshair through `InGameHudMixin`), Glint Refinement (glint speed and strength).

**Utility (4)** — AutoMiner, AutoWalk (Sprint toggle), AutoJump, AutoSprint.

**Performance (5)** — Entity Distance, Particles, View Distance, Simulation Distance and
Biome Blend. Each drives a vanilla option and restores the player's own value on disable or
disconnect.

Every module has a universal keybind (click the chip, press a key; `ESC`/`DELETE` clears).
The top search bar filters globally across all four categories.

### CPS

`MouseMixin` hooks the GLFW mouse-button callback (`Mouse.onMouseButton`) and passes every
physical press to `ClickTracker`, which keeps a one-second queue of `System.currentTimeMillis()`
timestamps per button. CPS is the queue length, so drag clicking, butterfly clicking and
20 + CPS bursts are reported exactly; the old once-per-tick `attackKey.isPressed()` edge
detection (which could only ever see about 20 presses per second) is gone. Presses are
ignored while a screen is open or no world is loaded.

### Keystrokes

The movement boxes read the live key bindings (`options.forwardKey`, `leftKey`, `backKey`,
`rightKey`) and draw `getBoundKeyLocalizedText()`, so rebinding Forward to `G` shows `G`;
long names are scaled down to fit the box. `LMB` and `RMB` split the full A-S-D row width and
sit flush with its left and right edges.

### Watermark

The watermark is branding only (`zNova` with the `v2.1.2` version tag); FPS lives in its
dedicated module.

## HUD styling

Every HUD element extends `HudModule`, which provides five shared settings — `Background`,
`BG Color`, `Text Color`, `Label` and `Label Text` (typed inline; empty means the module
name) — plus a position in `HudLayout`. Colours are ARGB and edited as R/G/B/A sliders in
the settings layer. Positions, colours, labels and enabled states are all persisted.

## Config

`config/znova.json` stores, per module, its `enabled` flag, `keybind` (raw GLFW code, `-1`
for unbound) and every setting, plus a `hud` object with each element's `x`/`y`.

```json
{
  "format": 2,
  "modules": {
    "Zoom": { "enabled": true, "keybind": 90, "settings": { "Magnification": 4.0 } }
  },
  "hud": {
    "FPS": { "x": 6.0, "y": 6.0 },
    "Coordinates": { "x": 6.0, "y": 25.0 }
  }
}
```

Writes happen on toggles, setting changes, keybinds, HUD drags and GUI teardown, with slider
drags coalesced to one write per tick. `ClientLifecycleEvents.CLIENT_STOPPING` adds a final
save. Missing values keep their defaults and invalid entries are logged and skipped
individually, so old or hand-edited files can never crash the client. The old `panels`
section from the previous multi-column GUI is ignored.

## Not implemented in this revision

The requested deep-render modules are still absent: 360° Freelook (camera mixin), 3D
Waypoints with beacon beams and distance labels (world render pass), 3D item physics,
per-entity hit-colour overlays and real entity culling hooks. Each needs render-pipeline or
camera internals that could not be verified without a 1.21.11 build environment, so they are
documented rather than guessed at. This is why the module count is 27 rather than 40+.

Three requested features are delivered in a reduced form:

- Custom Crosshair has styles, size, gap and distance-based RGBA colours, but not a
  per-pixel drawing canvas.
- Glint Refinement covers speed and strength (both real game options); the glint colour
  itself is baked into the item render pipeline.
- The performance modules (Entity Distance, View Distance, Simulation Distance, Biome Blend,
  Particles) drive verified vanilla options rather than a custom entity-culling pass.

## Build

Requires **JDK 21+** (compiles with `options.release = 21`, so JDK 25 works), Gradle and the
1.21.11 Yarn mappings.

```bash
gradle wrapper     # once, if you have no wrapper
./gradlew build    # Windows: gradlew.bat build
```

Jar: `build/libs/znova-2.1.2.jar`. Requires Fabric Loader 0.20+ and Fabric API
0.141.6+1.21.11.

## Source layout

```
src/main/java/dev/znova/
  ZNovaClient.java               entrypoint, keybind, tick, HUD registration
  config/ConfigManager.java      znova.json persistence
  hud/HudModule.java             draggable HUD base (background, label, colours)
  hud/HudLayout.java             HUD positions + default placement
  gui/ClickGuiScreen.java        Lunar-style modal, scrolling grid, settings layer
  gui/HudEditorScreen.java       drag-and-drop HUD editor with snapping
  mixin/SplashOverlayMixin.java  futuristic startup screen
  mixin/InGameHudMixin.java      hides the vanilla crosshair
  mixin/MouseMixin.java          raw mouse presses for the CPS tracker
  module/                        Category, Module, ModuleManager
  module/setting/                boolean, slider, mode, colour, text settings
  module/modules/                all modules
  util/RenderUtils.java          anti-aliased 2D rasteriser and drawing helpers
  util/ClickTracker.java         one-second raw click timestamp queues
  util/                          ColorUtils, Animation, KeyNames
```
