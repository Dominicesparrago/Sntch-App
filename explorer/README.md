# Frame Atlas — Interface Explorer

A standalone React/TypeScript workspace for inspecting and organizing app screens. It does not change the SNTCH Android app or firmware.

```bash
cd explorer
npm ci
npm run dev
```

Open the local URL printed by Vite. `npm run build` builds the static site into `explorer/dist/`. Serve that directory over HTTP(S), rather than opening `index.html` as a file.

## Work with app screens

- **Explore SNTCH** loads the Android Compose `ScreenshotTest` suite’s current 53 native screen renders. “Verified render” means that the named screen or state appears in those test outputs; it does not mean device-tested or comprehensive. See [`docs/TESTING.md`](../docs/TESTING.md) for the Android test setup. The WebP previews can be refreshed with `python explorer/scripts/prepare-renders.py` from the repository root after running `tools/visual_test.sh` (Pillow required).
- **Explore another app** opens the reference dialog if the app is not in the built-in catalog. Import screenshots or exported Figma frames (PNG, JPG, WebP, SVG, AVIF, GIF) or fetch an individual, publicly accessible image from a host that permits cross-origin access. An official docs page, Figma URL, or code repository can be attached as provenance to an uploaded image. Frame Atlas does not crawl websites, open proprietary `.fig` files, or build arbitrary external UI source. Render or export those references first.
- **Description** creates an offline reconstruction. Add a summary and up to three `Section title: text` lines. **AI** optionally calls OpenAI to produce an approximation from the submitted text. A key is required only for that tab and is never persisted. No screen is verified by either method.
- **Prototype** plays the existing SNTCH browser demo for mapped screens, with sample data only. Android-only screens remain static unless you model links. For image references, add a destination in the inspector, switch to Prototype, then click the crosshair next to that link and click or draw on the image to place a hotspot. Hotspots stay at the same relative image location when the frame is resized.

## Canvas and files

Drag screens or selected groups. Use Shift-click or drag a selection marquee. Pan with Space-drag, middle-drag, or the Hand tool. Scroll to zoom toward the pointer (Shift-scroll pans horizontally). The Layout menu handles alignment, distribution, arrangement, ordering, guides, and snapping. Resize with any corner or edit positions and dimensions in the inspector.

Press **?** for the shortcuts panel. Arrow keys nudge in canvas pixels (Shift for 10); Shift-drag constrains the axis and Alt/Option-drag duplicates. Drag near the canvas edge to auto-pan. The workspace uses Control on Windows/Linux and Command on macOS and leaves text inputs and dialogs alone. The shortcuts panel can enable or disable letter and number shortcuts; the preference is saved with the workspace.

## Page flow

1. Press **P** or use the Page Flow tool. Drag a frame’s edge handle to a destination for a screen-level link. To link a visible control, click it, name it, and drag its new pin. No button is assumed from its position alone.
2. In the **Page Flow** menu, choose All, Selected Screen, or Selected Element and filter by direction, status, or navigation category. Click a connector or label to inspect it. Click its arrow tip to focus the destination. The inspector edits action, trigger, label, category, style, and evidence status; it can also approve an inferred suggestion.
3. In **Prototype**, keep **Follow Flow** enabled to try mapped controls. Snapshot flows support navigation, tabs, history, modal overlays, and HTTP(S) links. For a mapped SNTCH screen, choose **Use mapped screen** to try custom screenshot hotspots without changing the built-in demo. Inferred snapshot links run only after approval.

SNTCH verified links come from a conservative build-time scan of the bundled browser demo’s handlers and tabs, **not** from Android device behavior. Conditional navigation can have more than one destination; the unchanged demo still applies its own conditions. Uploaded images do not imply verified navigation. Older workspace JSON and browser saves migrate to stable connection IDs without losing existing hotspot data.

## Inspect elements

- Choose **Element Selector** beside the page selector, press **E**, or open its inspector with **Ctrl/⌘+Shift+I**. Click to select, Shift-click to add or remove a selection, Alt/Option-click to select a parent, and Esc to clear. Use **V** to return to page selection.
- On an overview artboard, drag a rectangle and supply a name and type. These are **manual regions**, not detected controls. A region drawn inside another region is nested under it. The inspector shows region geometry, not CSS or handlers.
- For a mapped SNTCH screen, choose **Inspect live prototype DOM**. The tree and computed properties describe the bundled HTML demo, not the matching Android screenshot. Route names identify known templates in [`user-resources/prototypes/sntch-prototype.html`](../user-resources/prototypes/sntch-prototype.html); exact code lines and native source mappings are not inferred. Structural IDs can change when the demo markup changes.
- Choose **Comment on element** or press **C** with the element selected. Feedback keeps its element ID and representation. Open the comment to revisit its target, or use **Specific Element** in the prompt generator. Prototype comments don't appear as markers on a different (raster) representation.

## Live Interaction

The bottom-right **Live Interaction** panel shows recent user gestures and the actual MCP calls received by this tab. Expand it for settings and a filterable history that you can focus, clear, or export as JSON. Settings stay in this browser; history stays in the current tab and clears when you switch projects. It records target identifiers and outcomes, not pointer streams, form values, comment text, credentials, or raw tool arguments.

- Turn on **Show cursor halo** if you want it on the workspace or in the live prototype. A click pulse does not fire after a canvas drag. Reduced-motion preferences suppress animated pulses and flow markers without removing outlines or status feedback.
- Use Element Selector to hover and select named regions or inspect the bundled prototype DOM. **Ctrl/⌘+drag** moves a manual region without children; it stays inside its reference image and any parent region. This moves a workspace region, not a widget in the source application.
- Overview highlights the real connection when you focus its destination. Prototype shows the observed source and destination, and attaches a connection ID only when a modeled action or an unambiguous verified mapping is available. A static artboard cannot prove native behavior.
- The OpenCode lane shows MCP inspections, captures, proposals awaiting approval, and application success or failure separately from human activity. Highlights mark visible targets; no AI pointer motion is simulated. Tools that never reach the tab cannot appear in its history. **Auto-focus** is off by default and only reveals offscreen canvas targets on unpinned reads; it never navigates the prototype or bypasses approval.

## Notes, comments, and prompts

- **T** places editable canvas text. Click outside to save, double-click to edit, or press Escape to cancel. Select a text box to move or resize it, or open **Text appearance** in Notes & Comments. The note editor can change a note’s location to **Global Workspace**.
- **C** leaves a comment on a screen, visible control, text box, or the free canvas. A known Page Flow hotspot supplies its element name; for an unlabeled control, enter the name yourself. **R** draws an annotation region. Drag a selected region’s number to move it or its lower-right handle to resize it. Screen annotations follow the fitted reference image when an artboard moves or resizes.
- **Notes & Comments** groups feedback by location and filters it by screen, state, priority, or type. Edit notes and thread replies there, mark comments resolved, or toggle their prompt inclusion. Deleting a screen or text box detaches its dependent feedback to the free canvas rather than deleting the feedback.
- **Finalize to Prompt** (Ctrl/⌘+Shift+P) works offline and groups your original wording by scope and screen, referencing existing Page Flow links without inventing routes. The conflict check flags common explicitly opposing requests on the same target; it is heuristic, not a substitute for review. You can exclude a request from one prompt without changing the underlying note, or review a warning and retain both requests.
- Edit and reorder the preview, save drafts or finalized versions, or copy/download Markdown or plain text. **Reference ZIP** bundles the current prompt with contributing screen PNGs when available; the ordinary image exports remain clean. Optional AI suggestions require an explicit OpenAI key and submission, and are separate from your instructions. Generating a prompt never executes it or edits source code.

## Smart Screenshot & batch export

Open **Screenshot / Export** with the camera button or **Ctrl/⌘+Shift+S**. Choose one screen, a selection (separate images or combined), a row, a column, all rows, all columns, the entire visible layout, or a custom rectangle. **Ctrl/⌘+Shift+E** exports the selected screens. **Enter** exports the active capture when the canvas is focused, and **Escape** exits area selection or closes the manager. The live preview and the canvas highlight show the active image; for a batch, pick a file to preview.

Rows and columns are detected independently from world-coordinate alignment at matching edges or centers. Under **Layout detection & manual groups**, adjust the tolerance or override membership on either axis. Manual groups are saved in the workspace. Hidden artboards are omitted from Screenshot Manager layout counts. Export does not move frames or use browser viewport bounds, pan, zoom, or pixel density.

Use PNG, JPEG, or WebP at 1×–4× or a custom scale. Larger scales render labels and overlays at the requested resolution, but cannot recover detail lost in a low-resolution source image. Select optional layers, padding, and a solid or transparent background (JPEG uses white when transparency is selected). Page-flow export includes connections whose source and destination are in scope and clips lines at the capture edge. Batches contain one image per group, an ordered `manifest.json`, and can be cancelled. Oversized images are rejected rather than silently downscaled: lower the scale or split the capture if it exceeds 8,192 px per side or 24 megapixels. Archives are capped at 180 MB.

In **Finalize to Prompt**, choose individual screenshots, contributing screens grouped by row, both, or no screenshots. Reference ZIP contains the packaged prompt, matching screenshots, and a manifest. It uses artboard reference images, not transient states from the live Prototype sandbox.

The workspace is automatically stored in IndexedDB in the current browser; use **Save project** to write it immediately. Use **Export** to download a selected PNG, a ZIP of multiple selected PNGs, a canvas overview, or a JSON project backup. Exports use the overview images, not transient form or modal state from the live prototype. JSON preserves dimensions, positions, source metadata, hidden screens, groups, and modeled links. Built-in renders are referenced by stable asset IDs; imported images are embedded.

## Connect OpenCode to a live workspace

Use Node.js 22 or newer. From the repository root:

```bash
npm --prefix explorer ci
npm --prefix explorer run build
```

Keep two terminals open, one running `npm --prefix explorer run dev` and the other running `npm --prefix explorer run bridge`. Open `http://localhost:5173`, choose **AI Inspector**, and enter the pairing code printed by the bridge. From the repository root run `opencode mcp list`: `frame-atlas` should show as connected. That verifies the stdio process; **Connected** in AI Inspector verifies the separate browser pairing. `gitscribe` stays disabled.

In OpenCode, start with `atlas_list_sessions` and pass the chosen `sessionId` into later calls, especially with multiple tabs. Then use `atlas_get_workspace`, `atlas_list_screens`, `atlas_list_elements`, or `atlas_get_comments`. `atlas_capture_screen` can render offscreen artboards; use `surface: "live"` only on the active inspected HTML prototype. `atlas_capture_element` renders the corresponding manual crop or live DOM crop, never substitutes one for the other. MCP returns PNG image content with surface, dimensions, and revision metadata; larger captures may require a smaller scale. The live renderer reconstructs the inspected surface and blanks editable controls; it is not a pixel-perfect browser screenshot or a capture of browser chrome.

**AI Inspector** runs local deterministic checks and labels their confidence and evidence. For one-click model analysis:

1. Open the OpenCode chat you want to receive reports in from the SNTCH repository root. Run `opencode session list -n 10` from that root to find its session ID.
2. In the paired AI Inspector, leave permission on **Suggest Changes**, paste the ID into **OpenCode session ID**, and select **Link OpenCode chat**. The link is remembered for the browser tab, including across reloads; choose **Unlink OpenCode chat** to remove it.
3. Click **Inspect current view** (or another analysis action). The companion queues a fixed review-only prompt in that chat via OpenCode's local API. When the agent publishes its findings, they appear in AI Inspector; the prompt also asks the agent to summarize them in chat. No paste step is needed.

The companion needs OpenCode on its `PATH` and access to the local service hosting that chat. If updating an already-running Atlas bridge, stop it and run `npm --prefix explorer run bridge` again, then pair with its new code. **Copy OpenCode instructions** remains available if the automated delivery fails or you prefer manual handoff. **Generate fix proposal** is manual; automatic inspection does not approve edits or override the linked chat's permissions.

If the view moves **after** the agent collects its evidence, Atlas labels the returned report **Earlier view**. If the view moves **before** the agent can capture the pinned revision, click Inspect again. The bridge does not reason on its own. Paired tools can read project contents, including screenshots and comments; only link a workspace you intend to share with the chat and its configured model provider.

**Read Only** blocks write and view-control tools. **Suggest Changes** queues a typed proposal without changing the project. In **Approved Editing**, inspect the before/after preview and approve the specific proposal before applying it. If its revision changed, re-read the workspace and submit a fresh proposal. `atlas_get_change_history` lists applied edits; `atlas_revert_change` queues an approval-gated rollback if the affected records still match. MCP changes only Frame Atlas workspace data, not app source, prototype handlers, or files.

The companion listens on `127.0.0.1:7345`; it accepts only configured loopback origins (`localhost` or `127.0.0.1` on Vite ports `5173` and `4173` by default). For other local setups, set `FRAME_ATLAS_BRIDGE_PORT` and/or `FRAME_ATLAS_ORIGINS` (comma-separated exact origins) when starting the bridge, and enter the matching port in the browser. The stdio process reads a separate RPC credential from `~/.frame-atlas/bridge.json`; a custom `FRAME_ATLAS_BRIDGE_FILE` must be set for both processes. The pairing code and RPC credential are not interchangeable. Disconnect the browser or stop the bridge when finished.

### Tool catalog and Code Mode

The project registers the official SDK stdio server with `codemode: true` in `opencode.jsonc`. Tested with OpenCode v2.3.2. The browser is the source of truth; without a paired tab the server can advertise its tools but cannot return workspace data. If an updated catalog is not visible after rebuilding, reconnect **frame-atlas** in `/mcps`.

| Need | Tools |
| --- | --- |
| Workspace, current page, viewport | `atlas_get_workspace`, `atlas_get_current_frame`, `atlas_list_pages`, `atlas_get_page`, `atlas_get_viewport`, `atlas_get_workspace_overview` |
| PNG captures | `atlas_capture_frame`, `atlas_capture_page`, `atlas_capture_region`, `atlas_capture_grid`, `atlas_capture_element`, `atlas_capture_selection`, `atlas_capture_workspace` |
| Element context | `atlas_list_elements`, `atlas_get_selected_element`, `atlas_get_element`, `atlas_get_element_bounds`, `atlas_get_element_relationships` |
| Feedback | `atlas_list_comments`, `atlas_get_comment`, `atlas_get_comments_by_page`, `atlas_get_comments_by_element`, `atlas_get_workspace_annotations` |
| Navigation | `atlas_get_page_connections`, `atlas_get_navigation_graph`, `atlas_get_interaction_targets` |
| Batch and diagnostics | `atlas_get_page_context`, `atlas_analyze` |

Page and screen IDs are the same; the existing screen-named tools remain available. Current frame returns `null` when no page is selected, while `atlas_capture_frame` captures what's visible (viewport or active inspected prototype). Region captures take canvas-world bounds; grid takes 1-based row or column indices. Navigation graph edges preserve verification status; label-only element associations and sampled DOM actions are not runtime proof.

In OpenCode's `execute` tool, use `search({ namespace: "frame-atlas" })` to discover exact paths. This read-only example batches up to three visible pages and asks for image evidence only for the selected page:

```js
const atlas = tools["frame-atlas"];
const { sessions } = await atlas.atlas_list_sessions();
if (sessions.length !== 1) return { sessions }; // Have the user choose when ambiguous.
const { sessionId } = sessions[0];
const view = await atlas.atlas_get_viewport({ sessionId, limit: 3 });
const pin = { sessionId, atRevision: view.revision };
const active = view.data.selectedScreenIds.at(-1);
const pageIds = [...new Set([active, ...view.data.visibleScreens.items.map(p => p.id)].filter(Boolean))].slice(0, 3);
if (!pageIds.length) return { pageIds, revision: view.revision };
const [context, checks] = await Promise.all([
  atlas.atlas_get_page_context({ ...pin, pageIds, itemsPerPage: 4 }),
  atlas.atlas_analyze({ ...pin, scope: active ? "screen" : "view", screenId: active }),
]);
const image = active ? await atlas.atlas_capture_page({
  ...pin, pageId: active, surface: view.data.surface === "prototype" ? "live" : "artboard",
}) : null;
return { context: context.data, checks: checks.data, imageMetadata: image?.data };
```

Image attachments are returned separately from structured metadata. If the live surface is not inspectable, explicitly request an artboard and label the evidence accordingly. Use `nextOffset` for additional details, `atlas_get_comment` for full text and capture pointers, and `atRevision` to reject stale reads. If the revision changes, refresh and retry; do not silently combine different snapshots. Per tab the bridge allows up to eight in-flight calls, including up to two concurrent renders. Small raster results are cached for the current revision (up to four); live DOM images are rendered on demand.

### From feedback to an approved source fix

In **Finalize to Prompt**, scope the handoff to a specific element, a current screen, selected screens, or the entire workspace. Review or edit the draft before copying it to OpenCode. It includes stable note and target IDs, bounds when known, visual reference instructions, existing navigation, protected behavior, and acceptance checks. Review both the image and structural evidence; don't promote an offset, inferred link, or visual approximation to a confirmed defect without verification.

For source changes, ask OpenCode to show the proposed files and targeted patch before doing any edits. Review and authorize the patch in OpenCode (**Allow once**, not **Allow always**). Project configuration asks for `edit` and `shell`; check for any global rules, agent rules, or saved approvals that override those settings. Atlas cannot grant or revoke host source permissions. After applying a source patch, review the Git diff, run relevant tests with approval, and recapture a rebuilt live/rendered surface. Atlas history/rollback covers workspace changes only; review and revert only the authorized source diff separately. Imported and Android reference images do not update by themselves.

## Verify

```bash
npm run build
npx playwright install chromium
npm test
```

Set `CHROMIUM_PATH` to run the browser tests with an existing Chromium installation. After building, run `TEST_PRODUCTION=1 npm test` to exercise the built site.
Run `npm test -- atlas-mcp` for the isolated bridge/official SDK integration tests; they do not need a running OpenCode session or your credentials.
